package com.streamplayer

import android.app.Application
import android.util.Log
import com.google.firebase.ktx.Firebase
import com.google.firebase.remoteconfig.ktx.remoteConfig
import com.google.firebase.remoteconfig.ktx.remoteConfigSettings

class App : Application() {
    override fun onCreate() {
        super.onCreate()

        val remoteConfig = Firebase.remoteConfig

        // Set minimum fetch interval (e.g., 1 hour for production)
        val configSettings = remoteConfigSettings {
            minimumFetchIntervalInSeconds = 3600
        }
        remoteConfig.setConfigSettingsAsync(configSettings)

        // Provide fallback defaults in case Firebase can’t load
        remoteConfig.setDefaultsAsync(
            mapOf("rapidapi_key" to "DEFAULT_KEY_PLACEHOLDER")
        )

        // 🚀 Fetch and activate new config values from Firebase
        remoteConfig.fetchAndActivate()
            .addOnCompleteListener { task ->
                if (task.isSuccessful) {
                    val updated = task.result
                    Log.d("StreamPlayer", "✅ RemoteConfig fetched. Updated: $updated")
                    val rapidKey = remoteConfig.getString("rapidapi_key")
                    Log.d("StreamPlayer", "🔑 RapidAPI key loaded: ${rapidKey.take(6)}******")
                } else {
                    Log.e("StreamPlayer", "⚠️ RemoteConfig fetch failed", task.exception)
                }
            }
    }
}
