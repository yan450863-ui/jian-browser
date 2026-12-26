import { media } from '@kit.MediaKit';
import { PiPWindow } from '@kit.ArkUI';
import { fileIo as fs } from '@kit.CoreFileKit';
import { readSelectedText } from '../model/Library';
import { Caption, captionAt, readCaptions } from '../model/Captions';

interface Track {
  index: number;
  type: number;
  label: string;
}

const SPEEDS: media.PlaybackSpeed[] = [
  media.PlaybackSpeed.SPEED_FORWARD_0_50_X, media.PlaybackSpeed.SPEED_FORWARD_0_75_X,
  media.PlaybackSpeed.SPEED_FORWARD_1_00_X, media.PlaybackSpeed.SPEED_FORWARD_1_25_X,
  media.PlaybackSpeed.SPEED_FORWARD_1_50_X, media.PlaybackSpeed.SPEED_FORWARD_2_00_X,
  media.PlaybackSpeed.SPEED_FORWARD_3_00_X
];
const SPEED_LABELS: string[] = ['0.5×', '0.75×', '1×', '1.25×', '1.5×', '2×', '3×'];
const AUDIO: number = media.MediaType.MEDIA_TYPE_AUD;
const SUBTITLE: number = media.MediaType.MEDIA_TYPE_SUBTITLE;

@Extend(Button)
function playerStyle(selected: boolean) {
  .fontSize(14).height(36).backgroundColor(selected ? '#29516B' : '#273643').fontColor(Color.White)
}

@Component
export struct NativePlayer {
  source: string = '';
  resumeAt: number = 0;
  recordId: string = '';
  record: (key: string, seconds: number, duration: number) => void = () => {};
  fallback: (seconds: number) => void = () => {};
  notice: (text: string) => void = () => {};
  @Prop expanded: boolean = false;
  expand: () => void = () => {};

  private controller: XComponentController = new XComponentController();
  private av?: media.AVPlayer;
  private file?: fs.File;
  private active: boolean = true;
  private lastSaved: number = 0;
  private latestTime: number = 0;
  private resumeTarget: number = -1;
  private rewindTimer: number = -1;
  private playerWidth: number = 360;
  private gestureStart: number = 0;
  private originalScale: number = 1;
  private seeking: boolean = false;
  private pendingControl: boolean = false;
  private previousSpeed: number = 2;
  private pip?: PiPWindow.PiPController;
  private startingPip: boolean = false;
  private failedInPip: boolean = false;
  private pipTimer: number = -1;
  private pipAvailable: boolean = false;
  private subtitleStart: number = -1;
  private subtitleEnd: number = -1;
  private subtitleText: string = '';
  private localCues: Caption[] = [];
  @State private localSubtitle: boolean = false;

  @State private state: media.AVPlayerState = 'idle';
  @State private duration: number = 0;
  @State private playedTime: number = 0;
  @State private rate: number = 2;
  @State private muted: boolean = false;
  @State private looping: boolean = false;
  @State private scaleFactor: number = 1;
  @State private hint: string = '';
  @State private tracks: Track[] = [];
  @State private selected: number[] = [];
  @State private quality: number[] = [];
  @State private bitrate: number = 0;
  @State private videoSize: number[] = [];
  @Link pipActive: boolean;
  @State private subtitle: string = '';
  @State private menu: string = '';

  aboutToAppear(): void {
    // PiP APIs are present in the SDK even on devices that decline the capability.
    try { this.pipAvailable = PiPWindow.isPiPEnabled(); } catch {}
  }

  aboutToDisappear(): void {
    this.checkpoint(true);
    this.active = false;
    this.endHold();
    this.release();
  }

  private async release(): Promise<void> {
    const pip = this.pip;
    const av = this.av;
    const file = this.file;
    this.pip = undefined;
    this.av = undefined;
    this.file = undefined;
    clearTimeout(this.pipTimer);
    if (pip) {
      try { pip.off('controlEvent'); pip.off('stateChange'); } catch {}
      try { pip.stopPiP().catch(() => {}); } catch {}
    }
    try { await av?.release(); } catch {}
    try { if (file) { await fs.close(file); } } catch {}
  }

