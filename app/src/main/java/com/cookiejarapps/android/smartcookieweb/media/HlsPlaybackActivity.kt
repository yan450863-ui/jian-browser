package com.cookiejarapps.android.smartcookieweb.media

import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Bundle
import android.text.Layout
import android.text.format.DateUtils
import android.util.Rational
import com.simpleplayer.app.VideoPlaybackModule
import com.simpleplayer.app.ZoomState
import android.view.Gravity
import android.view.MotionEvent
import android.view.SurfaceView
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.AppCompatSeekBar
import androidx.appcompat.widget.PopupMenu
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.VideoSize
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.HlsManifest
import androidx.media3.exoplayer.hls.playlist.HlsMediaPlaylist
import androidx.media3.ui.SubtitleView
import com.cookiejarapps.android.smartcookieweb.R
import com.cookiejarapps.android.smartcookieweb.components.toolbar.JianChromeStyle
import com.cookiejarapps.android.smartcookieweb.downloads.JianDownloadHandoff
import com.cookiejarapps.android.smartcookieweb.downloads.showDownloadConfirmation
import com.simpleplayer.app.PlaybackRules
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.text.NumberFormat
import java.util.Locale
import java.util.UUID
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt
import mozilla.components.ui.icons.R as Icons

@androidx.annotation.OptIn(UnstableApi::class)
internal class HlsPlaybackActivity : AppCompatActivity() {
    private lateinit var source: String
    private var sourceReferrer: String? = null
    private var hls = false
    private var local = false
    private var localOrientation = LocalVideoOrientationPolicy()
    private lateinit var preview: PreviewSource
    private lateinit var cacheStatus: TextView
    private lateinit var stage: FrameLayout
    private lateinit var surface: SurfaceView
    private lateinit var subtitles: SubtitleView
    private lateinit var status: TextView
    private lateinit var controls: LinearLayout
    private lateinit var timelineRow: LinearLayout
    private lateinit var timeline: AppCompatSeekBar
    private lateinit var elapsed: TextView
    private lateinit var seekBack: android.widget.ImageButton
    private lateinit var seekForward: android.widget.ImageButton
    private lateinit var liveRow: LinearLayout
    private lateinit var liveStatus: TextView
    private lateinit var goLive: MaterialButton
    private lateinit var quality: MaterialButton
    private lateinit var download: View
    private lateinit var more: View
    private lateinit var toggle: android.widget.ImageButton
    private lateinit var mute: android.widget.ImageButton
    private lateinit var pip: View
    private var player: ExoPlayer? = null
    private var videoSize = VideoSize.UNKNOWN
    private var hasVideoFrame = false
    private var position = 0L
    private var playOnStart = true
    private var preferredSpeed = 1f
    private var muted = false
    private var restoreSpeed = false
    private var failure: HlsPlaybackFailure? = null
    private val failed get() = failure != null
    private var attemptedLiveRecovery = false
    private var dragging = false
    private var cancelledDrag = false
    private var qualityAvailable = false
    private var speedAvailable = false
    private var muteAvailable = false
    private var audioAvailable = false
    private var subtitleAvailable = false
    private var downloadAvailable = false
    private var qualityDialog: AlertDialog? = null
    private var choicePopup: android.widget.PopupWindow? = null
    private var audioDialog: AlertDialog? = null
    private var subtitleDialog: AlertDialog? = null
    private var downloadDialog: AlertDialog? = null
    private var moreMenu: PopupMenu? = null
    private var videoOverride: TrackSelectionOverride? = null
    private var requestedHeight = 0
    private var qualitySwitchPositionMs = C.TIME_UNSET
    private var qualitySwitchPlayWhenReady = false
    private var resumePoint: PlaybackResumeStore.Point? = null
    private var resumeDialog: AlertDialog? = null
    private val qualitySwitchFallback = Runnable {
        player?.let { current ->
            if (qualitySwitchPositionMs != C.TIME_UNSET) {
                val target = qualitySwitchPositionMs
                qualitySwitchPositionMs = C.TIME_UNSET
                if (!current.isCurrentMediaItemLive && target > 0 && kotlin.math.abs(current.currentPosition - target) > 1_500) {
                    current.seekTo(target)
                }
                current.playWhenReady = qualitySwitchPlayWhenReady
            }
        }
    }
    private var audioOverride: TrackSelectionOverride? = null
    private var subtitleOverride: TrackSelectionOverride? = null
    private var subtitlesOff = false
    private var pendingAudio: String? = null
    private var pendingSubtitle: String? = null
    private var pipActions: PipActions? = null
    private val liveWindow = Timeline.Window()
    private val timelineTick = Runnable { renderTimeline() }
    private val speedFormatter by lazy { NumberFormat.getNumberInstance().apply { maximumFractionDigits = 2 } }

    private data class VideoQuality(val height: Int, val bitrate: Int, val override: TrackSelectionOverride)
    private data class TrackChoice(val name: String, val override: TrackSelectionOverride)

    private enum class PlaybackControl(val label: Int, val icon: Int) {
        Play(R.string.jian_playback_play, Icons.drawable.mozac_ic_play_fill_24),
        Pause(R.string.jian_playback_pause, Icons.drawable.mozac_ic_pause_24),
        Retry(R.string.jian_playback_retry, R.drawable.jian_chrome_reload),
        Back(R.string.jian_playback_backward_description, Icons.drawable.mozac_ic_seek_backward_fill_24),
        Forward(R.string.jian_playback_forward_description, Icons.drawable.mozac_ic_seek_forward_fill_24),
    }

    private lateinit var infoPanel: View
    private lateinit var centerButtons: View
    private lateinit var bottomBar: View
    private lateinit var saveButton: View
    private lateinit var speedButton: TextView
    private lateinit var lockButton: android.widget.ImageButton
    private var locked = false
    private var showingControls = true
    private val landscape get() = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    private val hideControls = Runnable {
        if (player?.isPlaying == true && moreMenu == null && choicePopup == null && held == 0 && !dragging && !isInPictureInPictureMode &&
            !getSystemService(android.view.accessibility.AccessibilityManager::class.java).isTouchExplorationEnabled) {
            showingControls = false
            syncChrome()
        }
    }

    private fun reveal() {
        showingControls = true
        stage.removeCallbacks(hideControls)
        stage.postDelayed(hideControls, 3600)
        syncChrome()
    }

