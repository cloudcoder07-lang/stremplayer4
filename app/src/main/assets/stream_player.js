const video = document.getElementById("videoPlayer");
const streamInput = document.getElementById("streamUrl");
const parsingOverlay = document.getElementById("parsingOverlay");

function showParsingOverlay(show) {
  parsingOverlay.style.display = show ? "flex" : "none";
}

function clearUrl() {
  streamInput.value = "";
}

function playStream() {
  let url = streamInput.value.trim();
  if (!url) {
    alert("Please enter a stream URL");
    return;
  }

  console.log("[StreamPlayer DEBUG] Play button pressed with URL:", url);

  // Check if direct video file
  if (url.match(/\.(mp4|m3u8)$/i)) {
    setVideoSource(url);
    return;
  }

  // Otherwise, try SaveTube mirrors
  parseViaSaveTube(url);
}

// === Stream Player JS (fixed for ssyoutube.online) ===

@JavascriptInterface
fun parseSocialLink(url: String) {
    CoroutineScope(Dispatchers.IO).launch {
        val platform = when {
            "tiktok" in url -> "tiktok"
            "twitter" in url || "x.com" in url -> "twitter"
            "facebook" in url || "fb.watch" in url -> "facebook"
            "instagram" in url -> "instagram"
            else -> "youtube"
        }

        val apiUrl = "https://ssyoutube.online/api/$platform?url=${URLEncoder.encode(url, "UTF-8")}"
        try {
            val request = Request.Builder().url(apiUrl).build()
            val response = client.newCall(request).execute()
            val body = response.body?.string() ?: "{}"
            val json = JSONObject(body)
            val videoUrl = json.optString("url")
                .ifEmpty { json.optJSONObject("data")?.optString("url") ?: "" }

            withContext(Dispatchers.Main) {
                if (videoUrl.isNotEmpty()) {
                    binding.webView.evaluateJavascript("setVideoSource('$videoUrl');", null)
                } else {
                    binding.webView.evaluateJavascript("alert('❌ No playable link found.');", null)
                }
            }
        } catch (e: Exception) {
            withContext(Dispatchers.Main) {
                binding.webView.evaluateJavascript("alert('❌ Error: ${e.message}');", null)
            }
        }
    }
}


function setVideoSource(url) {
  showParsingOverlay(false);
  console.log("[StreamPlayer DEBUG] Loading stream:", url);

  if (url.endsWith(".m3u8") && Hls.isSupported()) {
    const hls = new Hls();
    hls.loadSource(url);
    hls.attachMedia(video);
  } else {
    video.src = url;
  }
  video.play().catch(err => {
    console.error("[StreamPlayer DEBUG] Playback error:", err);
    alert("Could not start playback — see console for details.");
  });
}

// --- Volume + Playlist (unchanged) ---
function toggleMute() {
  video.muted = !video.muted;
  document.getElementById("muteBtn").textContent = video.muted ? "🔇" : "🔊";
}

function setVolume(v) { video.volume = v; }

function openAddModal() {
  document.getElementById("addModal").style.display = "flex";
}

function closeAddModal() {
  document.getElementById("addModal").style.display = "none";
}

function saveNewLink() {
  const newUrl = document.getElementById("newLinkInput").value.trim();
  if (newUrl) {
    addToPlaylist(newUrl);
    closeAddModal();
  }
}

function addToPlaylist(url) {
  const list = document.getElementById("playlistItems");
  const item = document.createElement("div");
  item.className = "playlist-item";
  item.innerHTML = `<span>${url}</span><button class="remove-btn" onclick="this.parentElement.remove()">✖</button>`;
  list.appendChild(item);
}

function clearPlaylist() {
  document.getElementById("playlistItems").innerHTML = "";
}