  private fail(): void {
    if (!this.active) { return; }
    if (this.pipActive) {
      this.failedInPip = true;
      this.stopPip();
      return;
    }
    const seconds = Math.floor(this.latestTime / 1000) || this.resumeAt;
    this.checkpoint(true);
    this.active = false;
    this.fallback(seconds);
  }

  private async attach(surface: string): Promise<void> {
    if (!this.active || this.av || !surface) { return; }
    try {
      const av = await media.createAVPlayer();
      if (!this.active) { await av.release(); return; }
      this.av = av;
      this.listen(av, surface);
      if (this.source.startsWith('file://')) {
        const file = await fs.open(this.source.slice('file://'.length), fs.OpenMode.READ_ONLY);
        if (!this.active) { await fs.close(file); return; }
        this.file = file;
        av.fdSrc = { fd: file.fd };
      } else {
        av.url = this.source;
      }
    } catch {
      this.fail();
    }
  }

  private listen(av: media.AVPlayer, surface: string): void {
    av.on('error', () => this.fail());
    av.on('stateChange', (state: media.AVPlayerState) => { this.changed(av, state, surface); });
    av.on('durationUpdate', (time: number) => { if (this.active) { this.duration = Math.max(0, time); } });
    av.on('timeUpdate', (time: number) => {
      if (!this.active || this.state === 'completed') { return; }
      if (this.resumeTarget >= 0 && time < this.resumeTarget - 1500) { return; }
      this.resumeTarget = -1;
      this.latestTime = time;
      if (!this.seeking) { this.playedTime = time; }
      this.refreshSubtitle();
      this.checkpoint(false);
    });
    av.on('seekDone', (time: number) => {
      if (!this.active) { return; }
      this.resumeTarget = -1;
      this.latestTime = time;
      if (!this.seeking) { this.playedTime = time; }
      this.refreshSubtitle();
    });
    av.on('videoSizeChange', (width: number, height: number) => {
      if (this.active && width > 0 && height > 0) {
        this.videoSize = [width, height];
        try { this.pip?.updateContentSize(width, height); } catch {}
      }
    });
    av.on('trackChange', () => { this.readSelection(av); });
    av.on('availableBitrates', (values: number[]) => {
      if (this.active) {
        this.quality = Array.from(new Set(values.filter((value: number) => value > 0)))
          .sort((a: number, b: number) => a - b);
      }
    });
    av.on('bitrateDone', (rate: number) => { if (this.active) { this.bitrate = rate; } });
    av.on('subtitleUpdate', (info: media.SubtitleInfo) => {
      if (!this.active) { return; }
      this.subtitleText = info.text || '';
      this.subtitleStart = Math.max(0, info.startTime ?? this.latestTime);
      this.subtitleEnd = this.subtitleStart + (info.duration || 3000);
      this.refreshSubtitle();
    });
  }

  private async changed(av: media.AVPlayer, state: media.AVPlayerState, surface: string): Promise<void> {
    if (!this.active) { return; }
    this.state = state;
    try {
      if (state === 'initialized') {
        av.surfaceId = surface;
        await av.prepare();
      } else if (state === 'prepared') {
        this.duration = Math.max(0, av.duration);
        if (av.width > 0 && av.height > 0) { this.videoSize = [av.width, av.height]; }
        this.readTracks(av);
        if (this.resumeAt > 0 && this.duration - this.resumeAt * 1000 > 12000) {
          this.resumeTarget = this.resumeAt * 1000;
          this.playedTime = this.resumeTarget;
          this.seek(this.resumeTarget);
        }
        await av.play();
      } else if (state === 'playing' || state === 'paused' || state === 'completed') {
        this.syncPip();
        if (state === 'paused') { this.checkpoint(true); }
        if (state === 'completed') {
          this.playedTime = this.duration;
          this.latestTime = 0;
          this.clearSubtitle();
          this.record(this.recordId, 0, this.duration / 1000);
        }
      } else if (state === 'error') {
        this.fail();
      }
    } catch {
      this.fail();
    }
  }

