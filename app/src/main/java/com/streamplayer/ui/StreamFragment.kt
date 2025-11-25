package com.streamplayer.ui

import android.annotation.SuppressLint
import android.os.Bundle
import android.util.Log
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.fragment.app.Fragment
import com.streamplayer.databinding.FragmentStreamBinding
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import android.widget.FrameLayout
import kotlinx.coroutines.*
import android.view.View
import android.view.LayoutInflater
import android.view.ViewGroup
import okhttp3.RequestBody
import okhttp3.MediaType.Companion.toMediaType



class StreamFragment : Fragment() {

    private var _binding: FragmentStreamBinding? = null
    private val binding get() = _binding!!
    private var customView: View? = null
    private var customViewCallback: WebChromeClient.CustomViewCallback? = null
    private val client = OkHttpClient()

    @SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentStreamBinding.inflate(inflater, container, false)
        val webView = binding.webView

        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
        }

        webView.addJavascriptInterface(JSBridge(webView), "AndroidBridge")
        webView.webViewClient = WebViewClient()
        webView.webChromeClient = object : WebChromeClient() {
            override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
                customView = view
                customViewCallback = callback
                val decor = requireActivity().window.decorView as FrameLayout
                decor.addView(
                    view,
                    FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                )
                hideSystemUi()
            }

            override fun onHideCustomView() {
                val decor = requireActivity().window.decorView as FrameLayout
                customView?.let { decor.removeView(it) }
                customView = null
                customViewCallback?.onCustomViewHidden()
                showSystemUi()
            }
        }

        webView.loadUrl("file:///android_asset/stream_player.html")
        return binding.root
    }

    // ---- Bridge between JS and Kotlin ----
    private inner class JSBridge(private val webView: WebView) {

        @JavascriptInterface
        fun parseSaveTubeLink(url: String) {
            CoroutineScope(Dispatchers.IO).launch {
                val playableUrl = fetchFromSaveTube(url)
                withContext(Dispatchers.Main) {
                    if (playableUrl != null) {
                        webView.evaluateJavascript("showParsingOverlay(false); setVideoSource('$playableUrl');", null)
                    } else {
                        webView.evaluateJavascript("showParsingOverlay(false); alert('Failed to parse video link.');", null)
                    }
                }
            }
        }

        private fun fetchFromSaveTube(url: String): String? {
            val mirrors = listOf(
                "https://api.savetube.io/api/convert",
                "https://ssyoutube.online/api/convert",
                "https://ytshorts.savetube.me/api/convert"
            )
            for (mirror in mirrors) {
                try {
                    val jsonBody = """{"url":"$url"}"""
                    val request = Request.Builder()
                        .url(mirror)
                        .post(RequestBody.create("application/json".toMediaType(), jsonBody))
                        .addHeader("Accept", "application/json")
                        .build()

                    client.newCall(request).execute().use { response ->
                        if (!response.isSuccessful) return@use
                        val body = response.body?.string() ?: return@use
                        val json = JSONObject(body)
                        val links = json.optJSONArray("links")
                        if (links != null && links.length() > 0) {
                            for (i in 0 until links.length()) {
                                val link = links.getJSONObject(i)
                                val type = link.optString("type")
                                val linkUrl = link.optString("url")
                                if (type.contains("mp4") || type.contains("video")) {
                                    return linkUrl
                                }
                            }
                            return links.getJSONObject(0).optString("url")
                        }
                    }
                } catch (e: Exception) {
                    e.printStackTrace()
                    continue
                }
            }
            return null
        }
    }



    // ---- UI control ----
    private fun hideSystemUi() {
        val window = requireActivity().window
        val decor = window.decorView
        decor.systemUiVisibility = (
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                        or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        or View.SYSTEM_UI_FLAG_FULLSCREEN
                        or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                        or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                )
    }

    private fun showSystemUi() {
        requireActivity().window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_VISIBLE
    }

    override fun onDestroyView() {
        _binding?.webView?.destroy()
        _binding = null
        super.onDestroyView()
    }
}
