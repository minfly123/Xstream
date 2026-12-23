package com.piizx.xstream

import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem as ExoMediaItem
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

private const val API_BASE = "https://xstream-api-gilt.vercel.app"
private const val USER_AGENT = "Mozilla/5.0 (Linux; Android 10) AppleWebKit/537.36 Chrome/131.0.0.0 Mobile Safari/537.36"
private val Ink = Color(0xFF090A10)
private val Panel = Color(0xFF151722)
private val Muted = Color(0xFF9699AA)
private val Violet = Color(0xFF8B5CF6)
private val Cyan = Color(0xFF43D9D2)

data class CatalogItem(val id: String, val type: String, val title: String, val cover: String, val author: String, val duration: String)
data class EpisodeItem(val id: String, val title: String, val cover: String)
data class PlayRequest(val id: String, val type: String, val title: String)
data class StreamInfo(val videoUrl: String, val audioUrl: String?)

private suspend fun apiGet(path: String): JSONObject = withContext(Dispatchers.IO) {
    val connection = (URL(API_BASE + path).openConnection() as HttpURLConnection).apply {
        requestMethod = "GET"
        connectTimeout = 15000
        readTimeout = 20000
        setRequestProperty("Accept", "application/json")
        setRequestProperty("User-Agent", USER_AGENT)
    }
    try {
        val status = connection.responseCode
        val body = (if (status in 200..299) connection.inputStream else connection.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
        val json = JSONObject(body.ifBlank { "{}" })
        if (status !in 200..299 || !json.optBoolean("ok", false)) {
            throw IllegalStateException(json.optString("detail").ifBlank { json.optString("error").ifBlank { "Server returned HTTP $status" } })
        }
        json
    } finally { connection.disconnect() }
}

private fun JSONObject.safeString(key: String): String = optString(key).takeIf { it.isNotBlank() && it != "null" } ?: ""

private suspend fun fetchHome(): List<CatalogItem> {
    val array = apiGet("/api/home?page=1&size=24").optJSONArray("cards") ?: return emptyList()
    return buildList {
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val id = obj.safeString("id")
            val title = obj.safeString("title")
            if (id.isBlank() || title.isBlank()) continue
            val kind = (obj.safeString("media_type") + " " + obj.safeString("type") + " " + obj.safeString("card_type")).lowercase()
            add(CatalogItem(id, if (kind.contains("ogv") || kind.contains("season")) "ogv" else "ugc", title, obj.safeString("cover"), obj.safeString("author"), obj.safeString("duration")))
        }
    }
}

private suspend fun searchCatalog(query: String): List<CatalogItem> {
    val array = apiGet("/api/search?q=${Uri.encode(query)}&page=1&size=24").optJSONArray("items") ?: return emptyList()
    return buildList {
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val id = obj.safeString("id")
            val title = obj.safeString("title")
            if (id.isNotBlank() && title.isNotBlank()) add(CatalogItem(id, obj.safeString("type").ifBlank { "ugc" }, title, obj.safeString("cover"), obj.safeString("author"), obj.safeString("duration")))
        }
    }
}

private suspend fun fetchEpisodes(seasonId: String): List<EpisodeItem> {
    val array = apiGet("/api/episodes?id=${Uri.encode(seasonId)}").optJSONArray("episodes") ?: return emptyList()
    return buildList {
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val id = obj.safeString("episode_id")
            if (id.isNotBlank()) add(EpisodeItem(id, obj.safeString("title").ifBlank { "Episode ${i + 1}" }, obj.safeString("cover")))
        }
    }
}

