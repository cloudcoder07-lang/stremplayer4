package com.streamplayer.ui

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.*
import android.view.ViewGroup.LayoutParams
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.fragment.app.Fragment
import androidx.appcompat.app.AlertDialog
import com.google.android.exoplayer2.ExoPlayer
import com.google.android.exoplayer2.MediaItem
import com.google.android.exoplayer2.PlaybackParameters
import com.google.android.exoplayer2.DefaultLivePlaybackSpeedControl
import com.google.android.exoplayer2.ui.PlayerView
import com.streamplayer.R

class VideoFragment : Fragment() {

    // UI
    private var rootView: View? = null
    private var topBar: View? = null
    private var playerContainer: ViewGroup? = null
    private var playerView: PlayerView? = null
    private var btnPickVideo: Button? = null
    private var btnPlayPause: Button? = null
    private var btnFullscreen: ImageButton? = null
    private var btnSpeed: ImageButton? = null
    private var txtVideoName: TextView? = null

    // HUD overlay for volume/brightness
    private var feedbackText: TextView? = null

    // Activity views
    private var bottomNav: View? = null

    // Player
    private var player: ExoPlayer? = null
    private var selectedUri: Uri? = null
    private var isFullscreen = false

    // Gestures
    private var gestureHelper: PlayerGestureHelper? = null

    // Playback speed
    private var currentSpeed = 1.0f