    private val immersive get() = local || landscape
    private lateinit var rotateButton: ImageView
    private lateinit var scrubLabel: TextView
    private var loop = false
    private var lastImmersive: Boolean? = null
    private val overlayContext by lazy {
        androidx.appcompat.view.ContextThemeWrapper(this, R.style.JianPlaybackOverlay)
    }
    private val topShade by lazy {
        android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(0xe6000000.toInt(), 0xb0000000.toInt(), 0))
    }

    private fun syncChrome() {
        if (!::infoPanel.isInitialized) return
        val pipMode = isInPictureInPictureMode
        val full = pipMode || immersive
        val root = stage.parent as LinearLayout
        if (!immersive) locked = false
        if (lastImmersive != full) {
            lastImmersive = full
            root.setBackgroundColor(if (full) Color.BLACK else getColor(R.color.jian_browser_surface))
            val bars = androidx.core.view.WindowCompat.getInsetsController(window, root)
            bars.systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            bars.isAppearanceLightStatusBars = !full && resources.getBoolean(R.bool.jian_light_bars)
            bars.isAppearanceLightNavigationBars = !full && resources.getBoolean(R.bool.jian_light_bars)
            if (full) bars.hide(WindowInsetsCompat.Type.systemBars()) else bars.show(WindowInsetsCompat.Type.systemBars())
            (controls.parent as? android.view.ViewGroup)?.removeView(controls)
            if (full) stage.addView(controls, FrameLayout.LayoutParams(-1, -2, Gravity.TOP))
            else root.addView(controls, 0, LinearLayout.LayoutParams(-1, -2))
            controls.background = if (full) topShade else null
            val tint = if (full) Color.WHITE else getColor(R.color.jian_browser_ink)
            for (i in 0 until controls.childCount) {
                when (val child = controls.getChildAt(i)) {
                    is ImageView -> child.imageTintList = ColorStateList.valueOf(tint)
                    is TextView -> {
                        child.setTextColor(tint)
                        child.setShadowLayer(if (full) 5f else 0f, 0f, 1f, Color.BLACK)
                    }
                }
            }
            ViewCompat.requestApplyInsets(root)
        }
        rotateButton.setImageResource(if (landscape) R.drawable.jian_chrome_fullscreen_exit else R.drawable.jian_chrome_fullscreen)
        rotateButton.contentDescription = if (landscape) "切换竖屏" else "切换横屏"
        resetZoom.isVisible = zoom.isTransformed && showingControls && !pipMode && !locked
        lockButton.isVisible = immersive && showingControls && !pipMode
        val lockLabel = if (locked) "解锁" else "锁定"
        if (lockButton.contentDescription != lockLabel) {
            lockButton.contentDescription = lockLabel
            lockButton.tooltipText = lockLabel
            lockButton.setImageResource(if (locked) R.drawable.jian_player_unlock else R.drawable.jian_player_lock)
        }
        infoPanel.isVisible = !full
        centerButtons.isVisible = !pipMode && showingControls && !locked && !scrubLabel.isVisible
        bottomBar.isVisible = !pipMode && showingControls && !locked
        controls.isVisible = !pipMode && (!full || showingControls && !locked)
        saveButton.isVisible = downloadAvailable
        download.isVisible = full && downloadAvailable && resources.configuration.screenWidthDp >= 360
        val params = stage.layoutParams as LinearLayout.LayoutParams
        val weight = if (full) 1f else 0f
        val metrics = resources.displayMetrics
        val height = if (full) 0 else minOf(metrics.widthPixels * 9 / 16, metrics.heightPixels / 2)
        if (params.weight != weight || params.height != height) {
            params.weight = weight
            params.height = height
            stage.layoutParams = params
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        cancelGestures()
        choicePopup?.dismiss()
        super.onConfigurationChanged(newConfig)
        if (::infoPanel.isInitialized) {
            controls.requestLayout()
            bottomBar.requestLayout()
            reveal()
            updateLocalVideoOrientation()
        }
    }

    // VideoSize already includes the renderer's rotation and pixel-aspect correction.
    // Never swap dimensions again here, or a phone video recorded at 90/270° rotates the wrong way.
    private fun updateLocalVideoOrientation() {
        if (!local || isFinishing || isDestroyed || isInPictureInPictureMode || isInMultiWindowMode) return
        val choice = localOrientation.resolve(videoAspect()) ?: return
        val target = when (choice) {
            LocalVideoOrientation.Portrait -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            LocalVideoOrientation.Landscape -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        }
        if (requestedOrientation != target) requestedOrientation = target
    }

    private fun chooseManualOrientation(choice: LocalVideoOrientation) {
        if (local) localOrientation.manual(choice)
        requestedOrientation = when (choice) {
            LocalVideoOrientation.Portrait -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            LocalVideoOrientation.Landscape -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        }
    }

    override fun onMultiWindowModeChanged(inMultiWindowMode: Boolean, newConfig: Configuration) {
        super.onMultiWindowModeChanged(inMultiWindowMode, newConfig)
        if (!inMultiWindowMode) updateLocalVideoOrientation()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, false)
        aspectMode = savedInstanceState?.getInt("aspectMode") ?: 0
        holdSpeed = preferences.getFloat("hold", 2f).takeIf { it in HOLD_SPEEDS } ?: 2f
        jumpSeconds = PlaybackRules.validJump(preferences.getInt("jump", 10))
        loop = savedInstanceState?.getBoolean("loop") ?: false
        local = intent.data?.scheme == "content"
        hls = !local && intent.getBooleanExtra(IS_HLS, false)
        val address = if (local) intent.dataString else intent.dataString?.let { JianDownloadHandoff.publicUrl(it, privateMode = false) }
        if (address == null) { finish(); return }
        source = address
        requestedHeight = savedInstanceState?.getInt("qualityHeight") ?: intent.getIntExtra("qualityHeight", 0)
        sourceReferrer = hlsRequestHeaders(intent.getStringExtra(SOURCE_REFERRER))["Referer"]
        position = savedInstanceState?.getLong(POSITION) ?: intent.getLongExtra(POSITION, 0L)
        if (local) {
            val restored = savedInstanceState?.getString(LOCAL_ORIENTATION)
            localOrientation = LocalVideoOrientationPolicy(LocalVideoOrientation.entries.firstOrNull { it.name == restored })
        } else if (savedInstanceState == null && position <= 0) {
            resumePoint = PlaybackResumeStore.find(this, source)
        } else {
            // Preserve an unanswered resume prompt across activity recreation.
            resumePoint = savedInstanceState?.getLong(PENDING_RESUME_POSITION, -1L)
                ?.takeIf { it > 0L }?.let { PlaybackResumeStore.Point(it) }
        }
        preview = PreviewSource(applicationContext, source, sourceReferrer)
        if (!local) PreviewCache.watch(this)
        playOnStart = savedInstanceState?.getBoolean(PLAY, true) ?: true
        preferredSpeed = (savedInstanceState?.getFloat(SPEED, 1f) ?: preferences.getFloat("speed", 1f)).takeIf { it in SPEEDS } ?: 1f
        muted = savedInstanceState?.getBoolean(MUTED) ?: false
        subtitlesOff = savedInstanceState?.getBoolean(SUBTITLES_OFF) ?: false
        pendingAudio = savedInstanceState?.getString(AUDIO_CHOICE)
        if (!subtitlesOff) pendingSubtitle = savedInstanceState?.getString(SUBTITLE_CHOICE)
        val size = JianChromeStyle.dp(this, 48)
        surface = SurfaceView(this)
        subtitles = SubtitleView(this).apply {
            setUserDefaultStyle()
            setUserDefaultTextSize()
        }
        stage = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            addView(surface, FrameLayout.LayoutParams(-1, -1, Gravity.CENTER))
            addView(subtitles, FrameLayout.LayoutParams(-1, -1, Gravity.CENTER))
            addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> fitVideo() }
        }
        attachVideoSeekGesture()
        status = TextView(this).apply {
            gravity = Gravity.CENTER
            setTextColor(getColor(R.color.jian_browser_ink))
            setPadding(size / 3, size / 4, size / 3, size / 4)
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        cacheStatus = TextView(this).apply {
            textSize = 12f
            gravity = Gravity.CENTER
            setTextColor(getColor(R.color.jian_browser_muted))
            setPadding(0, size / 10, 0, 0)
            isVisible = false
        }
        timelineRow = createTimeline(size)
        updateJumpLabels()
        liveRow = createLiveRow(size)
        fun icon(drawable: Int, label: Int, click: () -> Unit) =
            JianChromeStyle.icon(this, drawable, getString(label), click = click)
        toggle = icon(PlaybackControl.Play.icon, PlaybackControl.Play.label) {
            val current = player ?: return@icon
            performPlaybackControl(current, playbackControl(current))
        }
        mute = icon(Icons.drawable.mozac_ic_audio_24, R.string.jian_playback_mute, ::toggleMute)
            .apply { isVisible = false }
        pip = icon(R.drawable.jian_video_pip, R.string.jian_playback_pip) {
            if (!enterPip()) {
                Toast.makeText(this, R.string.jian_playback_pip_unavailable, Toast.LENGTH_SHORT).show()
            }
        }.apply { isVisible = packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE) }
        quality = MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            mediaStyle()
            minimumHeight = size
            isAllCaps = false
            isVisible = false
            setOnClickListener { chooseQuality() }
        }
        download = JianChromeStyle.icon(this, R.drawable.jian_chrome_download, getString(R.string.jian_playback_download),
            click = ::offerDownload).apply { isVisible = false }
        more = icon(R.drawable.jian_chrome_more, R.string.jian_hls_more_controls, ::showMoreControls)
            .apply { isVisible = false }
        controls = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(icon(R.drawable.jian_chrome_back, R.string.jian_playback_close) { finish() }, size, size)
            addView(download, size, size)
            addView(pip, size, size)
            more.isVisible = true
            addView(more, size, size)
        }
        fun dp(n: Int) = JianChromeStyle.dp(this, n)
        fun label(value: String, color: Int, sp: Int, click: (() -> Unit)? = null) = TextView(this).apply {
            text = value
            textSize = sp.toFloat()
            setTextColor(color)
            gravity = Gravity.CENTER_VERTICAL
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(dp(16), dp(10), dp(16), dp(10))
            if (click != null) {
                gravity = Gravity.CENTER
                minimumHeight = size
                setOnClickListener { click() }
            }
        }
        val ink = getColor(R.color.jian_browser_ink)
        val titleText = cleanVideoTitle(intent.getStringExtra("mediaTitle"))
            ?: cleanVideoTitle(intent.getStringExtra(FILE_NAME)) ?: cleanVideoTitle(intent.getStringExtra(PAGE_TITLE))
            ?: cleanVideoTitle(intent.data?.lastPathSegment) ?: "视频"
        centerButtons = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            for (button in listOf(seekBack, toggle, seekForward)) {
                button.imageTintList = ColorStateList.valueOf(Color.WHITE)
                button.tile(if (button === toggle) 0x99000000.toInt() else 0x50000000, 32)
                val side = if (button === toggle) dp(60) else size
                addView(button, LinearLayout.LayoutParams(side, side).apply { setMargins(dp(9), 0, dp(9), 0) })
            }
        }
        timeline.progressTintList = ColorStateList.valueOf(getColor(R.color.jian_brand))
        timeline.progressBackgroundTintList = ColorStateList.valueOf(0x55ffffff)
        timeline.thumbTintList = ColorStateList.valueOf(Color.WHITE)
        elapsed.setTextColor(-1)
        elapsed.setShadowLayer(4f, 0f, 1f, Color.BLACK)
        val rotate = JianChromeStyle.icon(this, R.drawable.jian_chrome_fullscreen, "切换横屏") {
            chooseManualOrientation(if (landscape) LocalVideoOrientation.Portrait else LocalVideoOrientation.Landscape)
        }
        rotateButton = rotate
        listOf(mute, rotate).forEach { it.imageTintList = ColorStateList.valueOf(Color.WHITE) }
        speedButton = label("倍速", Color.WHITE, 16, ::chooseSpeed).apply {
            setOnLongClickListener { chooseHold(it); true }
            setPadding(dp(8), 0, dp(8), 0)
            minimumWidth = size
            setSingleLine()
            isVisible = false
        }
        quality.apply {
            backgroundTintList = ColorStateList.valueOf(Color.TRANSPARENT)
            setTextColor(Color.WHITE)
            setPadding(dp(8), 0, dp(8), 0)
            setSingleLine()
        }
        val actions = object : LinearLayout(this) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                val available = MeasureSpec.getSize(widthMeasureSpec) - paddingLeft - paddingRight
                val natural = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
                var space = available - size
                if (timelineRow.isVisible) {
                    elapsed.measure(natural, natural)
                    space -= elapsed.measuredWidth
                }
                speedButton.measure(natural, natural)
                quality.measure(natural, natural)
                speedButton.isVisible = speedAvailable && space >= speedButton.measuredWidth
                if (speedButton.isVisible) space -= speedButton.measuredWidth
                quality.isVisible = qualityAvailable && space >= quality.measuredWidth
                if (quality.isVisible) space -= quality.measuredWidth
                mute.isVisible = muteAvailable && space >= size
                super.onMeasure(widthMeasureSpec, heightMeasureSpec)
            }
        }.apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), 0, dp(4), 0)
            addView(elapsed, LinearLayout.LayoutParams(0, -2, 1f))
            addView(mute, size, size)
            addView(speedButton, -2, size)
            addView(quality, -2, size)
            addView(rotate, size, size)
        }
        bottomBar = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(0, 0xa6000000.toInt(), 0xe6000000.toInt()))
            addView(timelineRow, -1, -2)
            addView(liveRow, -1, -2)
            addView(actions, LinearLayout.LayoutParams(-1, -2).apply { topMargin = -dp(6) })
        }
        scrubLabel = label("", Color.WHITE, 17).apply {
            tile(0xb0000000.toInt(), 12)
            isVisible = false
        }
        resetZoom = label("还原缩放", Color.WHITE, 14) {
            zoom.reset()
            applyZoom()
            reveal()
        }.apply { tile(0x80000000.toInt(), 20); isVisible = false }
        stage.addView(resetZoom, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = dp(66) })
        surface.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> applyZoom() }
        stage.addView(scrubLabel, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        stage.addView(centerButtons, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        stage.addView(bottomBar, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        status.setTextColor(-1)
        status.tile(0x99000000.toInt())
        stage.addView(status, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = dp(54) })
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(4), dp(12), dp(4), dp(20))
            cacheStatus.gravity = Gravity.START
            cacheStatus.setPadding(dp(16), 0, dp(16), dp(12))
            addView(cacheStatus)
            addView(LinearLayout(context).apply {
                setPadding(dp(16), dp(6), dp(12), 0)
                fun TextView.symbol(id: Int) {
                    setCompoundDrawablesRelativeWithIntrinsicBounds(id, 0, 0, 0)
                    compoundDrawableTintList = ColorStateList.valueOf(currentTextColor)
                    compoundDrawablePadding = dp(5)
                    setPadding(dp(9), 0, dp(9), 0)
                }
                saveButton = label("下载视频", getColor(R.color.jian_browser_surface), 15, ::offerDownload).apply { tile(getColor(R.color.jian_browser_focus), 24); symbol(R.drawable.jian_chrome_download) }
                addView(saveButton, LinearLayout.LayoutParams(0, size, 1f))
                if (!local && sourceReferrer != null) addView(label("分享", ink, 14) {
                    startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain")
                        .putExtra(Intent.EXTRA_TEXT, sourceReferrer), "分享网页"))
                }.apply { symbol(R.drawable.jian_chrome_share) })
            }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(18) })
            val others = relatedItems().filter { it.url != source }
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(View(context).apply { setBackgroundColor(getColor(R.color.jian_browser_menu_divider)) }, -1, dp(1))
                if (others.isNotEmpty()) addView(label("同页视频   " + others.size, ink, 16))
                others.forEach { item ->
                    addView(label(item.displayName(), ink, 15) {
                        if (open(this@HlsPlaybackActivity, item, intent.getStringExtra(PAGE_TITLE), related = relatedItems())) finish()
                    }.apply { gravity = Gravity.CENTER_VERTICAL; setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.mozac_ic_play_fill_24, 0, 0, 0); compoundDrawableTintList = ColorStateList.valueOf(ink); compoundDrawablePadding = dp(12) })
                }
                addView(label("下载管理", ink, 15) {
                    com.cookiejarapps.android.smartcookieweb.downloads.JianDownloadsActivity.open(this@HlsPlaybackActivity, false)
                }.apply {
                    gravity = Gravity.CENTER_VERTICAL
                    setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.jian_chrome_download, 0, R.drawable.jian_chrome_chevron_forward, 0)
                    compoundDrawableTintList = ColorStateList.valueOf(getColor(R.color.jian_browser_muted))
                    compoundDrawablePadding = dp(12)
                })
            }, -1, -2)
        }
        infoPanel = android.widget.ScrollView(this).apply { addView(panel) }
        lockButton = JianChromeStyle.icon(this, R.drawable.jian_player_lock, "锁定") {
            cancelGestures()
            locked = !locked
            reveal()
        }.apply {
            imageTintList = ColorStateList.valueOf(Color.WHITE)
            tile(0x73000000, 24)
        }
        stage.addView(lockButton, FrameLayout.LayoutParams(size, size, Gravity.START or Gravity.CENTER_VERTICAL).apply { marginStart = dp(12) })
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(getColor(R.color.jian_browser_surface))
            addView(controls, -1, -2)
            addView(stage, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(infoPanel, LinearLayout.LayoutParams(-1, 0, 1f))
        }
        controls.addView(label(titleText, ink, 16).apply {
            setSingleLine()
            setPadding(0, 0, dp(8), 0)
            typeface = android.graphics.Typeface.create("sans-serif-medium", 0)
            setOnClickListener {
                val resolution = videoSize.takeIf { it.width > 0 && it.height > 0 }?.let { it.width.toString() + " × " + it.height }
                val duration = seekableDuration(player)?.let { PlaybackRules.time(it) }
                MaterialAlertDialogBuilder(overlayContext).setTitle(titleText)
                    .setMessage(listOfNotNull(if (local) "本地视频" else if (hls) "HLS" else "网络视频",
                        resolution, duration).joinToString("   ·   "))
                    .setPositiveButton("关闭", null).show()
            }
        }, 1, LinearLayout.LayoutParams(0, size, 1f))
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val safe = insets.getInsets(if (immersive) WindowInsetsCompat.Type.displayCutout() else
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            if (isInPictureInPictureMode || immersive) view.setPadding(0, 0, 0, 0)
            else view.setPadding(safe.left, safe.top, safe.right, safe.bottom)
            val left = if (immersive) safe.left else 0
            val right = if (immersive) safe.right else 0
            controls.setPadding(left + dp(4), if (immersive) safe.top + dp(4) else 0, right + dp(4), if (immersive) dp(12) else 0)
            bottomBar.setPadding(left, 0, right, if (immersive) safe.bottom + dp(4) else 0)
            (lockButton.layoutParams as FrameLayout.LayoutParams).apply { marginStart = left + dp(12) }
            insets
        }
        setContentView(root)
        reveal()
        render()
    }

    override fun onStart() {
        super.onStart()
        if (!::source.isInitialized || player != null) return
        downloadAvailable = !local && MediaDownloads.canSave(this)
        controls.requestLayout()
        bottomBar.requestLayout()
        failure = null
        attemptedLiveRecovery = false
        videoSize = VideoSize.UNKNOWN
        hasVideoFrame = false
        updateLocalVideoOrientation()
        restoreSpeed = preferredSpeed != 1f
        val stream = preview.stream(hls, local)
        val engine = ExoPlayer.Builder(this)
            .setSeekBackIncrementMs(SEEK_INTERVAL_MS)
            .setSeekForwardIncrementMs(SEEK_INTERVAL_MS)
            .build()
        player = engine
        if (loop) engine.repeatMode = Player.REPEAT_MODE_ONE
        if (pip.isVisible) pipActions = PipActions()
        engine.addListener(object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) {
                if (this@HlsPlaybackActivity.player !== player) return
                if (!failed && (pendingAudio != null || pendingSubtitle != null) &&
                    (events.contains(Player.EVENT_TRACKS_CHANGED) || events.contains(Player.EVENT_PLAYBACK_STATE_CHANGED))) {
                    restoreTrackChoices(player)
                }
                if (events.contains(Player.EVENT_TRACKS_CHANGED) && requestedHeight != 0 && !failed) {
                    val available = videoQualities(player)
                    val target = available.map { it.height }.resolveQuality(requestedHeight)
                    val choice = available.firstOrNull { it.height == target }
                    if (choice != null && choice.override != videoOverride) {
                        videoOverride = choice.override
                        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                            .setOverrideForType(choice.override).build()
                    }
                }
                if (events.contains(Player.EVENT_TRACKS_CHANGED) && qualitySwitchPositionMs != C.TIME_UNSET &&
                    (requestedHeight == 0 || videoSize.height == requestedHeight)) {
                    val savedPosition = qualitySwitchPositionMs
                    qualitySwitchPositionMs = C.TIME_UNSET
                    stage.removeCallbacks(qualitySwitchFallback)
                    if (!player.isCurrentMediaItemLive && savedPosition > 0 &&
                        kotlin.math.abs(player.currentPosition - savedPosition) > 1_500) player.seekTo(savedPosition)
                    player.playWhenReady = qualitySwitchPlayWhenReady
                }
                if (events.contains(Player.EVENT_IS_PLAYING_CHANGED) && player.isPlaying) reveal()
                render()
            }
            override fun onVideoSizeChanged(size: VideoSize) {
                if (player !== engine) return
                videoSize = size
                if (local) {
                    syncChrome()
                    updateLocalVideoOrientation()
                }
                fitVideo()
                updatePipButton()
            }
            override fun onRenderedFirstFrame() {
                hasVideoFrame = true
                updatePipButton()
            }
            override fun onCues(cueGroup: CueGroup) {
                if (player === engine && !subtitlesOff && !failed) subtitles.setCues(cueGroup.cues)
            }
            override fun onPlayerError(error: PlaybackException) {
                if (player === engine) {
                    subtitles.setCues(emptyList())
                    handlePlaybackError(engine, error)
                }
            }
        })
        engine.setAudioAttributes(AudioAttributes.DEFAULT, true)
        if (muted) engine.mute()
        if (videoOverride != null || audioOverride != null || subtitleOverride != null || subtitlesOff) {
            val parameters = engine.trackSelectionParameters.buildUpon()
            videoOverride?.let { parameters.setOverrideForType(it) }
            audioOverride?.let { parameters.setOverrideForType(it) }
            subtitleOverride?.let { parameters.setOverrideForType(it) }
            parameters.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, subtitlesOff)
            engine.trackSelectionParameters = parameters.build()
        }
        engine.setVideoSurfaceView(surface)
        engine.setMediaSource(stream)
        if (position > 0) engine.seekTo(position)
        val savedPoint = resumePoint
        engine.playWhenReady = playOnStart && savedPoint == null
        engine.prepare()
        if (savedPoint != null) {
            resumeDialog = MaterialAlertDialogBuilder(overlayContext)
                .setTitle(R.string.jian_playback_resume_title)
                .setMessage(getString(R.string.jian_playback_resume_message,
                    DateUtils.formatElapsedTime(savedPoint.positionMs / 1000)))
                .setPositiveButton(R.string.jian_playback_resume) { _, _ ->
                    if (player === engine && !isFinishing) {
                        position = savedPoint.positionMs
                        engine.seekTo(position)
                        engine.playWhenReady = playOnStart
                    }
                    resumePoint = null
                    resumeDialog = null
                }
                .setNegativeButton(R.string.jian_playback_restart) { _, _ ->
                    if (player === engine && !isFinishing) {
                        PlaybackResumeStore.clear(this, source)
                        position = 0L
                        engine.seekToDefaultPosition()
                        engine.playWhenReady = playOnStart
                    }
                    resumePoint = null
                    resumeDialog = null
                }
                .create().also { dialog ->
                    dialog.setOnCancelListener {
                        if (player === engine && !isFinishing) {
                            position = savedPoint.positionMs
                            engine.seekTo(position)
                            engine.playWhenReady = playOnStart
                        }
                        resumePoint = null
                        resumeDialog = null
                    }
                    dialog.show()
                }
        }
        render()
    }

    private fun playbackControl(current: Player?) = when {
        failed -> PlaybackControl.Retry
        current?.playWhenReady == true && current.playbackState != Player.STATE_ENDED -> PlaybackControl.Pause
        else -> PlaybackControl.Play
    }

    private fun handlePlaybackError(current: Player, error: PlaybackException) {
        val issue = hlsPlaybackFailure(error.errorCode)
        if (!attemptedLiveRecovery && issue == HlsPlaybackFailure.LiveWindow &&
            current.isCommandAvailable(Player.COMMAND_SEEK_TO_DEFAULT_POSITION) &&
            current.isCommandAvailable(Player.COMMAND_PREPARE)
        ) {
            attemptedLiveRecovery = true
            current.seekToDefaultPosition()
            current.prepare()
        } else {
            failure = issue
        }
        render()
    }

    private fun performPlaybackControl(current: Player, control: PlaybackControl) {
        when (control) {
            PlaybackControl.Pause -> current.pause()
            PlaybackControl.Play -> {
                if (current.playbackState == Player.STATE_ENDED) current.seekToDefaultPosition()
                current.play()
            }
            PlaybackControl.Retry -> {
                val issue = failure
                failure = null
                if (issue == HlsPlaybackFailure.LiveWindow && current.isCommandAvailable(Player.COMMAND_SEEK_TO_DEFAULT_POSITION)) {
                    current.seekToDefaultPosition()
                }
                current.prepare()
                current.play()
            }
            PlaybackControl.Back -> jump(current, PlaybackRules.LEFT)
            PlaybackControl.Forward -> jump(current, PlaybackRules.RIGHT)
        }
        render()
    }

    private fun canSkipOnDemand(current: Player): Boolean =
        !failed && isOnDemand(current) && current.isCurrentMediaItemSeekable && current.duration > 0 &&
            current.isCommandAvailable(Player.COMMAND_SEEK_BACK) && current.isCommandAvailable(Player.COMMAND_SEEK_FORWARD)

    private val preferences by lazy { getSharedPreferences("video_controls", MODE_PRIVATE) }
    private var holdSpeed = 2f
    private var jumpSeconds = 10
    private var aspectMode = 0
    private val zoom = ZoomState()
    private lateinit var gestures: VideoPlaybackModule
    private lateinit var resetZoom: TextView
    private var held = 0
    private var wasPlaying = false
    private var holdStart = 0L
    private var holdPosition = 0
    private var scrubbing = false
    private var scrubStart = 0
    private var scrubTarget = 0
    private val clearHint = Runnable {
        scrubLabel.isVisible = false
        syncChrome()
    }

    private fun hint(message: String, temporary: Boolean = true) {
        scrubLabel.removeCallbacks(clearHint)
        scrubLabel.text = message
        scrubLabel.isVisible = true
        centerButtons.isVisible = false
        if (temporary) scrubLabel.postDelayed(clearHint, 800)
    }

    private val rewind = object : Runnable {
        override fun run() {
            val current = player ?: return
            if (held != PlaybackRules.LEFT || failed) return
            val target = PlaybackRules.rewindPosition(holdPosition, android.os.SystemClock.uptimeMillis() - holdStart, holdSpeed)
            current.seekTo(target.toLong())
            hint("快退 " + speedLabel(holdSpeed) + "  ·  " + PlaybackRules.time(target.toLong()), false)
            if (target > 0) stage.postDelayed(this, 180)
        }
    }

    private fun finishTemporaryPlayback(commit: Boolean) {
        if (held == 0 && !scrubbing) return
        val restoreSpeed = held == PlaybackRules.RIGHT
        val seek = scrubbing && commit
        held = 0
        scrubbing = false
        dragging = false
        stage.removeCallbacks(rewind)
        scrubLabel.isVisible = false
        player?.let { current ->
            if (restoreSpeed && canSetOnDemandSpeed(current)) current.setPlaybackSpeed(preferredSpeed)
            if (seek && seekableDuration(current) != null) current.seekTo(scrubTarget.toLong())
            if (!failed) current.playWhenReady = wasPlaying
        }
        render()
    }

    private fun cancelGestures() {
        if (!::gestures.isInitialized) return
        gestures.cancel()
        finishTemporaryPlayback(false)
        scrubLabel.removeCallbacks(clearHint)
        scrubLabel.isVisible = false
    }

    private fun applyZoom() {
        val pipMode = isInPictureInPictureMode
        zoom.clamp(surface.width.toFloat(), surface.height.toFloat(), stage.width.toFloat(), stage.height.toFloat())
        surface.scaleX = if (pipMode) 1f else zoom.scale
        surface.scaleY = surface.scaleX
        surface.translationX = if (pipMode) 0f else zoom.x
        surface.translationY = if (pipMode) 0f else zoom.y
        resetZoom.isVisible = zoom.isTransformed && !pipMode && !locked && showingControls
    }

    private fun attachVideoSeekGesture() {
        val touch = View(this).apply {
            contentDescription = "双击中间播放或暂停，左右双击跳转，长按快退或加速，左滑区调亮度，右滑区调音量，双指缩放"
        }
        stage.addView(touch, FrameLayout.LayoutParams(-1, -1))
        gestures = VideoPlaybackModule(this, touch, object : VideoPlaybackModule.Host {
            override fun enabled() = !locked && !isInPictureInPictureMode && player != null &&
                hasWindowFocus() && !isFinishing && resumeDialog == null
            override fun holding() = held != 0
            override fun canSeek() = hasVideoFrame && !dragging && seekableDuration(player) != null &&
                player?.let(::isOnDemand) == true
            override fun position() = player?.currentPosition?.coerceIn(0L, Int.MAX_VALUE.toLong())?.toInt() ?: 0
            override fun duration() = seekableDuration(player)?.coerceAtMost(Int.MAX_VALUE.toLong())?.toInt() ?: 0
            override fun tap() {
                if (isInPictureInPictureMode) return
                if (showingControls) { showingControls = false; syncChrome() } else reveal()
            }
            override fun doubleTap(zone: Int) {
                val current = player ?: return
                if (zone == PlaybackRules.CENTER) performPlaybackControl(current, playbackControl(current))
                else if (canSeek()) jump(current, zone)
            }
            override fun beginHold(zone: Int) {
                val current = player ?: return
                if (zone == PlaybackRules.CENTER || holding() || !canSeek() || !canSetOnDemandSpeed(current)) return
                if (zone == PlaybackRules.RIGHT && current.playbackState == Player.STATE_ENDED) return
                wasPlaying = current.playWhenReady && current.playbackState != Player.STATE_ENDED
                held = zone
                keepControls()
                if (zone == PlaybackRules.RIGHT) {
                    current.setPlaybackSpeed(holdSpeed)
                    current.play()
                    hint("加速播放 " + speedLabel(holdSpeed), false)
                } else {
                    current.pause()
                    holdPosition = position()
                    holdStart = android.os.SystemClock.uptimeMillis()
                    stage.post(rewind)
                }
            }
            override fun finishHold() { if (holding()) finishTemporaryPlayback(false) }
            override fun beginScrub() {
                val current = player ?: return
                scrubStart = position()
                scrubTarget = scrubStart
                scrubbing = true
                dragging = true
                wasPlaying = current.playWhenReady && current.playbackState != Player.STATE_ENDED
                current.pause()
                keepControls()
            }
            override fun previewScrub(target: Int) {
                scrubTarget = target
                val delta = (target - scrubStart) / 1000f
                showTime(target.toLong(), duration().toLong())
                timeline.progress = (target.toDouble() / duration().coerceAtLeast(1) * TIMELINE_STEPS).toInt()
                hint(String.format(Locale.ROOT, "%+.1f 秒  ·  %s", delta, PlaybackRules.time(target.toLong())), false)
            }
            override fun finishScrub(commit: Boolean) { if (scrubbing) finishTemporaryPlayback(commit) }
            override fun pinch(factor: Float, px: Float, py: Float, x: Float, y: Float) {
                if (!hasVideoFrame) return
                zoom.update(factor, px, py, x, y)
                applyZoom()
                hint("缩放 " + (zoom.scale * 100).roundToInt() + "%", true)
            }
            override fun keepControls() { stage.removeCallbacks(hideControls) }
            override fun scheduleHide() {
                stage.removeCallbacks(hideControls)
                stage.postDelayed(hideControls, 3600)
            }
            override fun hint(text: String, temporary: Boolean) = this@HlsPlaybackActivity.hint(text, temporary)
        })
    }

    private fun jump(current: Player, direction: Int) {
        val duration = current.duration.takeIf { it > 0 && isOnDemand(current) } ?: return
        if (!current.isCommandAvailable(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM)) return
        val at = (current.currentPosition + direction * jumpSeconds * 1000L).coerceIn(0L, duration)
        current.seekTo(at)
        if (!isInPictureInPictureMode) hint((if (direction < 0) "快退 " else "快进 ") + jumpSeconds + " 秒  ·  " + PlaybackRules.time(at))
    }

    private fun enterPip(): Boolean {
        val current = player ?: return false
        val actions = pipActions ?: return false
        val aspect = readyPipAspect(current) ?: return false
        val bounds = Rect().takeIf { surface.getGlobalVisibleRect(it) && !it.isEmpty }
        val ratio = Rational(hlsPipAspectNumerator(aspect), HLS_PIP_ASPECT_SCALE)
        return try {
            try {
                enterPictureInPictureMode(actions.params(current, ratio, bounds))
            } catch (_: IllegalArgumentException) {
                enterPictureInPictureMode(actions.params(current))
            }
        } catch (_: IllegalStateException) {
            false
        }
    }

    private fun videoAspect() = hlsDisplayAspect(videoSize.width, videoSize.height, videoSize.pixelWidthHeightRatio)

    private fun readyPipAspect(current: Player?): Double? = videoAspect()?.takeIf {
        hasVideoFrame && !failed && current?.playbackState == Player.STATE_READY &&
            current.currentTracks.isTypeSelected(C.TRACK_TYPE_VIDEO)
    }

    private fun updatePipButton() {
        pip.isEnabled = readyPipAspect(player) != null
    }

    private fun HlsMediaPlaylist.SegmentBase.hasEncryption(): Boolean =
        drmInitData != null || fullSegmentEncryptionKeyUri != null ||
            initializationSegment?.let { it.drmInitData != null || it.fullSegmentEncryptionKeyUri != null } == true

    private fun downloadIssue(): Int? {
        if (!hls) return null
        val manifest = player?.currentManifest as? HlsManifest ?: return R.string.jian_hls_download_no_manifest
        val playlist = manifest.mediaPlaylist
        if (!playlist.hasEndTag) return R.string.jian_hls_download_incomplete
        if (playlist.protectionSchemes != null || manifest.multivariantPlaylist.sessionKeyDrmInitData.isNotEmpty() ||
            manifest.multivariantPlaylist.tags.any { it.startsWith("#EXT-X-SESSION-KEY:") } ||
            playlist.segments.any { it.hasEncryption() || it.parts.any { part -> part.hasEncryption() } } ||
            playlist.trailingParts.any { it.hasEncryption() }
        ) return R.string.jian_hls_download_encrypted
        if (playlist.segments.isEmpty()) return R.string.jian_hls_download_incomplete
        return null
    }

    private fun relatedItems() = intent.getParcelableArrayListExtra<Bundle>("related").orEmpty().mapNotNull { data ->
        val url = data.getString("url") ?: return@mapNotNull null
        MediaSniffer.Candidate(url, if (data.getBoolean("hls")) MediaSniffer.Kind.HLS else MediaSniffer.Kind.Video,
            false, data.getString("file"), data.getString("mime"), data.getString("ref"), title = data.getString("title"))
    }

    private fun offerDownload() {
        if (local || isInPictureInPictureMode || downloadDialog?.isShowing == true) return
        downloadIssue()?.let { issue ->
            Toast.makeText(this, issue, Toast.LENGTH_SHORT).show()
            return
        }
        val item = MediaSniffer.Candidate(source, if (hls) MediaSniffer.Kind.HLS else MediaSniffer.Kind.Video,
            false, intent.getStringExtra(FILE_NAME), intent.getStringExtra(MEDIA_TYPE), sourceReferrer, title = intent.getStringExtra("mediaTitle"))
        val manifest = player?.currentManifest as? HlsManifest
        val variants = manifest?.multivariantPlaylist?.let(StreamQuality::variants).orEmpty().filterValues { it != source }
        val qualityChoice = com.cookiejarapps.android.smartcookieweb.downloads.DownloadQuality(variants,
            player?.let { videoQualities(it).firstOrNull { option -> option.override == videoOverride }?.height } ?: 0)
        downloadDialog = showDownloadConfirmation(this, MediaDownloads.proposal(this, item, intent.getStringExtra(PAGE_TITLE)),
            quality = qualityChoice,
            previewInfo = listOfNotNull(player?.videoFormat?.height?.takeIf { it > 0 }?.let { "当前画质    " + it + "p" },
                preview.bytes.get().takeIf { it > 0 }?.let { "试看缓存    " + android.text.format.Formatter.formatShortFileSize(this, it) }).joinToString("\n").ifEmpty { null },
            valid = { !isFinishing && player != null && downloadIssue() == null },
            local = { named, prompt ->
                MediaDownloads.enqueue(this, named, item.kind, qualityChoice.variant)
                prompt.dismiss()
            }, host = null)
    }

    private inner class PipActions {
        private val action = "$packageName.hls.pip.${UUID.randomUUID()}"
        private val pending = mutableMapOf<PlaybackControl, PendingIntent>()
        private val supportsSkipButtons = maxNumPictureInPictureActions >= 3
        private var shownControls: List<PlaybackControl> = emptyList()
        private val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.action != action || !isInPictureInPictureMode) return
                val current = player ?: return
                val requested = PlaybackControl.entries.getOrNull(intent.getIntExtra(PIP_CONTROL, -1)) ?: return
                if (requested in availableControls(current)) performPlaybackControl(current, requested)
            }
        }

        init {
            ContextCompat.registerReceiver(this@HlsPlaybackActivity, receiver, IntentFilter(action),
                ContextCompat.RECEIVER_NOT_EXPORTED)
        }

        private fun availableControls(current: Player): List<PlaybackControl> {
            val primary = playbackControl(current)
            val canSkip = supportsSkipButtons && current.playbackState == Player.STATE_READY && canSkipOnDemand(current)
            return if (canSkip) listOf(PlaybackControl.Back, primary, PlaybackControl.Forward) else listOf(primary)
        }

        private fun remoteAction(control: PlaybackControl): RemoteAction {
            val intent = pending.getOrPut(control) {
                PendingIntent.getBroadcast(this@HlsPlaybackActivity, control.ordinal,
                    Intent(action).setPackage(packageName).putExtra(PIP_CONTROL, control.ordinal),
                    PendingIntent.FLAG_IMMUTABLE)
            }
            val label = getString(control.label)
            return RemoteAction(Icon.createWithResource(this@HlsPlaybackActivity, control.icon), label, label, intent)
        }

        private fun params(controls: List<PlaybackControl>, ratio: Rational? = null, bounds: Rect? = null): PictureInPictureParams {
            shownControls = controls
            return PictureInPictureParams.Builder().setActions(controls.map(::remoteAction)).apply {
                ratio?.let(::setAspectRatio)
                bounds?.let(::setSourceRectHint)
            }.build()
        }

        fun params(current: Player, ratio: Rational? = null, bounds: Rect? = null): PictureInPictureParams =
            params(availableControls(current), ratio, bounds)

        fun update(current: Player) {
            val controls = availableControls(current)
            if (shownControls != controls) setPictureInPictureParams(params(controls))
        }

        fun release() {
            unregisterReceiver(receiver)
            pending.values.forEach { it.cancel() }
        }
    }

    private fun createTimeline(size: Int): LinearLayout {
        fun skipButton(control: PlaybackControl) = JianChromeStyle.icon(
            this, control.icon, getString(control.label), JianChromeStyle.Tone.Reading,
        ) {
            val current = player ?: return@icon
            if (!dragging && seekableDuration(current) != null && canSkipOnDemand(current)) {
                performPlaybackControl(current, control)
            }
        }.apply { isVisible = false }
        seekBack = skipButton(PlaybackControl.Back)
        seekForward = skipButton(PlaybackControl.Forward)
        elapsed = TextView(this).apply {
            gravity = Gravity.START
            textSize = 15f
            typeface = android.graphics.Typeface.create("sans-serif-medium", 0)
            fontFeatureSettings = "tnum"
            setTextColor(getColor(R.color.jian_browser_muted))
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        timeline = object : AppCompatSeekBar(this) {
            override fun onTouchEvent(event: MotionEvent): Boolean {
                if (event.actionMasked == MotionEvent.ACTION_CANCEL) cancelledDrag = true
                return super.onTouchEvent(event)
            }
        }.apply {
            max = TIMELINE_STEPS
            minimumHeight = size
            contentDescription = getString(R.string.jian_playback_timeline)
            val tint = ColorStateList.valueOf(getColor(R.color.jian_browser_reading_ink))
            progressTintList = tint
            thumbTintList = tint
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                    if (!fromUser) return
                    val current = player ?: return
                    val duration = seekableDuration(current) ?: return
                    val target = seekTarget(duration, progress)
                    showTime(target, duration)
                    if (!dragging) current.seekTo(target)
                }

                override fun onStartTrackingTouch(seekBar: SeekBar) {
                    stage.removeCallbacks(hideControls)
                    dragging = true
                    cancelledDrag = false
                }

                override fun onStopTrackingTouch(seekBar: SeekBar) {
                    reveal()
                    dragging = false
                    val current = player
                    val duration = seekableDuration(current)
                    if (!cancelledDrag && current != null && duration != null) {
                        current.seekTo(seekTarget(duration, seekBar.progress))
                    }
                    renderTimeline()
                }
            })
        }
        return LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            val padding = JianChromeStyle.dp(this@HlsPlaybackActivity, 4)
            setPaddingRelative(padding, 0, padding, 0)

            addView(timeline, LinearLayout.LayoutParams(0, -2, 3f))


            isVisible = false
        }
    }

    private fun seekableDuration(current: Player?): Long? {
        if (current == null || failed || isInPictureInPictureMode || current.isCurrentMediaItemLive ||
            !current.isCurrentMediaItemSeekable || !current.isCommandAvailable(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM)
        ) return null
        return current.duration.takeIf { it > 0L }
    }

    private fun seekTarget(duration: Long, progress: Int) =
        (duration * (progress.toDouble() / TIMELINE_STEPS)).toLong()

    private fun showTime(at: Long, duration: Long) {
        val label = getString(R.string.jian_playback_position,
            PlaybackRules.time(at), PlaybackRules.time(duration))
        if (elapsed.text != label) {
            elapsed.text = label
            ViewCompat.setStateDescription(timeline, label)
        }
    }

    private fun createLiveRow(size: Int): LinearLayout {
        liveStatus = TextView(this).apply { setTextColor(Color.WHITE) }
        goLive = MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            setText(R.string.jian_playback_go_live)
            minimumHeight = size
            isAllCaps = false
            setOnClickListener {
                val current = player ?: return@setOnClickListener
                if ((liveDelay(current) ?: 0L) >= LIVE_POSITION_TOLERANCE_MS) current.seekToDefaultPosition()
                renderTimeline()
            }
        }
        return LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = size
            val padding = JianChromeStyle.dp(this@HlsPlaybackActivity, 16)
            setPaddingRelative(padding, 0, padding, 0)
            addView(liveStatus, LinearLayout.LayoutParams(0, -2, 1f).apply {
                marginEnd = JianChromeStyle.dp(this@HlsPlaybackActivity, 8)
            })
            addView(goLive, -2, -2)
            isVisible = false
        }
    }

    private fun liveDelay(current: Player?): Long? {
        if (current == null || failed || isInPictureInPictureMode || !current.isCurrentMediaItemLive ||
            !current.isCurrentMediaItemDynamic || !current.isCurrentMediaItemSeekable ||
            !current.isCommandAvailable(Player.COMMAND_GET_TIMELINE) ||
            !current.isCommandAvailable(Player.COMMAND_SEEK_TO_DEFAULT_POSITION)
        ) return null
        val sourceTimeline = current.currentTimeline
        val index = current.currentMediaItemIndex
        if (index !in 0 until sourceTimeline.windowCount) return null
        val target = sourceTimeline.getWindow(index, liveWindow).defaultPositionMs
        val position = current.currentPosition
        if (target < 0L || position < 0L) return null
        return (target - position).coerceAtLeast(0L)
    }

    private fun renderTimeline() {
        timeline.removeCallbacks(timelineTick)
        val current = player
        val received = preview.bytes.get()
        cacheStatus.isVisible = !isInPictureInPictureMode && !failed && (local || received > 0L)
        if (cacheStatus.isVisible) {
            val label = if (local) getString(R.string.jian_media_local) else getString(R.string.jian_media_preview_status,
                android.text.format.Formatter.formatShortFileSize(this, received))
            val resolution = player?.videoFormat?.height?.takeIf { it > 0 }
            val info = if (resolution != null) "${resolution}p  ·  $label" else label
            if (info != cacheStatus.text) cacheStatus.text = info
        }
        val delay = liveDelay(current)
        liveRow.isVisible = delay != null
        if (delay != null) {
            val behind = delay >= LIVE_POSITION_TOLERANCE_MS
            goLive.isVisible = behind
            val label = if (behind) getString(R.string.jian_hls_live_behind, DateUtils.formatElapsedTime(delay / 1_000))
                else getString(R.string.jian_playback_live_at_edge)
            if (liveStatus.text != label) liveStatus.text = label
        }
        val duration = seekableDuration(current)
        timelineRow.isVisible = duration != null
        if (duration == null) elapsed.text = ""
        val canSkip = duration != null && current != null && canSkipOnDemand(current)
        seekBack.isVisible = canSkip
        seekForward.isVisible = canSkip
        if (duration == null) {
            cancelledDrag = true
        } else if (current != null && !dragging) {
            val at = current.currentPosition.coerceIn(0L, duration)
            timeline.progress = (at.toDouble() / duration * TIMELINE_STEPS).roundToInt()
            timeline.secondaryProgress = (current.bufferedPosition.coerceIn(at, duration).toDouble() / duration * TIMELINE_STEPS).roundToInt()
            showTime(at, duration)
        }
        if ((duration != null || delay != null) && current?.isPlaying == true) timeline.postDelayed(timelineTick, 500)
    }

    private fun videoQualities(current: Player): List<VideoQuality> {
        if (!current.isCommandAvailable(Player.COMMAND_SET_TRACK_SELECTION_PARAMETERS)) return emptyList()
        val choices = mutableMapOf<Int, VideoQuality>()
        for (group in current.currentTracks.groups) {
            if (group.type != C.TRACK_TYPE_VIDEO) continue
            for (index in 0 until group.length) {
                val format = group.getTrackFormat(index)
                if (!group.isTrackSupported(index) || format.height <= 0 ||
                    format.roleFlags and C.ROLE_FLAG_TRICK_PLAY != 0
                ) continue
                val existing = choices[format.height]
                if (existing == null || existing.bitrate < format.bitrate) {
                    choices[format.height] = VideoQuality(format.height, format.bitrate,
                        TrackSelectionOverride(group.mediaTrackGroup, index))
                }
            }
        }
        return choices.values.sortedByDescending { it.height }
    }

    private fun qualityLabel(choice: VideoQuality?) = if (choice == null) getString(R.string.jian_hls_quality_auto)
        else getString(R.string.jian_playback_resolution, choice.height)

    private fun trackName(format: Format, fallback: Int): String {
        val label = format.label?.take(160)?.filterNot {
            it.isISOControl() || Character.getType(it) == Character.FORMAT.toInt()
        }?.trim()?.take(60)?.takeIf { it.isNotBlank() }
        val language = format.language?.let(Locale::forLanguageTag)?.takeIf { it.language.isNotEmpty() }
            ?.getDisplayName(resources.configuration.locales[0])
        return label ?: language ?: getString(fallback)
    }

    private fun audioChoices(current: Player): List<TrackChoice> {
        if (!current.isCommandAvailable(Player.COMMAND_SET_TRACK_SELECTION_PARAMETERS)) return emptyList()
        return current.currentTracks.groups.mapNotNull { group ->
            if (group.type != C.TRACK_TYPE_AUDIO) return@mapNotNull null
            val supported = (0 until group.length).filter { group.isTrackSupported(it) }
            val first = supported.firstOrNull() ?: return@mapNotNull null
            val selectedTracks = if (group.isAdaptiveSupported) supported else listOf(first)
            TrackChoice(trackName(group.getTrackFormat(first), R.string.jian_hls_audio_track),
                TrackSelectionOverride(group.mediaTrackGroup, selectedTracks))
        }
    }

    private fun subtitleChoices(current: Player): List<TrackChoice> {
        if (!current.isCommandAvailable(Player.COMMAND_SET_TRACK_SELECTION_PARAMETERS)) return emptyList()
        return current.currentTracks.groups.filter { it.type == C.TRACK_TYPE_TEXT }.flatMap { group ->
            (0 until group.length).filter { group.isTrackSupported(it) }.map { index ->
                TrackChoice(trackName(group.getTrackFormat(index), R.string.jian_hls_subtitles),
                    TrackSelectionOverride(group.mediaTrackGroup, index))
            }
        }
    }

    // Rebuild overrides from the new player's supported tracks. Keep media data out of the Bundle.
    private fun TrackSelectionOverride.choiceKey(): String {
        val format = mediaTrackGroup.getFormat(trackIndices.first())
        return org.json.JSONArray(listOf(mediaTrackGroup.id.take(256), format.id?.take(256),
            format.language?.take(64), format.label?.take(256), format.roleFlags, format.channelCount)).toString()
    }

    private fun restoreTrackChoices(current: Player) {
        val ready = current.playbackState == Player.STATE_READY
        val parameters = current.trackSelectionParameters.buildUpon()
        var changed = false
        var unavailable = false
        pendingAudio?.let { key ->
            val match = audioChoices(current).singleOrNull { it.override.choiceKey() == key }
            if (match != null) {
                pendingAudio = null
                audioOverride = match.override
                parameters.setOverrideForType(match.override)
                changed = true
            } else if (ready) {
                pendingAudio = null
                unavailable = true
            }
        }
        pendingSubtitle?.let { key ->
            val match = subtitleChoices(current).singleOrNull { it.override.choiceKey() == key }
            if (match != null) {
                pendingSubtitle = null
                subtitleOverride = match.override
                parameters.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false).setOverrideForType(match.override)
                changed = true
            } else if (ready) {
                pendingSubtitle = null
                unavailable = true
            }
        }
        if (changed) current.trackSelectionParameters = parameters.build()
        if (unavailable) Toast.makeText(this, R.string.jian_track_restore_failed, Toast.LENGTH_LONG).show()
    }

    private fun trackLabels(choices: List<TrackChoice>): List<String> {
        val totals = choices.groupingBy { it.name }.eachCount()
        val used = mutableMapOf<String, Int>()
        return choices.map { choice ->
            if (totals[choice.name] == 1) choice.name else {
                val number = (used[choice.name] ?: 0) + 1
                used[choice.name] = number
                getString(R.string.jian_hls_track_numbered, choice.name, number)
            }
        }
    }

    private fun chooseAudio() {
        val current = player ?: return
        if (failed || isInPictureInPictureMode || audioDialog?.isShowing == true) return
        val choices = audioChoices(current)
        if (choices.size < 2) return
        val labels = listOf(getString(R.string.jian_hls_quality_auto)) + trackLabels(choices)
        val selected = choices.indexOfFirst { it.override == audioOverride } + 1
        audioDialog = MaterialAlertDialogBuilder(overlayContext).setTitle(R.string.jian_hls_audio_track)
            .setSingleChoiceItems(labels.toTypedArray(), selected) { dialog, index ->
                dialog.dismiss()
                if (player !== current || failed || isInPictureInPictureMode) return@setSingleChoiceItems
                val choice = choices.getOrNull(index - 1)
                val available = audioChoices(current)
                if (available.size < 2 || (choice != null && choice !in available)) {
                    Toast.makeText(this, R.string.jian_hls_audio_changed, Toast.LENGTH_SHORT).show()
                    return@setSingleChoiceItems
                }
                pendingAudio = null
                audioOverride = choice?.override
                val parameters = current.trackSelectionParameters.buildUpon().clearOverridesOfType(C.TRACK_TYPE_AUDIO)
                choice?.let { parameters.setOverrideForType(it.override) }
                current.trackSelectionParameters = parameters.build()
            }.setNegativeButton(android.R.string.cancel, null).show()
    }

    private fun chooseSubtitles() {
        val current = player ?: return
        if (failed || isInPictureInPictureMode || subtitleDialog?.isShowing == true) return
        val choices = subtitleChoices(current)
        if (choices.isEmpty()) return
        val labels = listOf(getString(R.string.jian_hls_quality_auto), getString(R.string.jian_hls_subtitles_off)) +
            trackLabels(choices)
        val selected = if (subtitlesOff) 1 else choices.indexOfFirst { it.override == subtitleOverride }
            .takeIf { it >= 0 }?.plus(2) ?: 0
        subtitleDialog = MaterialAlertDialogBuilder(overlayContext).setTitle(R.string.jian_hls_subtitles)
            .setSingleChoiceItems(labels.toTypedArray(), selected) { dialog, index ->
                dialog.dismiss()
                if (player !== current || failed || isInPictureInPictureMode || index !in labels.indices) return@setSingleChoiceItems
                val choice = choices.getOrNull(index - 2)
                val available = subtitleChoices(current)
                if (available.isEmpty() || (choice != null && choice !in available)) {
                    Toast.makeText(this, R.string.jian_hls_subtitles_changed, Toast.LENGTH_SHORT).show()
                    return@setSingleChoiceItems
                }
                pendingSubtitle = null
                val turnOff = index == 1
                if (subtitlesOff == turnOff && subtitleOverride == choice?.override) return@setSingleChoiceItems
                subtitlesOff = turnOff
                subtitleOverride = choice?.override
                if (turnOff) subtitles.setCues(emptyList())
                val parameters = current.trackSelectionParameters.buildUpon()
                    .clearOverridesOfType(C.TRACK_TYPE_TEXT).setTrackTypeDisabled(C.TRACK_TYPE_TEXT, turnOff)
                choice?.let { parameters.setOverrideForType(it.override) }
                current.trackSelectionParameters = parameters.build()
            }.setNegativeButton(android.R.string.cancel, null).show()
    }

    private fun speedLabel(speed: Float) = getString(R.string.jian_playback_rate_value, speedFormatter.format(speed.toDouble()))

    private fun isOnDemand(current: Player): Boolean {
        if (!hls) return current.duration > 0 && !current.isCurrentMediaItemDynamic && !current.isCurrentMediaItemLive
        val manifest = current.currentManifest as? HlsManifest ?: return false
        return !current.isCurrentMediaItemLive && !current.isCurrentMediaItemDynamic && manifest.mediaPlaylist.hasEndTag
    }

    private fun canSetOnDemandSpeed(current: Player): Boolean =
        !failed && isOnDemand(current) && current.isCommandAvailable(Player.COMMAND_SET_SPEED_AND_PITCH)

    private fun renderSpeed(current: Player?, inPip: Boolean) {
        val onDemand = current != null && canSetOnDemandSpeed(current)
        if (current != null) {
            if (onDemand && restoreSpeed) {
                restoreSpeed = false
                current.setPlaybackSpeed(preferredSpeed)
            } else if (preferredSpeed != 1f && current.isCurrentMediaItemLive) {
                val wasApplied = !restoreSpeed
                preferredSpeed = 1f
                restoreSpeed = false
                if (wasApplied && current.isCommandAvailable(Player.COMMAND_SET_SPEED_AND_PITCH)) current.setPlaybackSpeed(1f)
            }
        }
        val visible = onDemand && !inPip
        if (visible && current != null) speedButton.text = speedLabel(current.playbackParameters.speed)
        if (speedAvailable != visible) {
            speedAvailable = visible
            moreMenu?.dismiss()
            controls.requestLayout()
            bottomBar.requestLayout()
        }
        if (inPip || failed) choicePopup?.dismiss()
    }

    private fun showChoices(anchor: View, labels: List<String>, active: Int, widthDp: Int, select: (Int) -> Unit) {
        if (isInPictureInPictureMode || isFinishing || !anchor.isShown) return
        choicePopup?.dismiss()
        fun dp(value: Int) = JianChromeStyle.dp(this, value)
        val point = IntArray(2)
        anchor.getLocationInWindow(point)
        val windowView = window.decorView
        val safe = ViewCompat.getRootWindowInsets(windowView)?.getInsets(
            WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
        ) ?: androidx.core.graphics.Insets.NONE
        val leftEdge = safe.left + dp(8)
        val rightEdge = windowView.width - safe.right - dp(8)
        val topEdge = safe.top + dp(8)
        val bottomEdge = windowView.height - safe.bottom - dp(8)
        if (rightEdge <= leftEdge || bottomEdge <= topEdge) return
        val rowHeight = maxOf(dp(44), (resources.displayMetrics.scaledDensity * 24).roundToInt())
        val spaceAbove = point[1] - dp(4) - topEdge
        val spaceBelow = bottomEdge - point[1] - anchor.height - dp(4)
        val above = spaceAbove >= spaceBelow
        val padding = 2 * dp(4)
        val rowCapacity = ((maxOf(spaceAbove, spaceBelow) - padding) / rowHeight).coerceAtLeast(1)
        val columnWidth = dp(widthDp)
        val maxColumns = ((rightEdge - leftEdge) / columnWidth).coerceAtLeast(1)
        val columns = ((labels.size + rowCapacity - 1) / rowCapacity).coerceIn(1, maxColumns)
        val rows = (labels.size + columns - 1) / columns
        val visibleRows = minOf(rows, rowCapacity)
        val width = minOf(columnWidth * columns, rightEdge - leftEdge)
        val height = minOf(visibleRows * rowHeight + padding, bottomEdge - topEdge)
        val left = (point[0] + (anchor.width - width) / 2).coerceIn(leftEdge, rightEdge - width)
        val top = (if (above) point[1] - height - dp(4) else point[1] + anchor.height + dp(4))
            .coerceIn(topEdge, bottomEdge - height)
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }
        val scroll = android.widget.ScrollView(this).apply {
            tile(0xf21d2025.toInt(), 10)
            addView(column)
            isVerticalScrollBarEnabled = true
            isScrollbarFadingEnabled = false
            scrollBarStyle = View.SCROLLBARS_INSIDE_OVERLAY
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        val popup = android.widget.PopupWindow(scroll, width, height, true).apply {
            setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
            isOutsideTouchable = true
            inputMethodMode = android.widget.PopupWindow.INPUT_METHOD_NOT_NEEDED
            animationStyle = 0
            setOnDismissListener {
                choicePopup = null
                if (!isFinishing && !isInPictureInPictureMode) reveal()
            }
        }
        val lines = List(rows) { LinearLayout(this).also { column.addView(it, -1, rowHeight) } }
        labels.forEachIndexed { index, value ->
            lines[index / columns].addView(TextView(this).apply {
                text = value
                textSize = 16f
                gravity = Gravity.CENTER
                setSingleLine()
                isSelected = index == active
                setTextColor(if (isSelected) 0xffc4dfff.toInt() else Color.WHITE)
                if (isSelected) {
                    tile(0x596483a5, 7)
                    typeface = android.graphics.Typeface.DEFAULT_BOLD
                }
                setOnClickListener { popup.dismiss(); select(index) }
            }, LinearLayout.LayoutParams(0, rowHeight, 1f))
        }
        stage.removeCallbacks(hideControls)
        choicePopup = popup
        scroll.pivotY = if (above) height.toFloat() else 0f
        scroll.scaleY = 0.7f
        scroll.alpha = 0f
        popup.showAtLocation(windowView, Gravity.TOP or Gravity.LEFT, left, top)
        scroll.post {
            val first = (active / columns - visibleRows / 2).coerceIn(0, rows - visibleRows)
            scroll.scrollTo(0, first * rowHeight)
            scroll.animate().scaleY(1f).alpha(1f).setDuration(130).start()
        }
    }

    private fun chooseSpeed() {
        val current = player ?: return
        if (!canSetOnDemandSpeed(current)) return
        val anchor = if (speedButton.isShown) speedButton else more
        showChoices(anchor, SPEEDS.map(::speedLabel), SPEEDS.indexOf(current.playbackParameters.speed), 92) { index ->
            if (player === current && canSetOnDemandSpeed(current)) {
                preferredSpeed = SPEEDS[index]
                preferences.edit().putFloat("speed", preferredSpeed).apply()
                restoreSpeed = false
                current.setPlaybackSpeed(preferredSpeed)
            }
        }
    }

    private fun chooseHold(anchor: View) {
        showChoices(anchor, HOLD_SPEEDS.map(::speedLabel), HOLD_SPEEDS.indexOf(holdSpeed), 92) {
            holdSpeed = HOLD_SPEEDS[it]
            preferences.edit().putFloat("hold", holdSpeed).apply()
            hint("长按 " + speedLabel(holdSpeed))
        }
    }

    private fun chooseJump() {
        val values = listOf(10, 20, 30, 60)
        showChoices(more, values.map { "$it 秒" }, values.indexOf(jumpSeconds), 96) {
            jumpSeconds = values[it]
            preferences.edit().putInt("jump", jumpSeconds).apply()
            updateJumpLabels()
            hint("双击跳转 $jumpSeconds 秒")
        }
    }

    private fun updateJumpLabels() {
        seekBack.contentDescription = "快退 $jumpSeconds 秒"
        seekForward.contentDescription = "快进 $jumpSeconds 秒"
        seekBack.tooltipText = seekBack.contentDescription
        seekForward.tooltipText = seekForward.contentDescription
    }

    private fun canToggleMute(current: Player): Boolean =
        !failed && !isInPictureInPictureMode && current.isCommandAvailable(Player.COMMAND_GET_TRACKS) &&
            current.currentTracks.isTypeSelected(C.TRACK_TYPE_AUDIO) &&
            current.isCommandAvailable(Player.COMMAND_GET_VOLUME) && current.isCommandAvailable(Player.COMMAND_SET_VOLUME)

    private fun toggleMute() {
        val current = player?.takeIf(::canToggleMute) ?: return
        muted = current.volume > 0f
        if (muted) current.mute() else current.unmute()
        renderMute(current)
    }

    private fun muteLabel(current: Player) =
        if (current.volume == 0f) R.string.jian_playback_unmute else R.string.jian_playback_mute

    private fun renderMute(current: Player?) {
        val available = current != null && canToggleMute(current)
        if (muteAvailable != available) {
            muteAvailable = available
            moreMenu?.dismiss()
            controls.requestLayout()
            bottomBar.requestLayout()
        }
        if (available && current != null) {
            val silent = current.volume == 0f
            val label = getString(muteLabel(current))
            if (mute.contentDescription != label || ViewCompat.getStateDescription(mute) == null) {
                mute.setImageResource(if (silent) Icons.drawable.mozac_ic_audio_muted_24 else Icons.drawable.mozac_ic_audio_24)
                mute.contentDescription = label
                mute.tooltipText = label
                ViewCompat.setStateDescription(mute, getString(
                    if (silent) R.string.jian_playback_muted else R.string.jian_playback_not_muted,
                ))
            }
        }
    }

    private fun showMoreControls() {
        if (!more.isVisible || isInPictureInPictureMode) return
        moreMenu?.dismiss()
        moreMenu = PopupMenu(overlayContext, more, Gravity.END).apply {
            menu.add("画面比例   " + ASPECTS[aspectMode]).setOnMenuItemClickListener {
                showChoices(more, ASPECTS, aspectMode, 156) { index ->
                    aspectMode = index
                    zoom.reset()
                    fitVideo()
                    applyZoom()
                }
                true
            }
            if (speedAvailable) {
                menu.add("长按倍速   " + speedLabel(holdSpeed)).setOnMenuItemClickListener { chooseHold(more); true }
            }
            if (seekableDuration(player) != null) {
                menu.add("双击跳转   $jumpSeconds 秒").setOnMenuItemClickListener { chooseJump(); true }
            }
            menu.add("手势说明").setOnMenuItemClickListener {
                MaterialAlertDialogBuilder(overlayContext).setTitle("播放手势")
                    .setMessage("左侧上下滑动调亮度，右侧调音量。\n横滑预览进度，松手跳转。\n双击中间播放或暂停，双击左右跳转。\n长按左侧快退，右侧加速，松手恢复。\n双指缩放或移动画面，点还原缩放复位。")
                    .setPositiveButton("知道了", null).show()
                true
            }
            player?.takeIf { isOnDemand(it) && it.isCommandAvailable(Player.COMMAND_SET_REPEAT_MODE) }?.let { current ->
                menu.add("单集循环").apply {
                    isCheckable = true
                    isChecked = loop
                    setOnMenuItemClickListener {
                        loop = !loop
                        current.repeatMode = if (loop) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
                        true
                    }
                }
            }
            player?.takeIf { speedAvailable && !speedButton.isVisible && canSetOnDemandSpeed(it) }?.let {
                menu.add(0, R.string.jian_playback_choose_rate, 0,
                    getString(R.string.jian_playback_rate, speedLabel(it.playbackParameters.speed)))
            }
            if (audioAvailable) menu.add(0, R.string.jian_hls_audio_track, 1, R.string.jian_hls_audio_track)
            if (subtitleAvailable) menu.add(0, R.string.jian_hls_subtitles, 2, R.string.jian_hls_subtitles)
            if (qualityAvailable && !quality.isVisible) menu.add(0, R.string.jian_playback_quality, 3, quality.contentDescription)
            if (downloadAvailable && !download.isVisible) menu.add(0, R.string.jian_playback_download, 4, R.string.jian_playback_download)
            player?.takeIf { !mute.isVisible && canToggleMute(it) }?.let {
                menu.add(0, R.string.jian_playback_mute, 5, muteLabel(it))
            }
            setOnMenuItemClickListener { item ->
                when (item.itemId) {
                    R.string.jian_playback_choose_rate -> chooseSpeed()
                    R.string.jian_hls_audio_track -> chooseAudio()
                    R.string.jian_hls_subtitles -> chooseSubtitles()
                    R.string.jian_playback_quality -> chooseQuality()
                    R.string.jian_playback_download -> offerDownload()
                    R.string.jian_playback_mute -> toggleMute()
                }
                true
            }
            setOnDismissListener { moreMenu = null; if (!isFinishing && !isInPictureInPictureMode) reveal() }
        }.also { it.show() }
    }

    private fun chooseQuality() {
        val current = player ?: return
        val choices = videoQualities(current)
        if (failed || isInPictureInPictureMode || choices.size < 2 || qualityDialog?.isShowing == true) return
        val selected = qualitySelectionIndex(
            choices.firstOrNull { it.override == videoOverride }?.height,
            choices.map(VideoQuality::height),
        )
        val labels = listOf(qualityLabel(null)) + choices.map(::qualityLabel)
        qualityDialog = MaterialAlertDialogBuilder(overlayContext).setTitle(R.string.jian_playback_quality)
            .setSingleChoiceItems(labels.toTypedArray(), selected) { dialog, index ->
                dialog.dismiss()
                if (player !== current || failed || isInPictureInPictureMode) return@setSingleChoiceItems
                val choice = choices.getOrNull(index - 1)
                val available = videoQualities(current)
                if (available.size < 2 || (choice != null && choice !in available)) {
                    Toast.makeText(this, R.string.jian_hls_quality_changed, Toast.LENGTH_SHORT).show()
                    return@setSingleChoiceItems
                }
                requestedHeight = choice?.height ?: 0
                videoOverride = choice?.override
                qualitySwitchPositionMs = current.currentPosition.takeIf { !current.isCurrentMediaItemLive } ?: C.TIME_UNSET
                qualitySwitchPlayWhenReady = current.playWhenReady
                val parameters = current.trackSelectionParameters.buildUpon().clearOverridesOfType(C.TRACK_TYPE_VIDEO)
                choice?.let { parameters.setOverrideForType(it.override) }
                current.trackSelectionParameters = parameters.build()
                if (qualitySwitchPositionMs != C.TIME_UNSET && choice == null) {
                    current.seekTo(qualitySwitchPositionMs)
                    current.playWhenReady = qualitySwitchPlayWhenReady
                    qualitySwitchPositionMs = C.TIME_UNSET
                } else if (qualitySwitchPositionMs != C.TIME_UNSET) {
                    stage.removeCallbacks(qualitySwitchFallback)
                    stage.postDelayed(qualitySwitchFallback, 5_000L)
                }
                render()
            }.setNegativeButton(android.R.string.cancel, null).show()
    }

    private fun fitVideo() {
        if (stage.width <= 0 || stage.height <= 0) return
        val mode = if (isInPictureInPictureMode) 0 else aspectMode
        val aspect = when (mode) {
            2 -> 16.0 / 9
            3 -> 4.0 / 3
            4 -> stage.width.toDouble() / stage.height
            else -> videoAspect() ?: return
        }
        val fill = mode == 1
        val fitted = (stage.height * aspect).toInt().coerceAtLeast(1)
        val w = if (mode == 4) stage.width else if (fill) maxOf(stage.width, fitted) else minOf(stage.width, fitted)
        val h = (w / aspect).toInt().coerceAtLeast(1)
        for (view in listOf(surface, subtitles)) {
            val width = if (view === surface) w else minOf(w, stage.width)
            val height = if (view === surface) h else minOf(h, stage.height)
            val params = view.layoutParams
            if (params.width != width || params.height != height) {
                params.width = width
                params.height = height
                view.layoutParams = params
            }
        }
    }

    private fun render() {
        if (!::controls.isInitialized) return
        val current = player
        val inPip = isInPictureInPictureMode
        if (inPip || failed) {
            locked = false
            scrubLabel.isVisible = false
        }
        if (current?.isPlaying != true) showingControls = true
        if (current?.playbackState == Player.STATE_ENDED) locked = false
        syncChrome()
        renderTimeline()
        renderSpeed(current, inPip)
        renderMute(current)
        val hasAudioChoices = !inPip && !failed && current != null && audioChoices(current).size > 1
        if (audioAvailable != hasAudioChoices) {
            audioAvailable = hasAudioChoices
            moreMenu?.dismiss()
            controls.requestLayout()
            bottomBar.requestLayout()
        }
        if (!audioAvailable) audioDialog?.dismiss()
        val hasSubtitles = !inPip && !failed && current != null && subtitleChoices(current).isNotEmpty()
        if (subtitleAvailable != hasSubtitles) {
            subtitleAvailable = hasSubtitles
            moreMenu?.dismiss()
            controls.requestLayout()
            bottomBar.requestLayout()
        }
        if (!subtitleAvailable) subtitleDialog?.dismiss()
        val choices = if (!inPip && !failed && current != null) videoQualities(current) else emptyList()
        val hasQualityChoices = choices.size > 1
        if (qualityAvailable != hasQualityChoices) {
            qualityAvailable = hasQualityChoices
            controls.requestLayout()
            bottomBar.requestLayout()
        }
        if (qualityAvailable) {
            val choice = choices.firstOrNull { it.override == videoOverride }
            val mode = qualityLabel(choice)
            val defaultTitle = getString(R.string.jian_playback_quality)
            val title = if (choice == null) defaultTitle else mode
            val widestTitle = choices.fold(Layout.getDesiredWidth(defaultTitle, quality.paint)) { width, option ->
                maxOf(width, Layout.getDesiredWidth(qualityLabel(option), quality.paint))
            }
            val buttonWidth = (ceil(widestTitle).toInt() + quality.compoundPaddingLeft + quality.compoundPaddingRight)
                .coerceAtLeast(JianChromeStyle.dp(this, 48))
            if (quality.minWidth != buttonWidth) {
                quality.minWidth = buttonWidth
                controls.requestLayout()
                bottomBar.requestLayout()
            }
            if (quality.text != title) {
                quality.text = title
                controls.requestLayout()
                bottomBar.requestLayout()
            }
            quality.contentDescription = getString(R.string.jian_hls_quality_mode, mode)
        } else qualityDialog?.dismiss()
        status.isVisible = !inPip && (failed || current == null || current.playbackState == Player.STATE_BUFFERING)
        if (status.isVisible) {
            val message = getString(failure?.message ?: R.string.jian_hls_loading)
            if (status.text != message) status.text = message
        }
        updatePipButton()
        toggle.isEnabled = current != null
        val control = playbackControl(current)
        val replay = current?.playbackState == Player.STATE_ENDED && control == PlaybackControl.Play
        val label = if (replay) "重新播放" else getString(control.label)
        toggle.setImageResource(if (replay) R.drawable.jian_chrome_reload else control.icon)
        toggle.contentDescription = label
        toggle.tooltipText = label
        if (inPip && current != null) pipActions?.update(current)
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        cancelGestures()
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        applyZoom()
        if (isInPictureInPictureMode) {
            moreMenu?.dismiss()
            downloadDialog?.dismiss()
        }
        render()
        fitVideo()
        if (!isInPictureInPictureMode) updateLocalVideoOrientation()
        ViewCompat.requestApplyInsets(window.decorView)
    }

    override fun onPause() {
        cancelGestures()
        super.onPause()
    }

    override fun onStop() {
        cancelGestures()
        pipActions?.release()
        pipActions = null
        moreMenu?.dismiss()
        moreMenu = null
        qualityDialog?.dismiss()
        qualityDialog = null
        choicePopup?.dismiss()
        choicePopup = null
        audioDialog?.dismiss()
        audioDialog = null
        subtitleDialog?.dismiss()
        subtitleDialog = null
        if (::subtitles.isInitialized) subtitles.setCues(emptyList())
        downloadDialog?.dismiss()
        downloadDialog = null
        if (::timeline.isInitialized) timeline.removeCallbacks(timelineTick)
        resumeDialog?.dismiss()
        resumeDialog = null
        if (::stage.isInitialized) stage.removeCallbacks(qualitySwitchFallback)
        dragging = false
        cancelledDrag = true
        player?.let { current ->
            val waiting = resumePoint != null
            val snapshot = hlsPlaybackSnapshot(waiting, position, playOnStart,
                current.currentPosition, current.playWhenReady && !failed, current.isCurrentMediaItemLive)
            position = snapshot.position
            playOnStart = snapshot.playOnStart
            if (hlsShouldSaveProgress(local, waiting, failed, current.isCurrentMediaItemLive, !current.currentTimeline.isEmpty)) {
                PlaybackResumeStore.save(this, source, position, current.duration.takeIf { it > 0 } ?: C.TIME_UNSET)
            }
            player = null
            current.release()
        }
        if (::stage.isInitialized) stage.removeCallbacks(hideControls)
        super.onStop()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        val current = player
        val snapshot = hlsPlaybackSnapshot(resumePoint != null, position, playOnStart,
            current?.currentPosition ?: position, current?.let { it.playWhenReady && !failed } ?: playOnStart, current?.isCurrentMediaItemLive == true)
        outState.putInt("aspectMode", aspectMode)
        outState.putBoolean("loop", loop)
        outState.putLong(POSITION, snapshot.position)
        outState.putBoolean(PLAY, snapshot.playOnStart)
        resumePoint?.let { outState.putLong(PENDING_RESUME_POSITION, it.positionMs) }
        if (local) outState.putString(LOCAL_ORIENTATION, localOrientation.choice?.name)
        outState.putFloat(SPEED, preferredSpeed)
        outState.putInt("qualityHeight", requestedHeight)
        outState.putBoolean(MUTED, muted)
        outState.putBoolean(SUBTITLES_OFF, subtitlesOff)
        outState.putString(AUDIO_CHOICE, pendingAudio ?: audioOverride?.choiceKey())
        if (!subtitlesOff) outState.putString(SUBTITLE_CHOICE, pendingSubtitle ?: subtitleOverride?.choiceKey())
        super.onSaveInstanceState(outState)
    }

    companion object {
        private const val POSITION = "hls_position"
        private const val PENDING_RESUME_POSITION = "hls_pending_resume_position"
        private const val LOCAL_ORIENTATION = "hls_local_orientation"
        private const val SOURCE_REFERRER = "hls_source_referrer"
        private const val IS_HLS = "preview_hls"
        private const val FILE_NAME = "preview_file"
        private const val MEDIA_TYPE = "preview_mime"
        private const val PAGE_TITLE = "preview_title"
        private const val PLAY = "hls_play"
        private const val SPEED = "hls_speed"
        private const val MUTED = "hls_muted"
        private const val AUDIO_CHOICE = "hls_audio_choice"
        private const val SUBTITLE_CHOICE = "hls_subtitle_choice"
        private const val SUBTITLES_OFF = "hls_subtitles_off"
        private const val PIP_CONTROL = "hls_pip_control"
        private const val SEEK_INTERVAL_MS = 10_000L
        private const val TIMELINE_STEPS = 10_000
        private const val LIVE_POSITION_TOLERANCE_MS = 3_000L
        private val SPEEDS = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f, 3f)
        private val HOLD_SPEEDS = listOf(1.5f, 2f, 3f, 4f, 5f)
        private val ASPECTS = listOf("原始比例", "裁切铺满", "拉伸至 16:9", "拉伸至 4:3", "拉伸铺满")

        fun open(context: Context, item: MediaSniffer.Candidate, title: String?, positionMs: Long = 0, related: List<MediaSniffer.Candidate> = emptyList(), height: Int = defaultQuality(context)): Boolean {
            val url = JianDownloadHandoff.publicUrl(item.url, false) ?: return false
            return try {
                context.startActivity(Intent(context, HlsPlaybackActivity::class.java).setData(Uri.parse(url)).apply {
                    putParcelableArrayListExtra("related", ArrayList(related.filter {
                        it.url.length + it.referrerUrl.orEmpty().length < 8192
                    }.take(12).map {
                        Bundle().apply {
                            putString("url", it.url)
                            putBoolean("hls", it.kind == MediaSniffer.Kind.HLS)
                            putString("file", it.fileName?.take(256))
                            putString("title", it.title)
                            putString("mime", it.contentType?.take(128))
                            putString("ref", it.referrerUrl)
                        }
                    }))
                    putExtra(IS_HLS, item.kind == MediaSniffer.Kind.HLS)
                    putExtra(MEDIA_TYPE, item.contentType)
                    putExtra(FILE_NAME, item.fileName)
                    putExtra("mediaTitle", item.title)
                    putExtra(PAGE_TITLE, title)
                    putExtra(POSITION, positionMs)
                    putExtra("qualityHeight", height)
                    hlsRequestHeaders(item.referrerUrl)["Referer"]?.let { putExtra(SOURCE_REFERRER, it) }
                })
                true
            } catch (_: ActivityNotFoundException) { false }
        }

        fun localIntent(context: Context, uri: Uri, name: String?): Intent =
            Intent(context, HlsPlaybackActivity::class.java).setData(uri).putExtra(FILE_NAME, name).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
}

