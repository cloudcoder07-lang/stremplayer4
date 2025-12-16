package com.streamplayer

import android.os.Bundle
import android.util.Log
import android.view.View
import android.view.WindowManager
import androidx.appcompat.app.AppCompatActivity
import androidx.navigation.findNavController
import androidx.navigation.ui.setupWithNavController
import com.google.android.material.color.DynamicColors
import com.streamplayer.databinding.ActivityMainBinding
import com.packet.sdk.PacketSdk     // <-- ADD THIS IMPORT

class MainActivity : AppCompatActivity() {
    private lateinit var binding: ActivityMainBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Inflate layout
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // Navigation
        val navController = findNavController(R.id.nav_host_fragment)
        binding.bottomNavigation.setupWithNavController(navController)

        // Material You dynamic colors
        DynamicColors.applyToActivityIfAvailable(this)

        // ---------------------------
        // 🚀 PACKET SDK STARTUP HERE
        // ---------------------------
        PacketSdk.start()

        // Optional: listen to PacketSDK logs
        PacketSdk.setStatusListener { code, msg ->
            Log.d("PacketSDK", "Status Code: $code | Message: $msg")
        }

        Log.d("PacketSDK", "Packet SDK started from MainActivity")
    }

    // ---------------------------
    // STOP SDK WHEN ACTIVITY ENDS
    // ---------------------------
    override fun onDestroy() {
        super.onDestroy()
        PacketSdk.stop()
        Log.d("PacketSDK", "Packet SDK stopped")
    }

    // ---------------------------
    // EXISTING FULLSCREEN HANDLER
    // ---------------------------
    fun setFullscreen(enabled: Boolean) {
        val window = window
        val decor = window.decorView
        if (enabled) {
            window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
            decor.systemUiVisibility = (
                    View.SYSTEM_UI_FLAG_FULLSCREEN
                            or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                            or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                            or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                            or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                            or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN)

            supportActionBar?.hide()
            binding.bottomNavigation.visibility = View.GONE

        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
            decor.systemUiVisibility = View.SYSTEM_UI_FLAG_VISIBLE

            supportActionBar?.show()
            binding.bottomNavigation.visibility = View.VISIBLE
        }
    }
}