    // Pick local video via system file picker (no storage permission needed)
    private val pickVideoLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
            if (uri != null) {
                requireContext().contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
                selectedUri = uri
                txtVideoName?.text = uri.lastPathSegment ?: "Selected video"
                prepareAndPlay(uri)
                updatePlayPauseUi(isPlaying = true)
            }
        }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        val root = inflater.inflate(R.layout.fragment_video, container, false)
        rootView = root

        // Bind views
        topBar = root.findViewById(R.id.topBar)
        playerContainer = root.findViewById(R.id.videoPlayerContainer)
        playerView = root.findViewById(R.id.videoPlayerView)
        btnPickVideo = root.findViewById(R.id.btnPickVideo)
        btnPlayPause = root.findViewById(R.id.btnVideoPlayPause)
        btnFullscreen = root.findViewById(R.id.btnVideoFullscreen)
        btnSpeed = root.findViewById(R.id.btnSpeed)
        txtVideoName = root.findViewById(R.id.txtVideoName)

        // Activity bottom nav (guarded to avoid crashes if missing)
        bottomNav = try {
            requireActivity().findViewById(R.id.bottomNavigation)
        } catch (_: Throwable) {
            null
        }

        setupPlayer()
        setupUi()
        setupFeedbackOverlay()
        setupGestures()
        setupIcons()   // apply ic_open / ic_play / ic_speed
        updateSpeedButtonLabel()

        // wire speed button (safely)
        btnSpeed?.setOnClickListener {
            showSpeedDialog()
        }

        return root
    }

    /**
     * Initialize ExoPlayer.
     *
     * This uses DefaultLivePlaybackSpeedControl so live playback can be slightly
     * adjusted (e.g. 0.96..1.04) to stay close to the live edge. If your app
     * doesn't include that class (very old ExoPlayer), the try/catch will fall
     * back to the plain builder.
     */
    private fun setupPlayer() {
        if (player != null) return  // avoid multiple instances

        try {
            // Preferred: build player with live playback speed control (for live streams)
            player = ExoPlayer.Builder(requireContext())
                .setLivePlaybackSpeedControl(
                    DefaultLivePlaybackSpeedControl.Builder()
                        .setFallbackMaxPlaybackSpeed(1.04f) // allow slight speed-up for live
                        .setFallbackMinPlaybackSpeed(0.96f) // allow slight slow-down for live
                        .build()
                )
                .build()
            playerView?.player = player
            playerView?.useController = true
            playerView?.setControllerShowTimeoutMs(4000)
        } catch (t: Throwable) {
            // If DefaultLivePlaybackSpeedControl is not on the classpath, fall back
            // to a plain player builder so the app still works.
            player = ExoPlayer.Builder(requireContext()).build().also { exo ->
                playerView?.player = exo
                playerView?.useController = true
                playerView?.setControllerShowTimeoutMs(4000)
            }
        }
    }

    private fun setupUi() {
        // Open video from local storage
        btnPickVideo?.setOnClickListener {
            pickVideoLauncher.launch(arrayOf("video/*"))
        }

        // Play/Pause
        btnPlayPause?.setOnClickListener {
            val exo = player ?: return@setOnClickListener
            if (selectedUri == null) {
                Toast.makeText(requireContext(), "Open a video first", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            if (exo.isPlaying) {
                exo.playWhenReady = false
            } else {
                if (exo.playbackState == ExoPlayer.STATE_IDLE) {
                    prepareAndPlay(selectedUri!!)
                } else {
                    exo.playWhenReady = true
                }
            }
            updatePlayPauseUi(isPlaying = exo.isPlaying)
        }

        // Long-press Play to change playback speed
        btnPlayPause?.setOnLongClickListener {
            showSpeedDialog()
            true
        }

        // Fullscreen toggle (hide top bar + bottom nav)
        btnFullscreen?.setOnClickListener {
            toggleFullscreen()
        }
    }

    /** Apply icons to buttons */
    private fun setupIcons() {
        val context = requireContext()

        // Open video icon on left of text
        btnPickVideo?.apply {
            val d = ContextCompat.getDrawable(context, R.drawable.ic_open)
            setCompoundDrawablesWithIntrinsicBounds(d, null, null, null)
            compoundDrawablePadding = (8 * resources.displayMetrics.density).toInt()
        }

        // Initial state for play button (Play + icon)
        updatePlayPauseUi(isPlaying = false)

        // Speed button drawable (if available)
        btnSpeed?.apply {
            val d = ContextCompat.getDrawable(context, R.drawable.ic_speed)
            setImageDrawable(d)
        }
    }

    /** Centralised Play/Pause text + icon handling */
    private fun updatePlayPauseUi(isPlaying: Boolean) {
        val context = context ?: return
        btnPlayPause?.apply {
            text = if (isPlaying) "Pause" else "Play"
            val d = ContextCompat.getDrawable(context, R.drawable.ic_play)
            setCompoundDrawablesWithIntrinsicBounds(d, null, null, null)
            compoundDrawablePadding = (8 * resources.displayMetrics.density).toInt()
        }
    }

    // --- Playback speed helpers ---

    private fun showSpeedDialog() {
        val labels = arrayOf("0.5x", "0.75x", "1.0x", "1.25x", "1.5x", "2.0x")
        val values = floatArrayOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f)

        val currentIndex = values.indexOfFirst { it == currentSpeed }.let {
            if (it >= 0) it else 2 // default to 1.0x
        }

        AlertDialog.Builder(requireContext())
            .setTitle("Playback speed")
            .setSingleChoiceItems(labels, currentIndex) { dialog, which ->
                setPlaybackSpeed(values[which])
                dialog.dismiss()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun setPlaybackSpeed(speed: Float) {
        currentSpeed = speed
        try {
            player?.let { exo ->
                val params = exo.playbackParameters
                exo.setPlaybackParameters(PlaybackParameters(speed, params.pitch))
            }
            showFeedback("Speed: ${currentSpeed}x")
        } catch (_: Throwable) {
            // ignore if not supported
        }
        updateSpeedButtonLabel()
    }

    private fun updateSpeedButtonLabel() {
        val s = if (currentSpeed % 1.0f == 0f) String.format("%.0fx", currentSpeed) else String.format("%.2gx", currentSpeed)
        btnSpeed?.contentDescription = "Speed $s"
        btnSpeed?.alpha = if (currentSpeed == 1.0f) 0.9f else 1.0f
    }

    /**
     * Small overlay TextView in the playerContainer showing %
     */
    private fun setupFeedbackOverlay() {
        val container = playerContainer as? FrameLayout ?: return

        feedbackText = TextView(requireContext()).apply {
            text = ""
            setTextColor(0xFFFFFFFF.toInt())
            textSize = 16f
            setPadding(24, 12, 24, 12)
            setBackgroundColor(0x66000000) // semi-transparent black
            visibility = View.GONE
        }

        val lp = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.CENTER
        )
        container.addView(feedbackText, lp)
    }

    private fun showFeedback(message: String) {
        val tv = feedbackText ?: return
        tv.text = message
        tv.visibility = View.VISIBLE
        tv.alpha = 1f
        tv.animate().cancel()
        tv.animate()
            .alpha(0f)
            .setStartDelay(700)
            .setDuration(300)
            .withEndAction { tv.visibility = View.GONE }
            .start()
    }

    /**
     * Attach global gesture controls to the video player surface.
     */
    private fun setupGestures() {
        val pv = playerView ?: return

        gestureHelper = PlayerGestureHelper(
            context = requireContext(),
            targetView = pv,
            callback = object : PlayerGestureHelper.Callback {
                override fun onTogglePlayPause() {
                    val exo = player ?: return
                    exo.playWhenReady = !exo.isPlaying
                    updatePlayPauseUi(isPlaying = exo.isPlaying)
                }

                override fun onSeek(deltaMs: Long) {
                    val exo = player ?: return
                    if (exo.duration <= 0) return
                    val newPos = (exo.currentPosition + deltaMs)
                        .coerceIn(0L, exo.duration)
                    exo.seekTo(newPos)
                }

                override fun onVolumeChange(delta: Float) {
                    val exo = player ?: return
                    val newVolume = (exo.volume + delta * 0.1f).coerceIn(0f, 1f)
                    exo.volume = newVolume
                    val percent = (newVolume * 100).toInt()
                    showFeedback("Volume: $percent%")
                }

                override fun onBrightnessChange(delta: Float) {
                    val window = requireActivity().window
                    val lp = window.attributes
                    val current = if (lp.screenBrightness <= 0f) 0.5f else lp.screenBrightness
                    val updated = (current + delta * 0.5f).coerceIn(0.05f, 1f)
                    lp.screenBrightness = updated
                    window.attributes = lp
                    val percent = (updated * 100).toInt().coerceIn(5, 100)
                    showFeedback("Brightness: $percent%")
                }

                override fun onSingleTap() {
                    playerView?.showController()
                }

                override fun onExitFullscreenGesture() {
                    if (isFullscreen) {
                        exitFullscreen()
                    }
                }

                override fun onShowMoreControlsGesture() {
                    playerView?.showController()
                }
            },
            isFullscreenProvider = { isFullscreen }
        )

        pv.setOnTouchListener(gestureHelper)
        pv.isClickable = true
        pv.isFocusable = true
    }

    private fun prepareAndPlay(uri: Uri) {
        val exo = player ?: run {
            setupPlayer()
            player!!
        }
        val mediaItem = MediaItem.fromUri(uri)
        exo.setMediaItem(mediaItem)
        exo.prepare()
        setPlaybackSpeed(currentSpeed)   // apply current speed
        exo.playWhenReady = true
    }

    // --- Fullscreen handling ---

    private fun toggleFullscreen() {
        if (isFullscreen) {
            exitFullscreen()
        } else {
            enterFullscreen()
        }
    }

    private fun enterFullscreen() {
        val activity = requireActivity()
        val window = activity.window

        // Hide top bar
        topBar?.visibility = View.GONE

        // Hide bottom navigation bar from Activity
        bottomNav?.visibility = View.GONE

        // Expand player container to fill screen height
        val params = playerContainer?.layoutParams
        params?.height = LayoutParams.MATCH_PARENT
        playerContainer?.layoutParams = params

        // Hide system bars (status + nav)
        WindowInsetsControllerCompat(window, window.decorView).let { controller ->
            controller.hide(WindowInsetsCompat.Type.systemBars())
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }

        // Update icon/state
        btnFullscreen?.setImageResource(R.drawable.ic_fullscreen_exit)
        isFullscreen = true

        playerView?.requestLayout()
    }

    private fun exitFullscreen() {
        val activity = requireActivity()
        val window = activity.window

        // Show top bar again
        topBar?.visibility = View.VISIBLE

        // Show bottom nav again
        bottomNav?.visibility = View.VISIBLE

        // Restore fixed height (240dp as in XML)
        val scale = resources.displayMetrics.density
        val heightPx = (240 * scale + 0.5f).toInt()
        val params = playerContainer?.layoutParams
        params?.height = heightPx
        playerContainer?.layoutParams = params

        // Show system bars again
        WindowInsetsControllerCompat(window, window.decorView)
            .show(WindowInsetsCompat.Type.systemBars())

        btnFullscreen?.setImageResource(R.drawable.ic_fullscreen)
        isFullscreen = false

        playerView?.requestLayout()
    }

    // --- Lifecycle ---

    override fun onPause() {
        super.onPause()
        // Pause playback when fragment not in foreground (saves battery)
        player?.playWhenReady = false
        updatePlayPauseUi(isPlaying = false)
    }

    override fun onStop() {
        super.onStop()
        // Extra safety: stop decoding and detach stream while fragment not visible
        player?.stop()
        player?.clearMediaItems()
    }

    override fun onDestroyView() {
        // If we're in fullscreen, restore layout before views get nulled
        if (isFullscreen) {
            exitFullscreen()
        }

        // Detach gesture listener & player from view to avoid leaks
        playerView?.setOnTouchListener(null)
        playerView?.player = null

        // Release player to free resources (critical for battery)
        player?.release()
        player = null

        gestureHelper = null
        feedbackText = null

        rootView = null
        topBar = null
        playerContainer = null
        playerView = null
        btnPickVideo = null
        btnPlayPause = null
        btnFullscreen = null
        btnSpeed = null
        txtVideoName = null
        bottomNav = null

        super.onDestroyView()
    }
}
