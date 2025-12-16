package com.streamplayer.ui

import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.util.Log
import android.view.*
import android.view.ViewGroup.LayoutParams
import android.widget.*
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.fragment.app.Fragment
import com.google.android.exoplayer2.DefaultLivePlaybackSpeedControl
import com.google.android.exoplayer2.ExoPlayer
import com.google.android.exoplayer2.MediaItem
import com.google.android.exoplayer2.PlaybackParameters
import com.google.android.exoplayer2.source.ProgressiveMediaSource
import com.google.android.exoplayer2.source.hls.HlsMediaSource
import com.google.android.exoplayer2.upstream.DefaultDataSource
import com.google.android.exoplayer2.ui.PlayerView
import com.streamplayer.R

class StreamFragment : Fragment() {
    private val TAG = "StreamFragment"

    // Views
    private var rootView: View? = null
    private var playerView: PlayerView? = null
    private var playerContainer: ViewGroup? = null
    private var topControls: View? = null
    private var bottomControls: View? = null
    private var playlistView: ListView? = null

    private var btnPlay: Button? = null
    private var btnFullscreen: ImageButton? = null
    private var urlInput: EditText? = null
    private var volumeControl: SeekBar? = null
    private var brightnessControl: SeekBar? = null

    // HUD overlay for volume/brightness
    private var feedbackText: TextView? = null

    // Activity overlay & bottom nav; overlayFallback is created programmatically if needed
    private var bottomNav: View? = null
    private var fullscreenContainer: FrameLayout? = null
    private var programmaticOverlayCreated = false
    private var overlayExitButton: ImageButton? = null

    // Player
    private var player: ExoPlayer? = null

    // Gestures
    private var gestureHelper: PlayerGestureHelper? = null

    // Playback speed (applied to player; default 1.0x)
    private var currentSpeed = 1.0f

    // State + guards
    @Volatile private var isTransitioning = false
    private var isFullscreen = false

    // Original parent info
    private var originalPlayerParent: ViewGroup? = null
    private var originalPlayerIndex: Int = -1
    private var originalPlayerLayoutParams: ViewGroup.LayoutParams? = null

    // Back callback
    private var backCallback: OnBackPressedCallback? = null

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val root = inflater.inflate(R.layout.fragment_stream, container, false)
        rootView = root

        // bind fragment views
        playerView = root.findViewById(R.id.playerView)
        playerContainer = root.findViewById(R.id.playerContainer)
        topControls = root.findViewById(R.id.topControls)
        bottomControls = root.findViewById(R.id.bottomControls)
        playlistView = root.findViewById(R.id.playlistView)

        btnPlay = root.findViewById(R.id.btnPlay)
        btnFullscreen = root.findViewById(R.id.btnFullscreen)
        urlInput = root.findViewById(R.id.urlInput)
        volumeControl = root.findViewById(R.id.volumeControl)
        brightnessControl = root.findViewById(R.id.brightnessControl)

        // attempt to find overlay & nav in activity; OK if null — we'll fallback
        try { bottomNav = requireActivity().findViewById(R.id.bottomNavigation) } catch (_: Throwable) { bottomNav = null }
        try { fullscreenContainer = requireActivity().findViewById(R.id.fullscreenContainer) } catch (_: Throwable) { fullscreenContainer = null }

        captureOriginalPlayerParent()
        setupPlayer()
        setupUiControls()
        populatePlaylist()
        setupFeedbackOverlay()
        setupGestures()
        registerBackHandler()
        setupIcons()   // <-- apply ic_play to btnPlay

