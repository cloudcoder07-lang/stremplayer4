package com.streamplayer.ui

import android.content.Context
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs

/**
 * Shared gesture handler for any video/audio surface.
 *
 * Gestures:
 * - Double tap: play / pause
 * - Horizontal swipe: seek (deltaMs, + forward / - backward)
 * - Vertical swipe LEFT side: brightness change (delta in [-1f, +1f])
 * - Vertical swipe RIGHT side: volume change (delta in [-1f, +1f])
 * - Single tap: show controls
 * - In fullscreen on release:
 *      large swipe down  -> exit fullscreen
 *      large swipe up    -> show more controls
 */
class PlayerGestureHelper(
    context: Context,
    private val targetView: View,
    private val callback: Callback,
    private val isFullscreenProvider: () -> Boolean
) : View.OnTouchListener {

    interface Callback {
        fun onTogglePlayPause()
        fun onSeek(deltaMs: Long)
        fun onVolumeChange(delta: Float)
        fun onBrightnessChange(delta: Float)
        fun onSingleTap()
        fun onExitFullscreenGesture()
        fun onShowMoreControlsGesture()
    }

    private val detector = GestureDetector(context, GestureListener())
    private var activeMode: Mode? = null
    private var initialX = 0f
    private var initialY = 0f

    // tuning
    private val minScrollDistance = 20f     // px before we treat as gesture
    private val maxSeekMs = 60_000L         // full-width swipe = 60s
    private val maxDeltaFactor = 1.0f       // for brightness/volume scaling
    private val fullscreenSwipeThresholdPx = 150f

    private enum class Mode { SEEK, VOLUME, BRIGHTNESS }

    override fun onTouch(v: View?, event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                initialX = event.x
                initialY = event.y
                activeMode = null
            }

            MotionEvent.ACTION_MOVE -> {
                val dx = event.x - initialX
                val dy = event.y - initialY

                if (activeMode == null) {
                    // decide if it's horizontal vs vertical
                    if (abs(dx) > abs(dy) && abs(dx) > minScrollDistance) {
                        activeMode = Mode.SEEK
                    } else if (abs(dy) > minScrollDistance) {
                        val half = targetView.width / 2f
                        activeMode =
                            if (initialX < half) Mode.BRIGHTNESS else Mode.VOLUME
                    }
                }

                when (activeMode) {
                    Mode.SEEK -> {
                        val width = targetView.width.coerceAtLeast(1)
                        val factor = dx / width           // roughly -1..+1
                        val deltaMs = (factor * maxSeekMs).toLong()
                        callback.onSeek(deltaMs)
                    }
                    Mode.VOLUME -> {
                        val height = targetView.height.coerceAtLeast(1)
                        val factor = -(dy / height)        // up = +
                        val clamped = factor.coerceIn(-maxDeltaFactor, maxDeltaFactor)
                        callback.onVolumeChange(clamped)
                    }
                    Mode.BRIGHTNESS -> {
                        val height = targetView.height.coerceAtLeast(1)
                        val factor = -(dy / height)
                        val clamped = factor.coerceIn(-maxDeltaFactor, maxDeltaFactor)
                        callback.onBrightnessChange(clamped)
                    }
                    null -> Unit
                }
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                // detect fullscreen swipe up/down if we didn't already lock into seek/volume/brightness
                val dx = event.x - initialX
                val dy = event.y - initialY

                if (activeMode == null && isFullscreenProvider()) {
                    if (abs(dy) > fullscreenSwipeThresholdPx && abs(dy) > abs(dx)) {
                        if (dy > 0) {
                            // swipe down
                            callback.onExitFullscreenGesture()
                        } else {
                            // swipe up
                            callback.onShowMoreControlsGesture()
                        }
                    }
                }

                activeMode = null
            }
        }

        detector.onTouchEvent(event)
        // consume so ExoPlayer's own touch handling won't conflict
        return true
    }

    private inner class GestureListener : GestureDetector.SimpleOnGestureListener() {

        override fun onDoubleTap(e: MotionEvent): Boolean {
            callback.onTogglePlayPause()
            return true
        }

        override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
            callback.onSingleTap()
            return true
        }

        // NOTE: we intentionally do NOT override onFling here,
        // to avoid signature mismatches across SDK versions.
    }
}
