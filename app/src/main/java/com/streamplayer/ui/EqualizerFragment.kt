package com.streamplayer.ui

import android.media.audiofx.Equalizer
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import androidx.fragment.app.Fragment
import com.streamplayer.databinding.FragmentEqualizerBinding

class EqualizerFragment : Fragment() {

    private lateinit var binding: FragmentEqualizerBinding
    private var equalizer: Equalizer? = null

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        binding = FragmentEqualizerBinding.inflate(inflater, container, false)
        setupEqualizerUI()
        return binding.root
    }

    private fun setupEqualizerUI() {
        // Attach to the global audio session (0 = output mix)
        equalizer = Equalizer(0, 0)
        equalizer?.enabled = true

        val bands = equalizer?.numberOfBands ?: 0
        val range = equalizer?.bandLevelRange ?: shortArrayOf(0, 0)
        val minLevel = range[0]
        val maxLevel = range[1]

        val container = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(16, 16, 16, 16)
        }

        for (i in 0 until bands) {
            val freqHz = equalizer?.getCenterFreq(i.toShort())?.div(1000) ?: 0
            val label = TextView(requireContext()).apply {
                text = "${freqHz} Hz"
                textSize = 16f
            }

            val seekBar = SeekBar(requireContext()).apply {
                max = maxLevel - minLevel
                progress = (equalizer?.getBandLevel(i.toShort()) ?: 0) - minLevel
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                        if (fromUser) {
                            equalizer?.setBandLevel(i.toShort(), (progress + minLevel).toShort())
                        }
                    }
                    override fun onStartTrackingTouch(sb: SeekBar?) {}
                    override fun onStopTrackingTouch(sb: SeekBar?) {}
                })
            }

            container.addView(label)
            container.addView(seekBar)
        }

        binding.equalizerContainer.addView(container)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        equalizer?.release()
    }
}