private suspend fun fetchStream(request: PlayRequest): StreamInfo {
    val json = apiGet("/api/playurl?id=${Uri.encode(request.id)}&type=${request.type}&quality=64")
    val videos = json.optJSONArray("videos") ?: throw IllegalStateException("Stream video tidak tersedia.")
    val video = (0 until videos.length()).mapNotNull { videos.optJSONObject(it) }.firstOrNull { it.safeString("url").isNotBlank() }
        ?: throw IllegalStateException("Bstation tidak mengirim URL video untuk judul ini.")
    val audios = json.optJSONArray("audios")
    val audio = audios?.let { list -> (0 until list.length()).mapNotNull { list.optJSONObject(it) }.firstOrNull { it.safeString("url").isNotBlank() }?.safeString("url") }
    return StreamInfo(video.safeString("url"), audio)
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { XstreamApp() }
    }
}

@Composable
fun XstreamApp() {
    val scope = rememberCoroutineScope()
    var selectedTab by remember { mutableStateOf("Home") }
    var query by remember { mutableStateOf("") }
    var catalog by remember { mutableStateOf<List<CatalogItem>>(emptyList()) }
    var selected by remember { mutableStateOf<CatalogItem?>(null) }
    var playRequest by remember { mutableStateOf<PlayRequest?>(null) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var searching by remember { mutableStateOf(false) }

    suspend fun loadHome() {
        loading = true; error = null
        try { catalog = fetchHome() } catch (e: Exception) { error = e.message ?: "Tidak dapat memuat katalog." }
        finally { loading = false }
    }
    suspend fun runSearch() {
        if (query.isBlank()) { searching = false; loadHome(); return }
        loading = true; searching = true; error = null
        try { catalog = searchCatalog(query.trim()) } catch (e: Exception) { error = e.message ?: "Pencarian gagal." }
        finally { loading = false }
    }
    LaunchedEffect(Unit) { loadHome() }

    MaterialTheme(colorScheme = darkColorScheme(background = Ink, surface = Panel, primary = Violet, secondary = Cyan)) {
        Surface(Modifier.fillMaxSize(), color = Ink) {
            when {
                playRequest != null -> PlayerScreen(playRequest!!, onBack = { playRequest = null })
                selected != null -> DetailScreen(selected!!, onBack = { selected = null },
                    onPlay = { playRequest = PlayRequest(selected!!.id, selected!!.type, selected!!.title) },
                    onPlayEpisode = { ep -> playRequest = PlayRequest(ep.id, "ogv", "${selected!!.title} · ${ep.title}") })
                selectedTab == "Settings" -> AboutScreen { selectedTab = "Home" }
                else -> Column(Modifier.fillMaxSize()) {
                    LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 18.dp)) {
                        item {
                            Row(Modifier.fillMaxWidth().padding(start = 22.dp, end = 22.dp, top = 22.dp, bottom = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text("XSTREAM", color = Color.White, fontSize = 25.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp)
                                    Text("YOUR NEXT WATCH STARTS HERE", color = Muted, fontSize = 9.sp, letterSpacing = 1.5.sp)
                                }
                                Box(Modifier.size(40.dp).clip(CircleShape).background(Panel), contentAlignment = Alignment.Center) { Text("X", color = Cyan, fontWeight = FontWeight.Bold, fontSize = 20.sp) }
                            }
                        }
                        item {
                            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp).clip(RoundedCornerShape(16.dp)).background(Panel).padding(start = 14.dp, end = 6.dp, top = 5.dp, bottom = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.Search, null, tint = Muted)
                                TextField(value = query, onValueChange = { query = it }, modifier = Modifier.weight(1f),
                                    placeholder = { Text("Search Bstation titles...", color = Muted, fontSize = 14.sp) }, singleLine = true,
                                    colors = TextFieldDefaults.colors(focusedTextColor = Color.White, unfocusedTextColor = Color.White,
                                        focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
                                        focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent, cursorColor = Cyan))
                                IconButton(onClick = { scope.launch { runSearch() } }) { Icon(Icons.Default.Search, "Search", tint = Cyan) }
                            }
                            Spacer(Modifier.height(22.dp))
                        }
                        item {
                            Column(Modifier.padding(horizontal = 20.dp)) {
                                Text("FROM BSTATION", color = Cyan, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                                Spacer(Modifier.height(10.dp))
                                Box(Modifier.fillMaxWidth().height(164.dp).clip(RoundedCornerShape(22.dp)).background(Brush.linearGradient(listOf(Color(0xFF222B50), Color(0xFF673B9D), Color(0xFF10131F))))) {
                                    Column(Modifier.align(Alignment.BottomStart).padding(20.dp)) {
                                        Text("REAL CATALOGUE", color = Cyan, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
                                        Text("Find your next\nfavourite story.", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.ExtraBold, lineHeight = 29.sp)
                                    }
                                    Text("✦", Modifier.align(Alignment.TopEnd).padding(20.dp), color = Color.White.copy(alpha = .35f), fontSize = 44.sp)
                                }
                            }
                            Spacer(Modifier.height(24.dp))
                        }
                        item {
                            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(if (searching) "Search results" else "Recommended for you", color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                                Spacer(Modifier.weight(1f))
                                if (searching) Text("CLEAR", color = Cyan, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                                    modifier = Modifier.clickable { query = ""; searching = false; scope.launch { loadHome() } })
                                else IconButton(onClick = { scope.launch { loadHome() } }) { Icon(Icons.Default.Refresh, "Refresh", tint = Cyan) }
                            }
                            Spacer(Modifier.height(10.dp))
                        }
                        if (loading) item { Box(Modifier.fillMaxWidth().padding(35.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Cyan) } }
                        if (!loading && error != null) item {
                            Column(Modifier.fillMaxWidth().padding(22.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(error.orEmpty(), color = Color(0xFFFF9292), fontSize = 12.sp)
                                TextButton(onClick = { scope.launch { if (searching) runSearch() else loadHome() } }) { Text("Try again", color = Cyan) }
                            }
                        }
                        if (!loading && error == null && catalog.isEmpty()) item { Text("Belum ada judul yang bisa ditampilkan.", color = Muted, modifier = Modifier.padding(24.dp)) }
                        items(catalog, key = { "${it.type}-${it.id}" }) { item -> MediaRow(item) { selected = item } }
                    }
                    NavigationBar(containerColor = Color(0xFF10121B), contentColor = Color.White) {
                        listOf("Home", "Discover", "Watchlist", "Settings").forEach { tab ->
                            NavigationBarItem(selected = selectedTab == tab, onClick = {
                                selectedTab = tab
                                if (tab == "Home") { query = ""; searching = false; scope.launch { loadHome() } }
                            }, icon = {
                                Icon(when (tab) { "Home" -> Icons.Default.Home; "Discover" -> Icons.Default.Search; "Watchlist" -> Icons.Default.BookmarkBorder; else -> Icons.Default.Settings }, contentDescription = tab)
                            }, label = { Text(tab, fontSize = 10.sp) },
                                colors = NavigationBarItemDefaults.colors(selectedIconColor = Cyan, selectedTextColor = Cyan, indicatorColor = Violet.copy(alpha = .2f), unselectedIconColor = Muted, unselectedTextColor = Muted))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MediaRow(item: CatalogItem, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 7.dp).clip(RoundedCornerShape(16.dp)).background(Panel).clickable(onClick = onClick).padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
        if (item.cover.isNotBlank()) AsyncImage(model = item.cover, contentDescription = item.title, modifier = Modifier.width(104.dp).height(116.dp).clip(RoundedCornerShape(12.dp)))
        else Box(Modifier.width(104.dp).height(116.dp).clip(RoundedCornerShape(12.dp)).background(Brush.linearGradient(listOf(Violet, Color(0xFF263A64)))), contentAlignment = Alignment.Center) { Text("X", color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Black) }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(if (item.type == "ogv") "SERIES" else "VIDEO", color = Cyan, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
            Spacer(Modifier.height(5.dp))
            Text(item.title, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 2)
            if (item.author.isNotBlank()) Text(item.author, color = Muted, fontSize = 11.sp, modifier = Modifier.padding(top = 5.dp), maxLines = 1)
            if (item.duration.isNotBlank()) Text(item.duration, color = Muted, fontSize = 10.sp, modifier = Modifier.padding(top = 4.dp))
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) { Icon(Icons.Default.PlayArrow, null, tint = Violet, modifier = Modifier.size(16.dp)); Text("View details", color = Violet, fontSize = 11.sp, fontWeight = FontWeight.SemiBold) }
        }
    }
}

@Composable
private fun DetailScreen(item: CatalogItem, onBack: () -> Unit, onPlay: () -> Unit, onPlayEpisode: (EpisodeItem) -> Unit) {
    var episodes by remember(item.id) { mutableStateOf<List<EpisodeItem>>(emptyList()) }
    var loading by remember(item.id) { mutableStateOf(item.type == "ogv") }
    var error by remember(item.id) { mutableStateOf<String?>(null) }
    LaunchedEffect(item.id, item.type) {
        if (item.type == "ogv") {
            try { episodes = fetchEpisodes(item.id); if (episodes.isEmpty()) error = "Daftar episode belum tersedia." }
            catch (e: Exception) { error = e.message ?: "Gagal memuat episode." }
            finally { loading = false }
        }
    }
    Column(Modifier.fillMaxSize().background(Ink)) {
        Box(Modifier.fillMaxWidth().height(245.dp)) {
            if (item.cover.isNotBlank()) AsyncImage(item.cover, item.title, Modifier.fillMaxSize())
            else Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Violet, Color(0xFF172D3A)))))
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Ink.copy(alpha = .96f)))))
            IconButton(onClick = onBack, modifier = Modifier.align(Alignment.TopStart).padding(8.dp)) { Icon(Icons.Default.ArrowBack, "Back", tint = Color.White) }
            Text(if (item.type == "ogv") "SERIES" else "VIDEO", Modifier.align(Alignment.BottomStart).padding(22.dp), color = Cyan, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(22.dp)) {
            item {
                Text(item.title, color = Color.White, fontSize = 25.sp, fontWeight = FontWeight.ExtraBold)
                if (item.author.isNotBlank()) Text(item.author, color = Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
                Spacer(Modifier.height(18.dp))
                if (item.type != "ogv") Button(onClick = onPlay, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Violet), shape = RoundedCornerShape(14.dp)) {
                    Icon(Icons.Default.PlayArrow, null); Spacer(Modifier.width(8.dp)); Text("PLAY NOW", fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                } else { Text("EPISODES", color = Cyan, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.8.sp); Spacer(Modifier.height(12.dp)) }
            }
            if (item.type == "ogv") {
                if (loading) item { Box(Modifier.fillMaxWidth().padding(20.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Cyan) } }
                if (error != null) item { Text(error.orEmpty(), color = Color(0xFFFF9292), fontSize = 12.sp) }
                items(episodes, key = { it.id }) { ep ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp).clip(RoundedCornerShape(13.dp)).background(Panel).clickable { onPlayEpisode(ep) }.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (ep.cover.isNotBlank()) AsyncImage(ep.cover, ep.title, Modifier.size(width = 92.dp, height = 62.dp).clip(RoundedCornerShape(9.dp)))
                        else Box(Modifier.size(width = 92.dp, height = 62.dp).background(Violet, RoundedCornerShape(9.dp)), contentAlignment = Alignment.Center) { Icon(Icons.Default.PlayArrow, null, tint = Color.White) }
                        Spacer(Modifier.width(12.dp)); Text(ep.title, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f)); Icon(Icons.Default.PlayArrow, null, tint = Cyan)
                    }
                }
            }
        }
    }
}