internal enum class LocalVideoOrientation { Portrait, Landscape }

/** First valid display aspect wins, unless the viewer already chose an orientation. */
internal class LocalVideoOrientationPolicy(initial: LocalVideoOrientation? = null) {
    var choice: LocalVideoOrientation? = initial
        private set

    fun resolve(displayAspect: Double?): LocalVideoOrientation? {
        if (choice != null) return choice
        if (displayAspect == null || !displayAspect.isFinite() || displayAspect <= 0.0) return null
        choice = if (displayAspect > 1.0) LocalVideoOrientation.Landscape else LocalVideoOrientation.Portrait
        return choice
    }

    fun manual(orientation: LocalVideoOrientation) {
        choice = orientation
    }
}

/** Recalculate the local portrait player stage but leave at least a third for controls and information. */
internal fun localPortraitStageHeight(width: Int, height: Int, displayAspect: Double?): Int {
    if (width <= 0 || height <= 0) return 0
    if (displayAspect == null || !displayAspect.isFinite() || displayAspect <= 0.0) {
        return minOf((width * 9.0 / 16.0).toInt(), height / 2)
    }
    return minOf(width / displayAspect, height * 2.0 / 3.0).toInt().coerceAtLeast(1)
}

internal data class HlsPlaybackSnapshot(val position: Long, val playOnStart: Boolean)