  private async readTracks(av: media.AVPlayer): Promise<void> {
    try {
      const descriptions = await av.getTrackDescription();
      if (!this.active) { return; }
      const tracks: Track[] = [];
      for (const description of descriptions) {
        const type = Number(description[media.MediaDescriptionKey.MD_KEY_TRACK_TYPE]);
        const index = Number(description[media.MediaDescriptionKey.MD_KEY_TRACK_INDEX]);
        if ((type !== AUDIO && type !== SUBTITLE) || !Number.isInteger(index) || index < 0) { continue; }
        const language = description[media.MediaDescriptionKey.MD_KEY_LANGUAGE];
        const name = type === AUDIO ? '音轨' : '字幕';
        const ordinal = tracks.filter((track: Track) => track.type === type).length + 1;
        const detail = typeof language === 'string' && language && language !== 'und' ? ' · ' + language : '';
        tracks.push({ index: index, type: type, label: name + ' ' + ordinal + detail });
      }
      this.tracks = tracks;
      await this.readSelection(av);
    } catch {}
  }

  private async readSelection(av: media.AVPlayer): Promise<void> {
    try {
      const selected = await av.getSelectedTracks();
      if (this.active) { this.selected = selected; }
    } catch {}
  }

  private async selectTrack(index: number): Promise<void> {
    const av = this.av;
    if (!av || this.pendingControl || !this.ready()) { return; }
    this.menu = '';
    this.pendingControl = true;
    try {
      if (index < 0) {
        const current = this.tracks.find((track: Track) => track.type === SUBTITLE && this.selected.includes(track.index));
        if (current) { await av.deselectTrack(current.index); }
      } else {
        const track = this.tracks.find((candidate: Track) => candidate.index === index);
        if (track?.type === SUBTITLE) { this.clearSubtitle(); }
        if (!this.selected.includes(index)) { await av.selectTrack(index); }
      }
      if (index < 0 || this.tracks.some((track: Track) => track.index === index && track.type === SUBTITLE)) {
        this.localSubtitle = false;
        if (index < 0) { this.clearSubtitle(); }
        else { this.refreshSubtitle(); }
      }
      await this.readSelection(av);
    } catch {
      if (this.active) { this.notice('系统无法切换此轨道'); }
    } finally {
      this.pendingControl = false;
    }
  }

  private refreshSubtitle(): void {
    const text = this.localSubtitle ? captionAt(this.localCues, this.latestTime) :
      (this.latestTime >= this.subtitleStart && this.latestTime < this.subtitleEnd ? this.subtitleText : '');
    if (text !== this.subtitle) { this.subtitle = text; }
  }

  private async loadCaptions(): Promise<void> {
    this.menu = '';
    try {
      const source = await readSelectedText(2);
      if (!this.active || !source) { return; }
      this.localCues = readCaptions(source);
      this.localSubtitle = true;
      this.refreshSubtitle();
      this.notice('已载入 ' + this.localCues.length + ' 条字幕');
    } catch {
      if (this.active) { this.notice('请选择 2 MB 以内的 UTF-8 SRT 或 WebVTT 文件'); }
    }
  }

  private clearSubtitle(): void {
    this.subtitleText = '';
    this.subtitleStart = -1;
    this.subtitleEnd = -1;
    this.subtitle = '';
  }

  private syncPip(): void {
    if (!this.pipActive) { return; }
    try {
      this.pip?.updatePiPControlStatus(PiPWindow.PiPControlType.VIDEO_PLAY_PAUSE,
        this.state === 'playing' ? PiPWindow.PiPControlStatus.PLAY : PiPWindow.PiPControlStatus.PAUSE);
    } catch {}
  }

  private pipEnded(): void {
    clearTimeout(this.pipTimer);
    this.pipActive = false;
    if (this.failedInPip) { this.fail(); }
  }