@Composable
private fun PlayerScreen(request: PlayRequest, onBack: () -> Unit) {
    var stream by remember(request) { mutableStateOf<StreamInfo?>(null) }
    var loading by remember(request) { mutableStateOf(true) }
    var error by remember(request) { mutableStateOf<String?>(null) }
    LaunchedEffect(request) {
        try { stream = fetchStream(request) } catch (e: Exception) { error = e.message ?: "Tidak dapat mengambil stream." }
        finally { loading = false }
    }
    Column(Modifier.fillMaxSize().background(Ink)) {
        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, "Back", tint = Color.White) }
            Text("XSTREAM PLAYER", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
        }
        Text(request.title, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp))
        when {
            loading -> Box(Modifier.fillMaxWidth().height(230.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Cyan) }
            error != null -> Column(Modifier.fillMaxWidth().padding(22.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Tidak dapat memutar video", color = Color.White, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp)); Text(error.orEmpty(), color = Color(0xFFFF9292), fontSize = 12.sp)
            }
            stream != null -> PlayerSurface(stream!!)
        }
    }
}

@Composable
private fun PlayerSurface(stream: StreamInfo) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val exoPlayer = remember(stream) {
        val dataSourceFactory = DefaultHttpDataSource.Factory().setUserAgent(USER_AGENT)
            .setDefaultRequestProperties(mapOf("Referer" to "https://www.bilibili.tv/", "Origin" to "https://www.bilibili.tv"))
            .setConnectTimeoutMs(15000).setReadTimeoutMs(20000)
        val mediaFactory = DefaultMediaSourceFactory(dataSourceFactory)
        ExoPlayer.Builder(context).build().apply {
            val video = mediaFactory.createMediaSource(ExoMediaItem.fromUri(stream.videoUrl))
            val source = if (!stream.audioUrl.isNullOrBlank()) {
                MergingMediaSource(video, mediaFactory.createMediaSource(ExoMediaItem.fromUri(stream.audioUrl)))
            } else video
            setMediaSource(source); prepare(); playWhenReady = true
        }
    }
    DisposableEffect(exoPlayer) { onDispose { exoPlayer.release() } }
    AndroidView(factory = { ctx -> PlayerView(ctx).apply { this.player = exoPlayer; useController = true; setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING) } },
        update = { it.player = exoPlayer }, modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(Color.Black))
}

