package com.streamplayer.ui

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.*
import android.provider.OpenableColumns
import android.view.*
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import com.streamplayer.R
import kotlin.math.roundToInt

/**
 * AudioFragment — binds to MediaPlaybackService for playback.
 * - gestures handled via PlayerGestureHelper (keeps previous behavior)
 * - HUD (volume/brightness) attached to root so it stays above artwork
 * - defensive view binding so MaterialButton/ImageButton/Button mismatches don't crash
 */
class AudioFragment : Fragment() {

    // UI
    private var rootView: View? = null
    private var topBar: View? = null
    private var gestureArea: FrameLayout? = null

    private var btnOpenAudio: Button? = null
    private var btnPlayPause: View? = null
    private var btnLoop: View? = null
    private var btnAudioSpeed: View? = null
    private var txtAudioName: TextView? = null
    private var audioArtwork: ImageView? = null
    private var audioTitle: TextView? = null
    private var audioArtist: TextView? = null
    private var audioSeekBar: SeekBar? = null
    private var audioCurrentTime: TextView? = null
    private var audioTotalTime: TextView? = null

    // HUD overlay (Volume/Brightness)
    private var feedbackText: TextView? = null

    // Playback service binding
    private var playbackService: MediaPlaybackService? = null
    private var serviceBound = false

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            val b = binder as? MediaPlaybackService.LocalBinder ?: return
            playbackService = b.getService()
            serviceBound = true
        }
        override fun onServiceDisconnected(name: ComponentName?) {
            playbackService = null
            serviceBound = false
        }
    }

    // Playback state / settings
    private var selectedUri: Uri? = null
    private var currentSpeed = 1.0f

    // Gesture helper
    private var gestureHelper: PlayerGestureHelper? = null

    // UI updater
    private val uiHandler = Handler(Looper.getMainLooper())
    private val progressUpdater = object : Runnable {
        override fun run() {
            try {
                val svc = playbackService
                if (svc != null && svc.duration() > 0) {
                    val dur = svc.duration()
                    val pos = svc.position()
                    audioSeekBar?.progress = ((pos.toDouble() / dur.toDouble()) * 100).toInt()
                    audioTotalTime?.text = formatMs(dur)
                    audioCurrentTime?.text = formatMs(pos)
                }
            } finally {
                uiHandler.postDelayed(this, 500)
            }
        }
    }

    // Content picker
    private val pickAudioLauncher =
        registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
            if (uri != null) {
                selectedUri = uri
                txtAudioName?.text = getDisplayName(uri) ?: (uri.lastPathSegment ?: "Selected audio")
                loadAlbumArt(uri)

                // Ensure service running & play
                bindAndStartService()
                playbackService?.playUri(uri.toString())
                setPlayUiPlaying(true)
            }
        }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val v = inflater.inflate(R.layout.fragment_audio, container, false)
        rootView = v

        topBar = v.findViewById(R.id.audioTopBar)
        gestureArea = v.findViewById(R.id.audioGestureArea)

        btnOpenAudio = v.findViewById(R.id.btnOpenAudio)
        btnPlayPause = v.findViewById(R.id.btnAudioPlayPause)
        btnLoop = v.findViewById(R.id.btnAudioLoop)
        btnAudioSpeed = v.findViewById(R.id.btnAudioSpeed)
        txtAudioName = v.findViewById(R.id.txtAudioName)
        audioArtwork = v.findViewById(R.id.audioArtwork)
        audioTitle = v.findViewById(R.id.audioTitle)
        audioArtist = v.findViewById(R.id.audioArtist)
        audioSeekBar = v.findViewById(R.id.audioSeekBar)
        audioCurrentTime = v.findViewById(R.id.audioCurrentTime)
        audioTotalTime = v.findViewById(R.id.audioTotalTime)

        gestureArea?.isClickable = true
        gestureArea?.isFocusable = true

        setupUi()
        setupFeedbackOverlay()
        setupGestures()
        applyIcons()
        updateSpeedButtonLabel()

        uiHandler.post(progressUpdater)
        return v
    }

    // ---------------- UI wiring ----------------

    private fun setupUi() {
        btnOpenAudio?.setOnClickListener { pickAudioLauncher.launch("audio/*") }

        btnPlayPause?.setOnClickListener {
            if (!serviceBound) bindAndStartService()
            val svc = playbackService
            if (svc == null) {
                Toast.makeText(requireContext(), "Service not ready", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            if (svc.isPlaying()) {
                svc.pause()
                setPlayUiPlaying(false)
            } else {
                if (svc.duration() <= 0 && selectedUri != null) {
                    svc.playUri(selectedUri.toString())
                } else {
                    svc.play()
                }
                setPlayUiPlaying(true)
            }
        }

        btnPlayPause?.setOnLongClickListener {
            showSpeedDialog(); true
        }

        btnAudioSpeed?.setOnClickListener { showSpeedDialog() }

        btnLoop?.setOnClickListener { v ->
            val isNow = !v.isSelected
            v.isSelected = isNow
            playbackService?.setRepeatOn(isNow)
            v.alpha = if (isNow) 1.0f else 0.7f
        }

        audioSeekBar?.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            var userSeeking = false
            override fun onStartTrackingTouch(sb: SeekBar?) { userSeeking = true }
            override fun onStopTrackingTouch(sb: SeekBar?) { userSeeking = false }
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser && userSeeking) {
                    val svc = playbackService ?: return
                    val dur = svc.duration()
                    if (dur > 0) svc.seekTo(dur * progress / 100)
                }
            }
        })
    }

    private fun setPlayUiPlaying(isPlaying: Boolean) {
        val playRes = if (isPlaying) R.drawable.ic_pause else R.drawable.ic_play
        btnPlayPause?.let { v ->
            when (v) {
                is ImageButton -> v.setImageResource(playRes)
                is Button -> v.setCompoundDrawablesWithIntrinsicBounds(ContextCompat.getDrawable(requireContext(), playRes), null, null, null)
                else -> v.setBackgroundResource(playRes)
            }
            v.contentDescription = if (isPlaying) "Pause" else "Play"
        }
    }

    private fun applyIcons() {
        btnAudioSpeed?.let { v ->
            val d = ContextCompat.getDrawable(requireContext(), R.drawable.ic_speed)
            when (v) {
                is ImageButton -> v.setImageDrawable(d)
                is Button -> v.setCompoundDrawablesWithIntrinsicBounds(d, null, null, null)
                else -> v.background = d
            }
        }
        btnLoop?.let { v ->
            val d = ContextCompat.getDrawable(requireContext(), R.drawable.ic_loop)
            when (v) {
                is ImageButton -> v.setImageDrawable(d)
                is Button -> v.setCompoundDrawablesWithIntrinsicBounds(d, null, null, null)
                else -> v.background = d
            }
            v.alpha = 0.7f
        }
    }

    // ---------------- metadata / artwork ----------------

    private fun loadAlbumArt(uri: Uri) {
        try {
            val retriever = MediaMetadataRetriever()
            retriever.setDataSource(requireContext(), uri)
            val art = retriever.embeddedPicture
            audioTitle?.text = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE) ?: "Unknown"
            audioArtist?.text = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST) ?: ""
            if (art != null) {
                val bmp = BitmapFactory.decodeByteArray(art, 0, art.size)
                audioArtwork?.setImageBitmap(bmp)
            } else {
                audioArtwork?.setImageResource(R.drawable.ic_music_placeholder)
            }
            retriever.release()
        } catch (_: Throwable) {
            audioArtwork?.setImageResource(R.drawable.ic_music_placeholder)
        }
    }

    private fun getDisplayName(uri: Uri): String? {
        return try {
            val cursor = requireContext().contentResolver.query(uri, null, null, null, null)
            cursor?.use {
                val idx = it.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0 && it.moveToFirst()) it.getString(idx) else null
            }
        } catch (_: Throwable) { null }
    }

    // ---------------- speed helpers ----------------

    private fun showSpeedDialog() {
        val labels = arrayOf("0.5x", "0.75x", "1.0x", "1.25x", "1.5x", "2.0x")
        val values = floatArrayOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f)
        val currentIndex = values.indexOfFirst { it == currentSpeed }.let { if (it >= 0) it else 2 }
        AlertDialog.Builder(requireContext())
            .setTitle("Playback speed")
            .setSingleChoiceItems(labels, currentIndex) { dialog, which ->
                setPlaybackSpeed(values[which]); dialog.dismiss()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun setPlaybackSpeed(speed: Float) {
        currentSpeed = speed
        try { playbackService?.setSpeed(speed) } catch (_: Throwable) { }
        showFeedback("Speed: ${currentSpeed}x")
        updateSpeedButtonLabel()
    }

    private fun updateSpeedButtonLabel() {
        val label = when (currentSpeed) {
            0.5f -> "0.5x"
            0.75f -> "0.75x"
            1.0f -> "1.0x"
            1.25f -> "1.25x"
            1.5f -> "1.5x"
            2.0f -> "2.0x"
            else -> String.format("%.2fx", currentSpeed)
        }
        btnAudioSpeed?.contentDescription = "Speed $label"
        btnAudioSpeed?.alpha = if (currentSpeed == 1.0f) 0.95f else 1.0f
    }

    // ---------------- feedback overlay ----------------

    private fun setupFeedbackOverlay() {
        // attach HUD to the root FrameLayout so it stays above artwork
        val parent = rootView?.findViewById<FrameLayout?>(R.id.audioRoot) ?: rootView as? FrameLayout ?: gestureArea ?: return
        feedbackText = TextView(requireContext()).apply {
            text = ""
            setTextColor(0xFFFFFFFF.toInt())
            textSize = 16f
            setPadding(24, 12, 24, 12)
            setBackgroundColor(0x66000000)
            visibility = View.GONE
            minWidth = 200
            gravity = Gravity.CENTER
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) elevation = 24f
            translationZ = 24f
        }
        val lp = FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER)
        parent.addView(feedbackText, lp)
        feedbackText?.bringToFront()
    }

    private fun showFeedback(message: String) {
        val tv = feedbackText ?: return
        tv.text = message
        tv.visibility = View.VISIBLE
        tv.alpha = 1f
        tv.bringToFront()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) tv.elevation = 24f
        tv.translationZ = 24f
        tv.animate().alpha(0f).setStartDelay(700).setDuration(300).withEndAction { tv.visibility = View.GONE }.start()
    }

    // ---------------- gestures ----------------

    private fun setupGestures() {
        val view = gestureArea ?: return

        gestureHelper = PlayerGestureHelper(
            context = requireContext(),
            targetView = view,
            callback = object : PlayerGestureHelper.Callback {
                override fun onTogglePlayPause() {
                    val svc = playbackService ?: return
                    if (svc.isPlaying()) svc.pause() else svc.play()
                    setPlayUiPlaying(svc.isPlaying())
                }
                override fun onSeek(deltaMs: Long) {
                    val svc = playbackService ?: return
                    val dur = svc.duration(); if (dur <= 0) return
                    svc.seekTo((svc.position() + deltaMs).coerceIn(0L, dur))
                }
                override fun onVolumeChange(delta: Float) {
                    try {
                        val am = requireContext().getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
                        val stream = android.media.AudioManager.STREAM_MUSIC
                        val max = am.getStreamMaxVolume(stream).coerceAtLeast(1)

                        // current volume percentage (0..100)
                        val cur = am.getStreamVolume(stream)
                        val curPct = (cur.toFloat() / max.toFloat()) * 100f

                        /* Sensitivity tuning:
                         * delta is gesture-provided (positive => increase, negative => decrease)
                         * Multiply by 35 means a full-swipe (delta ≈ 1) changes volume ~35%.
                         * This mimics brightness sensitivity; tweak 35f to taste.
                         */
                        val sensitivityPercentPerFullSwipe = 35f
                        val changePct = delta * sensitivityPercentPerFullSwipe

                        val newPct = (curPct + changePct).coerceIn(0f, 100f)
                        val newVol = ((newPct / 100f) * max).roundToInt().coerceIn(0, max)

                        // set system media volume (0..max)
                        am.setStreamVolume(stream, newVol, 0)

                        showFeedback("Volume: ${newPct.roundToInt()}%")
                    } catch (t: Throwable) {
                        // fallback: show a generic message if system volume update failed
                        showFeedback("Volume changed")
                    }
                }
                override fun onBrightnessChange(delta: Float) {
                    val win = requireActivity().window; val lp = win.attributes
                    val current = lp.screenBrightness.takeIf { it > 0f } ?: 0.5f
                    val updated = (current + delta * 0.5f).coerceIn(0.05f, 1f)
                    lp.screenBrightness = updated; win.attributes = lp
                    showFeedback("Brightness: ${(updated * 100).toInt()}%")
                }
                override fun onSingleTap() {}
                override fun onExitFullscreenGesture() {}
                override fun onShowMoreControlsGesture() {}
            },
            isFullscreenProvider = { false }
        )

        var gestureStreamActive = false

        view.setOnTouchListener { v, ev ->
            try {
                when (ev.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        if (touchHitsControls(ev)) {
                            gestureStreamActive = false
                            return@setOnTouchListener false
                        }
                        gestureStreamActive = true
                        return@setOnTouchListener gestureHelper?.onTouch(v, ev) ?: true
                    }
                    MotionEvent.ACTION_MOVE, MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_POINTER_UP -> {
                        return@setOnTouchListener if (gestureStreamActive) (gestureHelper?.onTouch(v, ev) ?: true) else false
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        val res = if (gestureStreamActive) (gestureHelper?.onTouch(v, ev) ?: true) else false
                        gestureStreamActive = false
                        return@setOnTouchListener res
                    }
                    else -> return@setOnTouchListener false
                }
            } catch (_: Throwable) {
                gestureStreamActive = false
                return@setOnTouchListener false
            }
        }

        topBar?.setOnTouchListener { v, ev ->
            if (ev.actionMasked == MotionEvent.ACTION_DOWN && touchHitsControls(ev)) return@setOnTouchListener false
            try {
                gestureHelper?.onTouch(v, ev) ?: false
            } catch (_: Throwable) { false }
        }
    }

    private fun touchHitsControls(ev: MotionEvent): Boolean {
        val controls = listOf<View?>(btnOpenAudio, btnPlayPause, btnLoop, btnAudioSpeed, audioSeekBar, txtAudioName, audioArtwork)
        val x = ev.rawX; val y = ev.rawY
        controls.forEach { view ->
            view ?: return@forEach
            if (!view.isShown) return@forEach
            val loc = IntArray(2)
            view.getLocationOnScreen(loc)
            val left = loc[0].toFloat(); val top = loc[1].toFloat()
            val right = left + view.width; val bottom = top + view.height
            if (x >= left && x <= right && y >= top && y <= bottom) return true
        }
        return false
    }

    // ---------------- service lifecycle helpers ----------------

    private fun bindAndStartService() {
        try {
            val ctx = requireContext()
            val intent = Intent(ctx, MediaPlaybackService::class.java).apply { action = MediaPlaybackService.ACTION_START_FOREGROUND }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) ctx.startForegroundService(intent) else ctx.startService(intent)
            ctx.bindService(intent, serviceConnection, Context.BIND_AUTO_CREATE)
        } catch (_: Throwable) { /* ignore */ }
    }

    // ---------------- lifecycle ----------------

    override fun onPause() {
        super.onPause()
        // don't stop service — let it continue playing in background
        val svc = playbackService
        if (svc != null && !svc.isPlaying()) setPlayUiPlaying(false)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        uiHandler.removeCallbacks(progressUpdater)
        gestureArea?.setOnTouchListener(null)
        topBar?.setOnTouchListener(null)
        gestureHelper = null

        // Unbind from service but don't stop it (so playback continues)
        if (serviceBound) {
            try {
                requireContext().unbindService(serviceConnection)
            } catch (_: Throwable) { }
            playbackService = null
            serviceBound = false
        }

        feedbackText = null
        rootView = null
    }

    // ---------------- utilities ----------------

    private fun formatMs(ms: Long): String {
        if (ms <= 0) return "00:00"
        val totalSec = (ms / 1000).toInt()
        val sec = totalSec % 60
        val min = (totalSec / 60) % 60
        val hours = totalSec / 3600
        return if (hours > 0) String.format("%d:%02d:%02d", hours, min, sec) else String.format("%02d:%02d", min, sec)
    }
}
