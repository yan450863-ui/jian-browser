package com.simpleplayer.app;

import android.app.Activity;
import android.content.Context;
import android.media.AudioManager;
import android.provider.Settings;
import android.view.*;

/** Video-only gesture arbitration, screen brightness and media volume. */
public final class VideoPlaybackModule {
    public interface Host {
        boolean enabled();
        boolean holding();
        boolean canSeek();
        int position();
        int duration();
        void tap();
        void doubleTap(int zone);
        void beginHold(int zone);
        void finishHold();
        void beginScrub();
        void previewScrub(int target);
        void finishScrub(boolean commit);
        void pinch(float factor,float previousX,float previousY,float x,float y);
        void keepControls();
        void scheduleHide();
        void hint(String text,boolean temporary);
    }
    private final Activity activity;
    private final AudioManager audio;
    private final View surface;
    private final Host host;
    private boolean adjusting;
    private GestureDetector detector;
    public void cancel() {
        long now = android.os.SystemClock.uptimeMillis();
        MotionEvent event = MotionEvent.obtain(now, now, MotionEvent.ACTION_CANCEL, 0, 0, 0);
        detector.onTouchEvent(event);
        event.recycle();
        adjusting = false;
    }
    public VideoPlaybackModule(Activity activity,View surface,Host host) {
        this.activity=activity; this.surface=surface; this.host=host;
        audio=(AudioManager)activity.getSystemService(Context.AUDIO_SERVICE);
        install();
    }
    private float brightness() {
        float value=activity.getWindow().getAttributes().screenBrightness;
        if(value<0) value=Settings.System.getInt(activity.getContentResolver(),Settings.System.SCREEN_BRIGHTNESS,128)/255f;
        return Math.max(.02f,Math.min(1f,value));
    }
    private void changeLevel(int zone,float start,float dy,int height) {
        float value=PlaybackRules.slideLevel(start,dy,height);
        if(zone==PlaybackRules.LEFT) {
            WindowManager.LayoutParams attributes=activity.getWindow().getAttributes();
            attributes.screenBrightness=Math.max(.02f,value);
            activity.getWindow().setAttributes(attributes);
            host.hint("亮度 "+Math.round(attributes.screenBrightness*100)+"%",false);
        } else {
            if(audio==null || audio.isVolumeFixed()) { host.hint("当前设备音量固定",false); return; }
            int max=audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
            try {
                audio.setStreamVolume(AudioManager.STREAM_MUSIC,Math.round(value*max),0);
                host.hint("音量 "+Math.round(audio.getStreamVolume(AudioManager.STREAM_MUSIC)*100f/Math.max(1,max))+"%",false);
            } catch(SecurityException error) { host.hint("系统暂不允许调整音量",false); }
        }
    }
    private void install() {
        detector=new GestureDetector(activity,new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDown(MotionEvent event) { return true; }
            @Override public boolean onSingleTapConfirmed(MotionEvent event) { if(host.enabled()) surface.performClick(); return true; }
            private int firstZone;
            private boolean valid;
            @Override public boolean onDoubleTap(MotionEvent event) {
                firstZone = PlaybackRules.zone(event.getX(), surface.getWidth());
                valid = host.enabled();
                return true;
            }
            @Override public boolean onDoubleTapEvent(MotionEvent event) {
                valid &= event.getPointerCount() == 1 && event.getX() >= 0 && event.getX() < surface.getWidth()
                        && event.getY() >= 0 && event.getY() < surface.getHeight()
                        && firstZone == PlaybackRules.zone(event.getX(), surface.getWidth());
                if (valid && host.enabled() && event.getActionMasked() == MotionEvent.ACTION_UP
                        && event.getEventTime() - event.getDownTime() < ViewConfiguration.getLongPressTimeout()) {
                    host.doubleTap(firstZone);
                }
                return true;
            }
            @Override public void onLongPress(MotionEvent event) {
                if(host.enabled()) host.beginHold(PlaybackRules.zone(event.getX(),surface.getWidth()));
            }
        });
        surface.setOnClickListener(v -> host.tap());
        surface.setOnTouchListener(new View.OnTouchListener() {
            boolean blocked,scrubbing,claimed;
            float downX,downY,startLevel,previousDistance,previousX,previousY;
            int zone,startPosition,firstId,secondId;
            private void cancelDetector(MotionEvent event) {
                MotionEvent cancel=MotionEvent.obtain(event); cancel.setAction(MotionEvent.ACTION_CANCEL);
                detector.onTouchEvent(cancel); cancel.recycle();
            }
            @Override public boolean onTouch(View view,MotionEvent event) {
                if(!host.enabled()) { cancel(); return false; }
                int action=event.getActionMasked();
                if(action==MotionEvent.ACTION_DOWN) {
                    blocked=false; scrubbing=false; claimed=false; adjusting=false; previousDistance=0;
                    downX=event.getX(); downY=event.getY();
                    zone=PlaybackRules.zone(downX,view.getWidth());
                    startLevel=zone==PlaybackRules.LEFT?brightness():audio==null?0:
                            audio.getStreamVolume(AudioManager.STREAM_MUSIC)/(float)Math.max(1,audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC));
                }
                if(!blocked && action==MotionEvent.ACTION_MOVE && event.getPointerCount()==1 && !host.holding()) {
                    float dx=event.getX()-downX,dy=event.getY()-downY;
                    int slop=ViewConfiguration.get(activity).getScaledTouchSlop()*2;
                    if(!claimed && (Math.abs(dx)>slop || Math.abs(dy)>slop)) {
                        if(Math.abs(dy)>Math.abs(dx)*1.3f) {
                            claimed=true; cancelDetector(event);
                            adjusting=zone!=PlaybackRules.CENTER;
                            if(adjusting) host.keepControls();
                        } else if(Math.abs(dx)>Math.abs(dy)*1.3f) {
                            claimed=true; cancelDetector(event);
                            if(host.canSeek()) {
                                scrubbing=true; startPosition=host.position(); host.beginScrub();
                            }
                        }
                    }
                    if(adjusting) changeLevel(zone,startLevel,dy,view.getHeight());
                    if(scrubbing) host.previewScrub(PlaybackRules.scrubPosition(startPosition,dx,view.getWidth(),host.duration()));
                }
                if(action==MotionEvent.ACTION_POINTER_DOWN) {
                    blocked=true; claimed=true; adjusting=false; scrubbing=false;
                    host.finishScrub(false); cancelDetector(event); host.finishHold();
                    if(event.getPointerCount()==2) {
                        firstId=event.getPointerId(0); secondId=event.getPointerId(1);
                        previousDistance=distance(event,0,1);
                        previousX=(event.getX(0)+event.getX(1))/2;
                        previousY=(event.getY(0)+event.getY(1))/2;
                    } else previousDistance=0;
                }
                if(blocked && action==MotionEvent.ACTION_MOVE && event.getPointerCount()==2 && previousDistance>0) {
                    int first=event.findPointerIndex(firstId),second=event.findPointerIndex(secondId);
                    if(first>=0 && second>=0) {
                        float current=distance(event,first,second);
                        float x=(event.getX(first)+event.getX(second))/2,y=(event.getY(first)+event.getY(second))/2;
                        host.pinch(current/previousDistance,previousX-view.getWidth()/2f,previousY-view.getHeight()/2f,
                                x-view.getWidth()/2f,y-view.getHeight()/2f);
                        previousDistance=current; previousX=x; previousY=y; host.keepControls();
                    }
                }
                if(action==MotionEvent.ACTION_POINTER_UP) previousDistance=0;
                if(!blocked && !claimed) detector.onTouchEvent(event);
                if(action==MotionEvent.ACTION_UP || action==MotionEvent.ACTION_CANCEL) {
                    if(adjusting) {
                        adjusting=false;
                        if(zone==PlaybackRules.LEFT) host.hint("亮度 "+Math.round(brightness()*100)+"%",true);
                        else if(audio!=null) host.hint("音量 "+Math.round(audio.getStreamVolume(AudioManager.STREAM_MUSIC)*100f/Math.max(1,audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)))+"%",true);
                    }
                    host.finishScrub(action==MotionEvent.ACTION_UP);
                    scrubbing=false; host.finishHold(); host.scheduleHide();
                }
                return true;
            }
        });
    }
    private static float distance(MotionEvent event,int a,int b) {
        return Math.max(1,(float)Math.hypot(event.getX(a)-event.getX(b),event.getY(a)-event.getY(b)));
    }
}
