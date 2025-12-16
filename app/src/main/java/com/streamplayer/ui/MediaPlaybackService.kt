package com.streamplayer.ui

import android.app.*
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioManager
import android.os.Binder
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import com.google.android.exoplayer2.ExoPlayer
import com.google.android.exoplayer2.MediaItem
import com.google.android.exoplayer2.Player
import com.google.android.exoplayer2.PlaybackParameters
import com.streamplayer.R

class MediaPlaybackService : Service() {

    companion object {
        const val TAG = "MediaPlaybackService"
        const val CHANNEL_ID = "streamplayer_playback"
        const val NOTIF_ID = 1001

        const val ACTION_START_FOREGROUND = "com.streamplayer.action.START_FOREGROUND"
        const val ACTION_STOP_FOREGROUND = "com.streamplayer.action.STOP_FOREGROUND"

        const val EXTRA_URI = "extra_uri"
    }

    private val binder = LocalBinder()
    private var player: ExoPlayer? = null
    private var wakeLock: PowerManager.WakeLock? = null

    inner class LocalBinder : Binder() {
        fun getService(): MediaPlaybackService = this@MediaPlaybackService
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        initPlayer()
    }

    override fun onBind(intent: Intent?): IBinder? = binder

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START_FOREGROUND -> {
                val uriStr = intent.getStringExtra(EXTRA_URI)
                acquireWakeLock()
                startForeground(NOTIF_ID, buildNotification(uriStr))
                // do not auto-play unless requested by playUri()
                return START_STICKY
            }
            ACTION_STOP_FOREGROUND -> {
                stopForeground(true)
                releaseWakeLockIfHeld()
                stopSelf()
                return START_NOT_STICKY
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        super.onDestroy()
        player?.release()
        player = null
        releaseWakeLockIfHeld()
    }

    // ---------------- Player management ----------------

    private fun initPlayer() {
        if (player != null) return
        player = ExoPlayer.Builder(this).build().also { exo ->
            // basic audio attributes so system treats this as media playback
            exo.setAudioAttributes(
                com.google.android.exoplayer2.audio.AudioAttributes.Builder()
                    .setUsage(com.google.android.exoplayer2.C.USAGE_MEDIA)
                    .setContentType(com.google.android.exoplayer2.C.CONTENT_TYPE_MUSIC)
                    .build(),
                true
            )
            exo.addListener(object : Player.Listener {
                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    // keep service foreground running while playing
                    if (isPlaying) {
                        // ensure foreground
                        val notif = buildNotification(null)
                        startForeground(NOTIF_ID, notif)
                    }
                }
            })
        }
    }

    fun playUri(uriString: String) {
        initPlayer()
        try {
            val uri = android.net.Uri.parse(uriString)
            val mi = MediaItem.fromUri(uri)
            player?.setMediaItem(mi)
            player?.prepare()
            player?.playWhenReady = true
            acquireWakeLock()
            val notif = buildNotification(uriString)
            startForeground(NOTIF_ID, notif)
        } catch (t: Throwable) {
            Log.w(TAG, "playUri failed: ${t.message}")
        }
    }

    fun play() { player?.playWhenReady = true; acquireWakeLock() }
    fun pause() { player?.playWhenReady = false }
    fun isPlaying(): Boolean = player?.isPlaying == true
    fun duration(): Long = player?.duration ?: 0L
    fun position(): Long = player?.currentPosition ?: 0L
    fun seekTo(posMs: Long) { player?.seekTo(posMs) }
    fun setRepeatOn(on: Boolean) { player?.repeatMode = if (on) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF }
    fun setSpeed(speed: Float) {
        try {
            val pitch = player?.playbackParameters?.pitch ?: 1f
            player?.setPlaybackParameters(PlaybackParameters(speed, pitch))
        } catch (_: Throwable) { }
    }
    fun setVolume(vol: Float) { player?.volume = vol.coerceIn(0f, 1f) }

    // ---------------- wakelock & notification ----------------

    private fun acquireWakeLock() {
        try {
            if (wakeLock?.isHeld == true) return
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "com.streamplayer:service_wake")
            wakeLock?.setReferenceCounted(false)
            wakeLock?.acquire(10 * 60 * 1000L)
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to acquire wakelock: ${t.message}")
        }
    }

    private fun releaseWakeLockIfHeld() {
        try {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        } catch (_: Throwable) { }
        wakeLock = null
    }

    private fun buildNotification(uri: String?): Notification {
        val title = "Playing audio"
        val text = uri ?: "StreamPlayer"
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(title)
            .setContentText(text)
            .setSmallIcon(R.drawable.ic_music_placeholder)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)

        // Add simple pause action if player exists
        val pauseIntent = Intent(this, MediaPlaybackService::class.java).apply { action = ACTION_STOP_FOREGROUND }
        val pPause = PendingIntent.getService(this, 0, pauseIntent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        builder.addAction(R.drawable.ic_pause, "Stop", pPause)

        return builder.build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            val chan = NotificationChannel(CHANNEL_ID, "Playback", NotificationManager.IMPORTANCE_LOW)
            chan.description = "Playback is active"
            nm.createNotificationChannel(chan)
        }
    }
}
