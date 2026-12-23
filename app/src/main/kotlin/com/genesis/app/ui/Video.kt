package com.genesis.app.ui

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.webkit.WebChromeClient
import android.webkit.WebView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.genesis.extensions.YouTube
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Small cache so a video's picture is fetched once while the app runs. */
private val thumbs = java.util.concurrent.ConcurrentHashMap<String, ImageBitmap>()

/**
 * A YouTube video inside the chat: its picture with a play button; a tap plays it right here,
 * and «افتح في يوتيوب» opens the YouTube app.
 */
@Composable
internal fun VideoCard(id: String) {
    val context = LocalContext.current
    var playing by remember(id) { mutableStateOf(false) }
    var thumb by remember(id) { mutableStateOf(thumbs[id]) }
    LaunchedEffect(id) {
        if (thumb == null) thumb = withContext(Dispatchers.IO) {
            runCatching {
                val c = java.net.URL(YouTube.thumbnail(id)).openConnection() as java.net.HttpURLConnection
                c.connectTimeout = 10_000; c.readTimeout = 10_000
                c.inputStream.use { BitmapFactory.decodeStream(it) }?.asImageBitmap()?.also { thumbs[id] = it }.also { c.disconnect() }
            }.getOrNull()
        }
    }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Calm.Surface)
            .border(1.dp, Calm.Border.copy(alpha = 0.7f), RoundedCornerShape(16.dp)),
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(Color.Black), contentAlignment = Alignment.Center) {
            if (playing) {
                YouTubePlayer(id)
            } else {
                thumb?.let { Image(it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
                Box(
                    Modifier.size(58.dp).clip(CircleShape).background(Color(0xE6FF0033)).clickable { playing = true }
                        .semantics { contentDescription = "شغّل الفيديو هنا" },
                    contentAlignment = Alignment.Center,
                ) { Text("▶", color = Color.White, fontSize = 24.sp) }
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("يوتيوب", color = Calm.Muted, fontSize = 12.sp)
            Spacer(Modifier.weight(1f))
            Text(
                "افتح في يوتيوب", color = Calm.Accent, fontSize = 13.sp, fontWeight = FontWeight.Medium,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable {
                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://youtu.be/$id")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                }.padding(horizontal = 8.dp, vertical = 6.dp),
            )
            Spacer(Modifier.width(2.dp))
        }
    }
}

/** YouTube's own embedded player in a small web view (YouTube shows its usual player and ads). */
@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun YouTubePlayer(id: String) {
    val context = LocalContext.current
    val web = remember(id) {
        WebView(context).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.mediaPlaybackRequiresUserGesture = false
            webChromeClient = WebChromeClient()
            setBackgroundColor(android.graphics.Color.BLACK)
            val origin = "https://${context.packageName}"
            // The player needs a page around it with a real origin, else YouTube refuses it (error 153).
            val html = """<!doctype html><html><head><meta name="viewport" content="width=device-width,initial-scale=1">
                |<style>html,body{margin:0;height:100%;background:#000}iframe{border:0;width:100%;height:100%}</style></head>
                |<body><iframe src="https://www.youtube.com/embed/$id?autoplay=1&playsinline=1&rel=0&origin=$origin"
                |allow="autoplay; encrypted-media; picture-in-picture" referrerpolicy="strict-origin-when-cross-origin" allowfullscreen></iframe></body></html>""".trimMargin()
            loadDataWithBaseURL(origin, html, "text/html", "utf-8", null)
        }
    }
    DisposableEffect(web) { onDispose { runCatching { web.stopLoading(); web.destroy() } } }
    AndroidView(factory = { web }, modifier = Modifier.fillMaxSize())
}