  private async stopPip(): Promise<void> {
    const pip = this.pip;
    if (!pip || !this.pipActive || this.startingPip) { return; }
    // Some window managers accept stopPiP but leave the system window onscreen.
    clearTimeout(this.pipTimer);
    this.pipTimer = setTimeout(async () => {
      if (!this.active || !this.pipActive) { return; }
      let visible = true;
      try { visible = await pip.isPiPActive(); } catch {}
      if (!this.active || !this.pipActive) { return; }
      if (!visible) { this.pipEnded(); }
      else { this.notice('请点小窗的关闭或还原按钮'); }
    }, 1200);
    try { await pip.stopPiP(); } catch {}
  }

  private async togglePip(): Promise<void> {
    if (!this.pipAvailable || !this.ready() || this.startingPip || !this.videoSize.length) { return; }
    if (this.pipActive) { this.stopPip(); return; }
    const ctx = this.getUIContext().getHostContext();
    if (!ctx) { return; }
    this.startingPip = true;
    this.pipActive = true;
    try {
      if (!this.pip) {
        const config: PiPWindow.PiPConfiguration = {
          context: ctx, componentController: this.controller, templateType: PiPWindow.PiPTemplateType.VIDEO_PLAY,
          contentWidth: this.videoSize[0], contentHeight: this.videoSize[1]
        };
        const pip = await PiPWindow.create(config);
        if (!this.active) { return; }
        this.pip = pip;
        pip.on('stateChange', (state: PiPWindow.PiPState) => {
          if (!this.active) { return; }
          if (state === PiPWindow.PiPState.STARTED) {
            this.syncPip();
          } else if (state === PiPWindow.PiPState.STOPPED || state === PiPWindow.PiPState.ERROR) {
            this.pipEnded();
          }
        });
        pip.on('controlEvent', (event: PiPWindow.ControlEventParam) => {
          if (this.active && event.controlType === PiPWindow.PiPControlType.VIDEO_PLAY_PAUSE &&
            (event.status === undefined || (event.status === PiPWindow.PiPControlStatus.PLAY) !==
            (this.state === 'playing'))) { this.toggle(); }
        });
      }
      await this.pip.startPiP();
    } catch {
      if (this.active) { this.pipEnded(); this.notice('系统无法启动画中画'); }
    } finally {
      this.startingPip = false;
      if (this.active && this.failedInPip && this.pipActive) { this.stopPip(); }
    }
  }

  private ready(): boolean {
    return ['prepared', 'playing', 'paused', 'completed'].includes(this.state);
  }

  private checkpoint(force: boolean): void {
    if (!this.recordId || this.latestTime <= 0 || this.state === 'completed') { return; }
    if (!force && Date.now() - this.lastSaved < 10000) { return; }
    this.lastSaved = Date.now();
    this.record(this.recordId, this.latestTime / 1000, this.duration / 1000);
  }

  private toggle(): void {
    const av = this.av;
    if (!av || !this.ready()) { return; }
    const result = this.state === 'playing' ? av.pause() : av.play();
    result.catch(() => { if (this.active) { this.notice('无法切换播放状态'); } });
  }

  private seek(time: number): void {
    if (!this.ready() || this.duration <= 0) { return; }
    try {
      this.clearSubtitle();
      this.av?.seek(Math.round(Math.max(0, Math.min(this.duration, time))), media.SeekMode.SEEK_CLOSEST);
    } catch {}
  }

  private speed(index: number): void {
    if (!this.ready()) { return; }
    try {
      this.av?.setSpeed(SPEEDS[index]);
      this.rate = index;
    } catch { this.notice('系统无法切换此倍速'); }
  }

  private startHold(left: boolean): void {
    if (!this.ready() || this.hint) { return; }
    this.previousSpeed = this.rate;
    if (left && this.duration > 0) {
      this.hint = '快退';
      this.seek(this.latestTime - 5000);
      this.rewindTimer = setInterval(() => this.seek(this.latestTime - 5000), 500);
    } else if (!left) {
      this.speed(this.rate >= 5 ? 6 : 5);
      this.hint = SPEED_LABELS[this.rate] + ' 快进';
    }
  }

