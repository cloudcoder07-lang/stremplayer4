package com.streamplayer.data

import android.util.Log
import com.google.firebase.remoteconfig.FirebaseRemoteConfig
import com.google.firebase.remoteconfig.FirebaseRemoteConfigSettings
import kotlinx.coroutines.tasks.await

object FirebaseConfigManager {
    private val remoteConfig = FirebaseRemoteConfig.getInstance()

    suspend fun init(): Boolean {
        val settings = FirebaseRemoteConfigSettings.Builder()
            .setMinimumFetchIntervalInSeconds(3600) // Fetch every hour
            .build()
        remoteConfig.setConfigSettingsAsync(settings)
        remoteConfig.setDefaultsAsync(
            mapOf(
                "rapidapi_key" to "",
                "rapidapi_host" to "social-video-downloader.p.rapidapi.com"
            )
        )
        return try {
            remoteConfig.fetchAndActivate().await()
        } catch (e: Exception) {
            Log.e("FirebaseConfig", "Remote Config fetch failed: ${e.message}")
            false
        }
    }

    fun getRapidApiKey(): String = remoteConfig.getString("rapidapi_key")
    fun getRapidApiHost(): String = remoteConfig.getString("rapidapi_host")
}
