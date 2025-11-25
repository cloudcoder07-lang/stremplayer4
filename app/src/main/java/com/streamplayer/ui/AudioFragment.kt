package com.streamplayer.ui

import android.Manifest
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.ListView
import androidx.core.app.ActivityCompat
import androidx.fragment.app.Fragment
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import com.karumi.dexter.Dexter
import com.karumi.dexter.PermissionToken
import com.karumi.dexter.listener.PermissionDeniedResponse
import com.karumi.dexter.listener.PermissionGrantedResponse
import com.karumi.dexter.listener.single.PermissionListener
import com.streamplayer.databinding.FragmentAudioBinding

class AudioFragment : Fragment() {
    private lateinit var binding: FragmentAudioBinding
    private var player: ExoPlayer? = null
    private val audioList = mutableListOf<Pair<String, String>>() // title, path

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        binding = FragmentAudioBinding.inflate(inflater, container, false)

        Dexter.withContext(requireContext())
            .withPermission(Manifest.permission.READ_MEDIA_AUDIO)
            .withListener(object : PermissionListener {
                override fun onPermissionGranted(response: PermissionGrantedResponse) {
                    loadAudioFiles()
                }
                override fun onPermissionDenied(response: PermissionDeniedResponse) {}
                override fun onPermissionRationaleShouldBeShown(p0: com.karumi.dexter.listener.PermissionRequest?, token: PermissionToken?) {
                    token?.continuePermissionRequest()
                }
            }).check()

        return binding.root
    }

    private fun loadAudioFiles() {
        val projection = arrayOf(MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.DATA)
        val cursor: Cursor? = requireContext().contentResolver.query(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
            projection, null, null, MediaStore.Audio.Media.TITLE + " ASC"
        )

        cursor?.use {
            while (it.moveToNext()) {
                val title = it.getString(it.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE))
                val path = it.getString(it.getColumnIndexOrThrow(MediaStore.Audio.Media.DATA))
                audioList.add(title to path)
            }
        }

        if (audioList.isNotEmpty()) {
            val listView = ListView(requireContext())
            val adapter = ArrayAdapter(requireContext(), android.R.layout.simple_list_item_1, audioList.map { it.first })
            listView.adapter = adapter
            binding.audioPlayerView.removeAllViews()
            binding.audioPlayerView.addView(listView)

            listView.setOnItemClickListener { _, _, position, _ ->
                playAudio(audioList[position].second)
            }
        }
    }

    private fun playAudio(path: String) {
        player?.release()
        player = ExoPlayer.Builder(requireContext()).build()
        val uri = Uri.parse("file://$path")
        binding.audioPlayerView.removeAllViews()
        val playerView = androidx.media3.ui.PlayerView(requireContext())
        playerView.player = player
        binding.audioPlayerView.addView(playerView)
        player?.setMediaItem(MediaItem.fromUri(uri))
        player?.prepare()
        player?.playWhenReady = true
    }

    override fun onStop() {
        super.onStop()
        player?.release()
    }
}