/** Waiting for the resume choice is not a user-enacted pause or seek to zero. */
internal fun hlsPlaybackSnapshot(waiting: Boolean, storedPosition: Long, storedPlayOnStart: Boolean,
    playerPosition: Long, playerPlayWhenReady: Boolean, live: Boolean): HlsPlaybackSnapshot =
    if (waiting) HlsPlaybackSnapshot(storedPosition, storedPlayOnStart)
    else HlsPlaybackSnapshot(if (live) 0L else playerPosition, playerPlayWhenReady)

internal fun hlsShouldSaveProgress(local: Boolean, waiting: Boolean, failed: Boolean, live: Boolean, timelineKnown: Boolean) =
    !local && !waiting && !failed && !live && timelineKnown

internal const val HLS_PIP_ASPECT_SCALE = 1_000
private const val HLS_PIP_MAX_ASPECT = 2.39

internal fun hlsDisplayAspect(width: Int, height: Int, pixelAspect: Float): Double? {
    if (width <= 0 || height <= 0 || !pixelAspect.isFinite() || pixelAspect <= 0f) return null
    return width.toDouble() * pixelAspect / height
}

internal fun hlsPipAspectNumerator(displayAspect: Double): Int =
    (displayAspect * HLS_PIP_ASPECT_SCALE).roundToInt().coerceIn(
        ceil(HLS_PIP_ASPECT_SCALE / HLS_PIP_MAX_ASPECT).toInt(),
        floor(HLS_PIP_ASPECT_SCALE * HLS_PIP_MAX_ASPECT).toInt(),
    )

internal enum class HlsPlaybackFailure(val message: Int) {
    LiveWindow(R.string.jian_hls_play_live_window),
    Network(R.string.jian_hls_play_network),
    Source(R.string.jian_hls_play_source),
    Format(R.string.jian_hls_play_format),
    Other(R.string.jian_hls_play_failed),
}

internal fun hlsPlaybackFailure(code: Int): HlsPlaybackFailure = when (code) {
    PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW -> HlsPlaybackFailure.LiveWindow
    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> HlsPlaybackFailure.Network
    PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
    PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND,
    PlaybackException.ERROR_CODE_IO_NO_PERMISSION,
    PlaybackException.ERROR_CODE_IO_CLEARTEXT_NOT_PERMITTED -> HlsPlaybackFailure.Source
    PlaybackException.ERROR_CODE_IO_INVALID_HTTP_CONTENT_TYPE,
    PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED,
    PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED,
    PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
    PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
    PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
    PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED -> HlsPlaybackFailure.Format
    else -> HlsPlaybackFailure.Other
}