  private endHold(): void {
    if (this.rewindTimer !== -1) {
      clearInterval(this.rewindTimer);
      this.rewindTimer = -1;
    }
    if (this.active && this.hint && this.rate !== this.previousSpeed) { this.speed(this.previousSpeed); }
    this.hint = '';
  }

  private time(ms: number): string {
    const seconds = Math.max(0, Math.floor(ms / 1000));
    return Math.floor(seconds / 60).toString().padStart(2, '0') + ':' + (seconds % 60).toString().padStart(2, '0');
  }

  @Builder
  Choice(label: string, selected: boolean, action: () => void) {
    Button(label).playerStyle(selected).onClick(action)
  }

  private showMenu(name: string): void {
    this.menu = this.menu === name ? '' : name;
  }

  private setQuality(value: number): void {
    this.menu = '';
    try { this.av?.setBitrate(value); } catch { this.notice('系统无法切换此画质'); }
  }

  build() {
    Column() {
      Stack({ alignContent: Alignment.Center }) {
        XComponent({ id: 'jian-native-video', type: XComponentType.SURFACE, controller: this.controller })
          .width('100%').height('100%').scale({ x: this.scaleFactor, y: this.scaleFactor })
          .onLoad(() => { this.attach(this.controller.getXComponentSurfaceId()); })
        Column().width('100%').height('100%')
          .gesture(GestureGroup(GestureMode.Exclusive,
            TapGesture({ count: 2 }).onAction(() => this.toggle()),
            PanGesture({ direction: PanDirection.Horizontal, distance: 15 })
              .onActionStart(() => { this.gestureStart = this.latestTime; })
              .onActionEnd((event) => this.seek(this.gestureStart + event.offsetX * 200)),
            PinchGesture().onActionStart(() => { this.originalScale = this.scaleFactor; })
              .onActionUpdate((event) => { this.scaleFactor = Math.max(1, Math.min(3, this.originalScale * event.scale)); }),
            LongPressGesture({ duration: 450 }).onAction((event) => {
              const finger = event.fingerList[0];
              if (finger) { this.startHold(finger.localX < this.playerWidth / 2); }
            }).onActionEnd(() => this.endHold()).onActionCancel(() => this.endHold())
          ))
        if (this.pipActive) {
          Text('正在画中画播放，点小窗可关闭或还原').fontSize(15).fontColor(Color.White).hitTestBehavior(HitTestMode.None)
        } else if (!this.ready()) {
          Text('正在打开视频…').fontSize(15).fontColor(Color.White).hitTestBehavior(HitTestMode.None)
        }
        if (this.hint) {
          Text(this.hint).fontSize(16).fontColor(Color.White).backgroundColor('#B0000000').padding(10)
            .borderRadius(14).hitTestBehavior(HitTestMode.None)
        }
        if (this.subtitle && !this.pipActive) {
          Column() {
            Text(this.subtitle).fontSize(18).fontColor(Color.White).backgroundColor('#B0000000')
              .padding(6).textAlign(TextAlign.Center)
          }.width('100%').height('100%').justifyContent(FlexAlign.End).padding(12).hitTestBehavior(HitTestMode.None)
        }
      }.width('100%').layoutWeight(1).clip(true).backgroundColor(Color.Black)
        .onAreaChange((_previous, area) => { this.playerWidth = Number(area.width); })
      if (this.ready()) {
        Row({ space: 8 }) {
          Button(this.state === 'playing' ? '暂停' : (this.state === 'completed' ? '重播' : '播放'))
            .playerStyle(false).onClick(() => this.toggle())
          Text(this.time(this.playedTime)).fontColor(Color.White).fontSize(13)
          if (this.duration > 0) {
            Slider({ min: 0, max: this.duration, value: this.playedTime, step: 100 }).layoutWeight(1)
              .onChange((value: number, mode: SliderChangeMode) => {
                this.playedTime = value;
                this.seeking = mode === SliderChangeMode.Begin || mode === SliderChangeMode.Moving;
                if (!this.seeking) { this.seek(value); }
              })
            Text(this.time(this.duration)).fontColor(Color.White).fontSize(13)
          } else {
            Blank()
          }
          Button(this.expanded ? '退出全屏' : '全屏').playerStyle(false).onClick(() => this.expand())
        }.width('100%').padding({ left: 7, right: 7, top: 4 })
        if (this.menu) {
          Scroll() {
            Row({ space: 6 }) {
              if (this.menu === '倍速') {
                ForEach(SPEED_LABELS, (label: string, index: number) => {
                  this.Choice(label, this.rate === index, () => { this.speed(index); this.menu = ''; })
                }, (label: string) => label)
              } else if (this.menu === '画质') {
                ForEach(this.quality, (value: number) => {
                  this.Choice((value / 1000000).toFixed(2) + ' Mbps', value === this.bitrate,
                    () => this.setQuality(value))
                }, (value: number) => value.toString())
              } else {
                if (this.menu === '字幕') {
                  this.Choice('载入 SRT / VTT', false, () => { this.loadCaptions(); })
                  if (this.localCues.length) {
                    this.Choice('本地字幕', this.localSubtitle, () => {
                      this.localSubtitle = true;
                      this.menu = '';
                      this.refreshSubtitle();
                    })
                  }
                  this.Choice('关闭字幕', !this.localSubtitle && !this.tracks.some((track: Track) => track.type === SUBTITLE &&
                    this.selected.includes(track.index)), () => { this.selectTrack(-1); })
                }
                ForEach(this.tracks.filter((track: Track) => track.type === (this.menu === '音轨' ? AUDIO : SUBTITLE)),
                  (track: Track) => {
                    this.Choice(track.label, (track.type !== SUBTITLE || !this.localSubtitle) &&
                      this.selected.includes(track.index), () => { this.selectTrack(track.index); })
                  }, (track: Track) => track.index.toString())
              }
            }.padding({ left: 7, right: 7 })
          }.scrollable(ScrollDirection.Horizontal).width('100%').height(40)
        }
        Scroll() {
          Row({ space: 6 }) {
            if (this.tracks.filter((track: Track) => track.type === AUDIO).length > 1) {
              this.Choice('音轨', this.menu === '音轨', () => this.showMenu('音轨'))
            }
            this.Choice('字幕', this.menu === '字幕' || this.localSubtitle, () => this.showMenu('字幕'))
            if (this.quality.length > 1) {
              this.Choice('画质', this.menu === '画质', () => this.showMenu('画质'))
            }
            if (this.pipAvailable && this.videoSize.length) {
              Button(this.pipActive ? '关闭画中画' : '画中画').playerStyle(this.pipActive).onClick(() => { this.togglePip(); })
            }
            Button(SPEED_LABELS[this.rate]).playerStyle(this.menu === '倍速').onClick(() => this.showMenu('倍速'))
            Button(this.muted ? '恢复声音' : '静音').playerStyle(this.muted).onClick(() => {
              try {
                this.av?.setVolume(this.muted ? 1 : 0);
                this.muted = !this.muted;
              } catch { this.notice('此视频无法调节音量'); }
            })
            Button(this.looping ? '取消循环' : '循环').playerStyle(this.looping).onClick(() => {
              try {
                if (this.av) { this.av.loop = !this.looping; this.looping = !this.looping; }
              } catch { this.notice('此视频不支持循环'); }
            })
            if (this.scaleFactor > 1) {
              this.Choice('复原画面', false, () => { this.scaleFactor = 1; })
            }
          }.padding({ left: 7, right: 7 })
        }.scrollable(ScrollDirection.Horizontal).width('100%').height(44)
      }
    }.width('100%').height('100%').backgroundColor('#101923')
  }
}
