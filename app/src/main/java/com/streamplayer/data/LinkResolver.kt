package com.streamplayer.data

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

object LinkResolver {

    private val client = OkHttpClient()

    suspend fun resolveVideoLink(inputUrl: String): String? = withContext(Dispatchers.IO) {
        try {
            val apiKey = FirebaseConfigManager.getRapidApiKey()
            val apiHost = FirebaseConfigManager.getRapidApiHost()

            if (apiKey.isEmpty() || apiHost.isEmpty()) {
                Log.e("LinkResolver", "Missing API configuration from Firebase Remote Config")
                return@withContext null
            }

            val request = Request.Builder()
                .url("https://$apiHost/extract?url=${inputUrl}")
                .get()
                .addHeader("x-rapidapi-key", apiKey)
                .addHeader("x-rapidapi-host", apiHost)
                .build()

            val response = client.newCall(request).execute()
            val body = response.body?.string() ?: return@withContext null
            val json = JSONObject(body)

            // Example API response: { "url": "https://cdn.server/video.mp4" }
            json.optString("url", null)
        } catch (e: Exception) {
            Log.e("LinkResolver", "Failed to resolve: ${e.message}")
            null
        }
    }
}