        Log.d(TAG, "onCreateView done")
        return root
    }

    private fun captureOriginalPlayerParent() {
        try {
            playerView?.let { pv ->
                val parent = pv.parent
                if (parent is ViewGroup) {
                    originalPlayerParent = parent
                    var idx = -1
                    for (i in 0 until parent.childCount) {
                        if (parent.getChildAt(i) === pv) { idx = i; break }
                    }
                    originalPlayerIndex = idx
                    originalPlayerLayoutParams = pv.layoutParams
                    Log.d(TAG, "Captured original parent index=$originalPlayerIndex")
                } else {
                    Log.d(TAG, "playerView parent not a ViewGroup")
                }
            }
        } catch (t: Throwable) {
            Log.e(TAG, "captureOriginalParent failed: ${t.message}")
        }
    }

    private fun setupPlayer() {
        try {
            if (player != null) return  // avoid creating multiple instances

            // Preferred: use DefaultLivePlaybackSpeedControl for live stream friendly speed behavior.
            // If the class isn't available on older ExoPlayer versions, fall back to plain builder.
            player = try {
                ExoPlayer.Builder(requireContext())
                    .setLivePlaybackSpeedControl(
                        DefaultLivePlaybackSpeedControl.Builder()
                            .setFallbackMaxPlaybackSpeed(1.04f)
                            .setFallbackMinPlaybackSpeed(0.96f)
                            .build()
                    )
                    .build()
            } catch (t: Throwable) {
                // fallback — still OK
                ExoPlayer.Builder(requireContext()).build()
            }

            playerView?.player = player
            // Ensure controller works and is shown by default
            playerView?.useController = true
            playerView?.setControllerShowTimeoutMs(4000) // show for 4s by default
            playerView?.showController()
            Log.d(TAG, "ExoPlayer initialized (with live playback support where available)")
        } catch (t: Throwable) {
            Log.e(TAG, "setupPlayer failed: ${t.message}")
        }
    }

    private fun setupUiControls() {
        btnPlay?.setOnClickListener {
            val url = urlInput?.text?.toString()?.trim()
            if (url.isNullOrEmpty()) {
                Toast.makeText(requireContext(), "Please enter a stream URL", Toast.LENGTH_SHORT).show()
            } else {
                prepareAndPlay(url)
            }
        }

        // Long-press Play to change playback speed (shortcut)
        btnPlay?.setOnLongClickListener {
            showSpeedDialog()
            true
        }

        // Always route fullscreen toggle to the same handler
        btnFullscreen?.setOnClickListener {
            if (isTransitioning) {
                Log.d(TAG, "ignoring fullscreen tap: transition in progress")
                return@setOnClickListener
            }
            toggleFullscreenSafely()
        }

        volumeControl?.max = 100
        volumeControl?.progress = 100
        volumeControl?.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                player?.volume = progress / 100f
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        })

        brightnessControl?.max = 100
        val cur = (requireActivity().window.attributes.screenBrightness * 100).toInt().coerceIn(0, 100)
        brightnessControl?.progress = if (cur == 0) 50 else cur
        brightnessControl?.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                val lp = requireActivity().window.attributes
                lp.screenBrightness = (progress / 100f).coerceIn(0.01f, 1f)
                requireActivity().window.attributes = lp
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        })
    }

    /** Apply icons to buttons */
    private fun setupIcons() {
        val ctx = requireContext()

        // Play button with ic_play on the left
        btnPlay?.apply {
            val d = ContextCompat.getDrawable(ctx, R.drawable.ic_play)
            setCompoundDrawablesWithIntrinsicBounds(d, null, null, null)
            compoundDrawablePadding = (8 * resources.displayMetrics.density).toInt()
        }
    }

    private fun populatePlaylist() {
        val list = listOf(
            "https://bitdash-a.akamaihd.net/content/sintel/hls/playlist.m3u8",
            "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/BigBuckBunny.mp4"
        )
        try {
            val adapter = ArrayAdapter(requireContext(), android.R.layout.simple_list_item_1, list)
            playlistView?.adapter = adapter
            playlistView?.setOnItemClickListener { _, _, pos, _ ->
                urlInput?.setText(list[pos]); prepareAndPlay(list[pos])
            }
        } catch (t: Throwable) {
            Log.e(TAG, "populatePlaylist failed: ${t.message}")
        }
    }

    private fun prepareAndPlay(uriString: String) {
        try {
            val exo = player ?: run { setupPlayer(); player!! }
            val uri = Uri.parse(uriString)
            val ds = DefaultDataSource.Factory(requireContext())
            val mediaSource = if (uriString.contains(".m3u8", true)) {
                HlsMediaSource.Factory(ds).createMediaSource(MediaItem.fromUri(uri))
            } else {
                ProgressiveMediaSource.Factory(ds).createMediaSource(MediaItem.fromUri(uri))
            }
            exo.stop()
            exo.setMediaSource(mediaSource)
            exo.prepare()
            // apply selected playback speed before starting
            setPlaybackSpeed(currentSpeed)
            exo.playWhenReady = true
            Log.d(TAG, "Playing: $uriString (speed=${currentSpeed}x)")
        } catch (t: Throwable) {
            Log.e(TAG, "prepareAndPlay failed: ${t.message}")
            Toast.makeText(requireContext(), "Play failed: ${t.message}", Toast.LENGTH_LONG).show()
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
                // preserve pitch (use current pitch if set)
                val pitch = exo.playbackParameters.pitch
                exo.setPlaybackParameters(PlaybackParameters(speed, pitch))
            }
            showFeedback("Speed: ${currentSpeed}x")
        } catch (t: Throwable) {
            Log.w(TAG, "setPlaybackSpeed failed: ${t.message}")
        }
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
     * Attach global gesture controls to the stream player surface.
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
                }

                override fun onSeek(deltaMs: Long) {
                    val exo = player ?: return
                    val duration = exo.duration
                    if (duration <= 0) return
                    val newPos = (exo.currentPosition + deltaMs)
                        .coerceIn(0L, duration)
                    exo.seekTo(newPos)
                }

                override fun onVolumeChange(delta: Float) {
                    val exo = player ?: return
                    val newVolume = (exo.volume + delta * 0.1f).coerceIn(0f, 1f)
                    exo.volume = newVolume
                    val percent = (newVolume * 100).toInt()
                    showFeedback("Volume: $percent%")
                    volumeControl?.progress = percent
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
                    brightnessControl?.progress = percent
                }

                override fun onSingleTap() {
                    playerView?.showController()
                }

                override fun onExitFullscreenGesture() {
                    if (isFullscreen && !isTransitioning) {
                        toggleFullscreenSafely()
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

    private fun toggleFullscreenSafely() {
        if (!isAdded) { Log.w(TAG, "toggleFullscreen: fragment not added"); return }
        isTransitioning = true
        try {
            if (!isFullscreen) {
                val overlayOk = ensureOverlayAvailable()
                val moved = movePlayerToOverlay(overlayOk)
                if (!moved) {
                    // fallback: resize in-fragment
                    resizePlayerInFragment(true)
                }
                // Only set state true once move/resize done
                isFullscreen = true
                btnFullscreen?.setImageResource(R.drawable.ic_fullscreen_exit)
                // HIDE enter-fullscreen button while we are in fullscreen
                btnFullscreen?.visibility = View.GONE
            } else {
                val restored = restorePlayerFromOverlay()
                if (!restored) {
                    resizePlayerInFragment(false)
                }
                // ensure state false after restore
                isFullscreen = false
                btnFullscreen?.setImageResource(R.drawable.ic_fullscreen)
                // SHOW it again on normal mode
                btnFullscreen?.visibility = View.VISIBLE
            }
        } catch (t: Throwable) {
            Log.e(TAG, "toggleFullscreenSafely error: ${t.message}")
        } finally {
            // always re-enable controller visibility & request layout
            playerView?.useController = true
            playerView?.setControllerShowTimeoutMs(4000)
            playerView?.showController()
            playerView?.requestLayout()
            playerView?.invalidate()

            isTransitioning = false
        }
    }

    // === fullscreen overlay code ===

    private fun ensureOverlayAvailable(): Boolean {
        if (fullscreenContainer != null) {
            ensureOverlayHasExitButton(fullscreenContainer!!)
            return true
        }
        try {
            val activity = requireActivity()
            val content = activity.findViewById<ViewGroup>(android.R.id.content)
            // create overlay
            val overlay = FrameLayout(requireContext()).apply {
                id = View.generateViewId()
                setBackgroundColor(Color.BLACK)
                layoutParams = ViewGroup.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
                elevation = 9999f
            }
            content.addView(overlay)
            fullscreenContainer = overlay
            programmaticOverlayCreated = true
            ensureOverlayHasExitButton(overlay)
            Log.d(TAG, "Programmatic overlay created and attached to android.R.id.content")
            return true
        } catch (t: Throwable) {
            Log.e(TAG, "ensureOverlayAvailable failed: ${t.message}")
            return false
        }
    }

    private fun ensureOverlayHasExitButton(overlay: ViewGroup) {
        try {
            overlayExitButton?.let { btn ->
                if (btn.parent === overlay) return
            }

            val exitBtn = ImageButton(requireContext()).apply {
                val size = (48 * resources.displayMetrics.density).toInt()
                layoutParams = FrameLayout.LayoutParams(size, size, Gravity.TOP or Gravity.END).apply {
                    val m = (12 * resources.displayMetrics.density).toInt()
                    setMargins(m, m, m, m)
                }
                setImageResource(R.drawable.ic_fullscreen_exit)
                background = null
                contentDescription = "Exit fullscreen"
                elevation = 10000f
                setColorFilter(Color.WHITE)
                setOnClickListener {
                    if (!isTransitioning) {
                        isTransitioning = true
                        val restored = restorePlayerFromOverlay()
                        if (!restored) resizePlayerInFragment(false)
                        isFullscreen = false
                        btnFullscreen?.setImageResource(R.drawable.ic_fullscreen)
                        btnFullscreen?.visibility = View.VISIBLE
                        isTransitioning = false
                    }
                }
            }

            overlayExitButton?.let { old ->
                (old.parent as? ViewGroup)?.removeView(old)
            }

            overlay.addView(exitBtn)
            overlayExitButton = exitBtn
        } catch (t: Throwable) {
            Log.e(TAG, "ensureOverlayHasExitButton failed: ${t.message}")
        }
    }

    private fun movePlayerToOverlay(ensureOverlayExists: Boolean): Boolean {
        if (!isAdded) return false
        val container = fullscreenContainer
        if (container == null && !ensureOverlayExists) {
            Log.w(TAG, "movePlayerToOverlay: no container available")
            return false
        }

        try {
            val overlay = container ?: run {
                if (!ensureOverlayAvailable()) return false
                fullscreenContainer!!
            }

            topControls?.visibility = View.GONE
            bottomControls?.visibility = View.GONE
            playlistView?.visibility = View.GONE
            bottomNav?.visibility = View.GONE

            overlay.visibility = View.VISIBLE
            overlay.bringToFront()
            overlay.elevation = 9999f
            overlay.setBackgroundColor(Color.BLACK)

            ensureOverlayHasExitButton(overlay)

            requireActivity().runOnUiThread {
                val pv = playerView ?: return@runOnUiThread
                (pv.parent as? ViewGroup)?.let { parent ->
                    if (parent.indexOfChild(pv) >= 0) parent.removeView(pv)
                }
                val params = FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
                if (pv.parent != null) (pv.parent as? ViewGroup)?.removeView(pv)
                overlay.addView(pv, params)
                pv.useController = true
                pv.setControllerShowTimeoutMs(4000)
                pv.showController()
                pv.requestLayout(); pv.invalidate()
            }

            val w = requireActivity().window
            WindowInsetsControllerCompat(w, w.decorView).let { c ->
                c.hide(WindowInsetsCompat.Type.systemBars())
                c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }

            Log.d(TAG, "movePlayerToOverlay: success")
            return true
        } catch (t: Throwable) {
            Log.e(TAG, "movePlayerToOverlay failed: ${t.message}")
            return false
        }
    }

    private fun restorePlayerFromOverlay(): Boolean {
        if (!isAdded) return false
        val overlay = fullscreenContainer
        try {
            requireActivity().runOnUiThread {
                val pv = playerView ?: return@runOnUiThread

                if (overlay != null && pv.parent === overlay) {
                    overlay.removeView(pv)
                } else {
                    (pv.parent as? ViewGroup)?.removeView(pv)
                }

                val target = playerContainer ?: originalPlayerParent
                val params = originalPlayerLayoutParams ?: ViewGroup.LayoutParams(
                    LayoutParams.MATCH_PARENT,
                    (240 * resources.displayMetrics.density + 0.5f).toInt()
                )

                if (pv.parent != null) (pv.parent as? ViewGroup)?.removeView(pv)
                if (target != null) {
                    if (originalPlayerIndex >= 0 && originalPlayerIndex <= target.childCount) {
                        target.addView(pv, originalPlayerIndex, params)
                    } else {
                        target.addView(pv, params)
                    }
                } else {
                    (rootView as? ViewGroup)?.addView(pv, params)
                }

                topControls?.visibility = View.VISIBLE
                bottomControls?.visibility = View.VISIBLE
                playlistView?.visibility = View.VISIBLE
                bottomNav?.visibility = View.VISIBLE

                val w = requireActivity().window
                WindowInsetsControllerCompat(w, w.decorView).show(WindowInsetsCompat.Type.systemBars())

                pv.useController = true
                pv.setControllerShowTimeoutMs(4000)
                pv.showController()
                pv.requestLayout(); pv.invalidate()
            }

            if (programmaticOverlayCreated && overlay != null) {
                try {
                    overlayExitButton?.let { (overlay as ViewGroup).removeView(it) }
                    overlayExitButton = null

                    (requireActivity().findViewById<ViewGroup>(android.R.id.content)).removeView(overlay)
                    fullscreenContainer = null
                    programmaticOverlayCreated = false
                    Log.d(TAG, "Programmatic overlay removed")
                } catch (t: Throwable) {
                    Log.w(TAG, "Failed to remove programmatic overlay: ${t.message}")
                }
            } else if (overlay != null) {
                overlayExitButton?.let { (overlay as ViewGroup).removeView(it) }
                overlayExitButton = null
                overlay.visibility = View.GONE
            }

            isFullscreen = false
            btnFullscreen?.setImageResource(R.drawable.ic_fullscreen)
            btnFullscreen?.visibility = View.VISIBLE
            Log.d(TAG, "restorePlayerFromOverlay: success")
            return true
        } catch (t: Throwable) {
            Log.e(TAG, "restorePlayerFromOverlay failed: ${t.message}")
            return false
        }
    }

    private fun resizePlayerInFragment(enter: Boolean) {
        try {
            requireActivity().runOnUiThread {
                if (enter) {
                    topControls?.visibility = View.GONE
                    bottomControls?.visibility = View.GONE
                    playlistView?.visibility = View.GONE
                    val params = playerContainer?.layoutParams
                    params?.height = LayoutParams.MATCH_PARENT
                    playerContainer?.layoutParams = params
                    WindowInsetsControllerCompat(requireActivity().window, requireActivity().window.decorView)
                        .hide(WindowInsetsCompat.Type.systemBars())
                    // entering fullscreen via fallback => hide button
                    btnFullscreen?.visibility = View.GONE
                } else {
                    topControls?.visibility = View.VISIBLE
                    bottomControls?.visibility = View.VISIBLE
                    playlistView?.visibility = View.VISIBLE
                    val scale = resources.displayMetrics.density
                    val h = (240 * scale + 0.5f).toInt()
                    val params = playerContainer?.layoutParams
                    params?.height = h
                    playerContainer?.layoutParams = params
                    WindowInsetsControllerCompat(requireActivity().window, requireActivity().window.decorView)
                        .show(WindowInsetsCompat.Type.systemBars())
                    // back to normal => show button
                    btnFullscreen?.visibility = View.VISIBLE
                }
                playerView?.useController = true
                playerView?.setControllerShowTimeoutMs(4000)
                playerView?.showController()
            }
        } catch (t: Throwable) {
            Log.e(TAG, "resizePlayerInFragment failed: ${t.message}")
        }
    }

    private fun registerBackHandler() {
        try {
            backCallback = object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    if (isFullscreen) {
                        if (!isTransitioning) {
                            isTransitioning = true
                            val restored = restorePlayerFromOverlay()
                            if (!restored) resizePlayerInFragment(false)
                            isFullscreen = false
                            isTransitioning = false
                        }
                    } else {
                        isEnabled = false
                        requireActivity().onBackPressed()
                    }
                }
            }
            requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner, backCallback!!)
        } catch (t: Throwable) {
            Log.w(TAG, "registerBackHandler failed: ${t.message}")
        }
    }

    override fun onResume() {
        super.onResume()
        playerView?.useController = true
        playerView?.setControllerShowTimeoutMs(4000)
        if (isFullscreen && fullscreenContainer != null) {
            movePlayerToOverlay(true)
        }
    }

    override fun onPause() {
        super.onPause()
        // Stop active playback when fragment not in foreground (saves battery)
        player?.playWhenReady = false
    }

    override fun onStop() {
        super.onStop()
        // Extra safety: stop decoding and release stream while fragment not visible
        player?.stop()
        player?.clearMediaItems()
    }

    override fun onDestroyView() {
        try {
            if (isFullscreen) restorePlayerFromOverlay()
        } catch (_: Throwable) {}

        // Detach player from view and gesture listener to avoid leaks
        playerView?.setOnTouchListener(null)
        playerView?.player = null

        // Fully release player (critical for battery)
        player?.release()
        player = null

        backCallback?.remove()
        overlayExitButton = null
        gestureHelper = null
        feedbackText = null

        rootView = null
        playerView = null
        playerContainer = null
        topControls = null
        bottomControls = null
        playlistView = null
        btnPlay = null
        btnFullscreen = null
        urlInput = null
        volumeControl = null
        brightnessControl = null
        bottomNav = null
        fullscreenContainer = null

        super.onDestroyView()
    }
}