@Composable
private fun AboutScreen(onBack: () -> Unit) {
    Column(Modifier.fillMaxSize().background(Ink).padding(22.dp), verticalArrangement = Arrangement.spacedBy(17.dp)) {
        Text("‹  BACK", color = Cyan, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.clickable { onBack() })
        Spacer(Modifier.height(8.dp))
        Box(Modifier.size(76.dp).clip(RoundedCornerShape(22.dp)).background(Brush.linearGradient(listOf(Violet, Cyan))), contentAlignment = Alignment.Center) { Text("X", color = Color.White, fontSize = 38.sp, fontWeight = FontWeight.Black) }
        Text("XSTREAM", color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp)
        Text("Your next watch starts here.", color = Muted, fontSize = 14.sp)
        Text("ABOUT THE APP", color = Cyan, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.8.sp)
        Text("Xstream brings catalogue discovery and playback into one clean experience. Content availability depends on the source and its access permissions.", color = Color.White, fontSize = 14.sp, lineHeight = 21.sp)
        AboutInfoRow("Developer", "PiiZx"); AboutInfoRow("Application", "Xstream"); AboutInfoRow("Version", "1.1.0"); AboutInfoRow("Package", "com.piizx.xstream")
        Spacer(Modifier.weight(1f)); Text("© 2026 PiiZx", color = Muted, fontSize = 11.sp)
    }
}

@Composable
private fun AboutInfoRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(13.dp)).background(Panel).padding(15.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = Muted, fontSize = 12.sp, modifier = Modifier.weight(1f))
        Text(value, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}
