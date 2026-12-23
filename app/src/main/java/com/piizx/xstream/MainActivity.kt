package com.piizx.xstream

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem as ExoMediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.datasource.DefaultDataSource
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
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

private const val API_BASE = "https://xstream-api-gilt.vercel.app"
private const val USER_AGENT = "Mozilla/5.0 (Linux; Android 10) AppleWebKit/537.36 Chrome/131.0.0.0 Mobile Safari/537.36"
private const val PREFS = "xstream_preferences"

private data class Palette(
    val background: Color, val surface: Color, val surfaceAlt: Color,
    val text: Color, val muted: Color, val border: Color,
    val accent: Color, val accent2: Color, val danger: Color
)

private val LightPalette = Palette(
    Color(0xFFF5F1E8), Color(0xFFFFFEFA), Color(0xFFEAE5D9),
    Color(0xFF171717), Color(0xFF66645E), Color(0xFF171717),
    Color(0xFFC8F169), Color(0xFFFF9EAA), Color(0xFFE45D58)
)
private val DarkPalette = Palette(
    Color(0xFF111111), Color(0xFF1D1D1D), Color(0xFF292929),
    Color(0xFFF7F4EA), Color(0xFFB9B6AC), Color(0xFFF7F4EA),
    Color(0xFFB9EF62), Color(0xFFFF9EAA), Color(0xFFFF7770)
)

data class CatalogItem(val id: String, val type: String, val title: String, val cover: String, val author: String, val duration: String)
data class EpisodeItem(val id: String, val title: String, val cover: String)
data class PlayRequest(val id: String, val type: String, val title: String)
data class StreamInfo(
    val videoUrl: String,
    val audioUrl: String?,
    val videoBackups: List<String> = emptyList(),
    val audioBackups: List<String> = emptyList()
)
data class DownloadedMedia(
    val id: String, val type: String, val title: String, val cover: String,
    val videoPath: String, val audioPath: String, val savedAt: Long
)

private suspend fun apiGet(path: String): JSONObject = withContext(Dispatchers.IO) {
    val connection = (URL(API_BASE + path).openConnection() as HttpURLConnection).apply {
        requestMethod = "GET"
        connectTimeout = 15000
        readTimeout = 25000
        setRequestProperty("Accept", "application/json")
        setRequestProperty("User-Agent", USER_AGENT)
    }
    try {
        val status = connection.responseCode
        val body = (if (status in 200..299) connection.inputStream else connection.errorStream)
            ?.bufferedReader()?.use { it.readText() }.orEmpty()
        val json = JSONObject(body.ifBlank { "{}" })
        if (status !in 200..299 || !json.optBoolean("ok", false)) {
            throw IllegalStateException(json.optString("detail").ifBlank {
                json.optString("error").ifBlank { "Server memberikan respons HTTP $status." }
            })
        }
        json
    } finally { connection.disconnect() }
}

private fun JSONObject.safeString(key: String): String =
    optString(key).takeIf { it.isNotBlank() && it != "null" } ?: ""

private fun friendlyPlaybackError(message: String?): String {
    val raw = message.orEmpty().trim()
    val code = Regex("(?:Bstation API\\s*)?(\\d{6,})").find(raw)?.groupValues?.getOrNull(1)
    return when {
        code != null ->
            "Bstation tidak memberikan sumber video (kode $code). Konten mungkin tidak tersedia, aksesnya dibatasi, atau data pemutar dari penyedia tidak cocok. Coba konten resmi lain yang tersedia."
        raw.contains("HTTP 403", ignoreCase = true) ->
            "Akses ke sumber video ditolak oleh penyedia. Coba konten resmi lain yang tersedia."
        raw.contains("HTTP 5", ignoreCase = true) || raw.contains("timeout", ignoreCase = true) ->
            "Server sedang bermasalah atau lambat. Periksa koneksi lalu coba lagi."
        raw.isBlank() -> "Sumber video tidak dapat dimuat. Coba lagi beberapa saat."
        else -> raw
    }
}

private suspend fun fetchHome(): List<CatalogItem> {
    val array = apiGet("/api/home?page=1&size=24").optJSONArray("cards") ?: return emptyList()
    return buildList {
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val id = obj.safeString("id")
            val title = obj.safeString("title")
            if (id.isBlank() || title.isBlank()) continue
            val kind = (obj.safeString("media_type") + " " + obj.safeString("type") + " " + obj.safeString("card_type")).lowercase()
            add(CatalogItem(id, if (kind.contains("ogv") || kind.contains("season")) "ogv" else "ugc",
                title, obj.safeString("cover"), obj.safeString("author"), obj.safeString("duration")))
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
            if (id.isNotBlank() && title.isNotBlank()) add(CatalogItem(
                id, obj.safeString("type").ifBlank { "ugc" }, title, obj.safeString("cover"),
                obj.safeString("author"), obj.safeString("duration")
            ))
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

private suspend fun fetchStream(request: PlayRequest, quality: Int): StreamInfo {
    val qualities = listOf(quality, 64, 32, 16).distinct()
    var lastError: Exception? = null
    for (candidateQuality in qualities) {
        try {
            val json = apiGet("/api/playurl?id=${Uri.encode(request.id)}&type=${request.type}&quality=$candidateQuality")
            val videos = json.optJSONArray("videos") ?: continue
            val video = (0 until videos.length()).mapNotNull { videos.optJSONObject(it) }
                .firstOrNull { it.safeString("url").isNotBlank() } ?: continue
            val audios = json.optJSONArray("audios")
            val audioObject = audios?.let { list ->
                (0 until list.length()).mapNotNull { list.optJSONObject(it) }
                    .firstOrNull { it.safeString("url").isNotBlank() }
            }
            val videoBackups = buildList {
                val backup = video.optJSONArray("backup_url")
                if (backup != null) for (i in 0 until backup.length()) {
                    backup.optString(i).takeIf { it.startsWith("http") }?.let { add(it) }
                }
                video.safeString("backup_url").takeIf { it.startsWith("http") }?.let(::add)
            }.distinct()
            val audioBackups = buildList {
                val backup = audioObject?.optJSONArray("backup_url")
                if (backup != null) for (i in 0 until backup.length()) {
                    backup.optString(i).takeIf { it.startsWith("http") }?.let(::add)
                }
                audioObject?.safeString("backup_url")?.takeIf { it.startsWith("http") }?.let(::add)
            }.distinct()
            return StreamInfo(
                video.safeString("url"),
                audioObject?.safeString("url")?.takeIf { it.isNotBlank() },
                videoBackups,
                audioBackups
            )
        } catch (e: Exception) {
            lastError = e
        }
    }
    throw lastError ?: IllegalStateException("Sumber video tidak tersedia pada kualitas yang diminta.")
}
private fun downloadDirectory(context: Context): File {
    val base = context.getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: context.filesDir
    return File(base, "Xstream").apply { mkdirs() }
}

private suspend fun downloadMedia(
    context: Context, request: PlayRequest, cover: String, quality: Int,
    onProgress: (String, Long, Long) -> Unit
): DownloadedMedia = withContext(Dispatchers.IO) {
    val stream = fetchStream(request, quality)
    val dir = downloadDirectory(context)
    val safeId = request.id.replace(Regex("[^A-Za-z0-9_-]"), "_")
    val key = "${request.type}_$safeId"
    val videoFile = File(dir, "$key.video.m4s")
    val audioFile = File(dir, "$key.audio.m4s")
    val metaFile = File(dir, "$key.json")
    val temporaryMeta = File(dir, "$key.json.part")
    videoFile.delete()
    audioFile.delete()
    metaFile.delete()
    try {
        var lastDownloadError: Exception? = null
        var downloaded = false
        for (attempt in 0..1) {
            try {
                val freshStream = if (attempt == 0) stream else fetchStream(request, quality)
                copyRemoteFile(listOf(freshStream.videoUrl) + freshStream.videoBackups, videoFile) { done, total ->
                    onProgress("Video", done, total)
                }
                if (!freshStream.audioUrl.isNullOrBlank()) {
                    copyRemoteFile(listOf(freshStream.audioUrl) + freshStream.audioBackups, audioFile) { done, total ->
                        onProgress("Audio", done, total)
                    }
                }
                downloaded = true
                break
            } catch (e: Exception) {
                lastDownloadError = e
                videoFile.delete()
                audioFile.delete()
                val msg = e.message.orEmpty()
                if (attempt == 0 && (msg.contains("HTTP 400") || msg.contains("HTTP 403") || msg.contains("expired", true))) continue
                throw e
            }
        }
        if (!downloaded) throw lastDownloadError ?: IllegalStateException("Unduhan tidak berhasil.")
        val result = DownloadedMedia(
            request.id, request.type, request.title, cover,
            videoFile.absolutePath,
            if (audioFile.exists()) audioFile.absolutePath else "",
            System.currentTimeMillis()
        )
        val meta = JSONObject().apply {
            put("id", result.id); put("type", result.type); put("title", result.title)
            put("cover", result.cover); put("videoPath", result.videoPath)
            put("audioPath", result.audioPath); put("savedAt", result.savedAt)
            put("videoBytes", videoFile.length()); put("audioBytes", audioFile.takeIf { it.exists() }?.length() ?: 0L)
        }
        temporaryMeta.writeText(meta.toString())
        if (!temporaryMeta.renameTo(metaFile)) {
            temporaryMeta.copyTo(metaFile, overwrite = true)
            temporaryMeta.delete()
        }
        result
    } catch (e: Exception) {
        videoFile.delete(); audioFile.delete(); metaFile.delete(); temporaryMeta.delete()
        throw e
    }
}

private fun copyRemoteFile(urls: List<String>, destination: File, onProgress: (Long, Long) -> Unit) {
    var lastError: Exception? = null
    for (remoteUrl in urls.distinct()) {
        val temporary = File(destination.parentFile, destination.name + ".part")
        temporary.delete()
        val connection = try {
            (URL(remoteUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 25000
                readTimeout = 180000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("Referer", "https://www.bilibili.tv/id/")
                setRequestProperty("Origin", "https://www.bilibili.tv")
                setRequestProperty("Accept", "*/*")
                setRequestProperty("Accept-Encoding", "identity")
                setRequestProperty("Accept-Language", "id-ID,id;q=0.9,en;q=0.8")
                setRequestProperty("Connection", "keep-alive")
            }
        } catch (e: Exception) {
            lastError = e
            continue
        }
        try {
            val code = connection.responseCode
            if (code !in 200..299) throw IllegalStateException("Sumber menolak unduhan (HTTP $code).")
            val contentType = connection.contentType.orEmpty().lowercase(Locale.ROOT)
            if (contentType.contains("text/html") || contentType.contains("application/json")) {
                throw IllegalStateException("Sumber mengirim halaman error, bukan data video.")
            }
            val expectedLength = connection.contentLengthLong
            connection.inputStream.use { input ->
                FileOutputStream(temporary).use { output ->
                    val buffer = ByteArray(128 * 1024)
                    var downloaded = 0L
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        if (count > 0) {
                            output.write(buffer, 0, count)
                            downloaded += count
                            onProgress(downloaded, expectedLength)
                        }
                    }
                    output.fd.sync()
                }
            }
            val actualLength = temporary.length()
            if (actualLength <= 0L) throw IllegalStateException("Berkas unduhan kosong.")
            if (expectedLength > 0L && actualLength != expectedLength) {
                throw IllegalStateException("Unduhan terputus: $actualLength dari $expectedLength byte.")
            }
            if (destination.exists()) destination.delete()
            if (!temporary.renameTo(destination)) {
                temporary.copyTo(destination, overwrite = true)
                temporary.delete()
            }
            return
        } catch (e: Exception) {
            lastError = e
            temporary.delete()
        } finally {
            connection.disconnect()
        }
    }
    throw lastError ?: IllegalStateException("Semua alamat unduhan gagal diakses.")
}
private suspend fun loadDownloads(context: Context): List<DownloadedMedia> = withContext(Dispatchers.IO) {
    downloadDirectory(context).listFiles { file -> file.extension == "json" }
        ?.mapNotNull { file ->
            runCatching {
                val json = JSONObject(file.readText())
                DownloadedMedia(
                    json.getString("id"), json.getString("type"), json.getString("title"),
                    json.optString("cover"), json.getString("videoPath"), json.optString("audioPath"),
                    json.optLong("savedAt")
                )
            }.getOrNull()
        }?.filter { File(it.videoPath).exists() }?.sortedByDescending { it.savedAt } ?: emptyList()
}

private suspend fun removeDownload(context: Context, media: DownloadedMedia) = withContext(Dispatchers.IO) {
    File(media.videoPath).delete()
    if (media.audioPath.isNotBlank()) File(media.audioPath).delete()
    val safeId = media.id.replace(Regex("[^A-Za-z0-9_-]"), "_")
    File(downloadDirectory(context), "${media.type}_$safeId.json").delete()
    Unit
}

private fun hasWifi(context: Context): Boolean {
    val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    val network = manager.activeNetwork ?: return false
    val capabilities = manager.getNetworkCapabilities(network) ?: return false
    return capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { XstreamApp() }
    }
}

@Composable
fun XstreamApp() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val prefs = remember { context.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }
    val scope = rememberCoroutineScope()
    var themeMode by remember { mutableStateOf(prefs.getString("theme", "system") ?: "system") }
    var quality by remember { mutableIntStateOf(prefs.getInt("quality", 64)) }
    var wifiOnly by remember { mutableStateOf(prefs.getBoolean("wifi_only", false)) }
    var autoplay by remember { mutableStateOf(prefs.getBoolean("autoplay", true)) }
    val systemDark = androidx.compose.foundation.isSystemInDarkTheme()
    val dark = when (themeMode) { "gelap" -> true; "terang" -> false; else -> systemDark }
    val p = if (dark) DarkPalette else LightPalette
    var selectedTab by remember { mutableStateOf("Beranda") }
    var showAbout by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var catalog by remember { mutableStateOf<List<CatalogItem>>(emptyList()) }
    var selected by remember { mutableStateOf<CatalogItem?>(null) }
    var playRequest by remember { mutableStateOf<PlayRequest?>(null) }
    var offlineMedia by remember { mutableStateOf<DownloadedMedia?>(null) }
    var downloads by remember { mutableStateOf<List<DownloadedMedia>>(emptyList()) }
    var favorites by remember { mutableStateOf(prefs.getStringSet("favorites", emptySet())?.toSet() ?: emptySet()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var searching by remember { mutableStateOf(false) }
    var downloadBusy by remember { mutableStateOf(false) }
    var downloadMessage by remember { mutableStateOf<String?>(null) }
    var downloadStage by remember { mutableStateOf("") }
    var downloadPercent by remember { mutableStateOf<Int?>(null) }
    var downloadBytes by remember { mutableStateOf(0L) }
    var downloadExpectedBytes by remember { mutableStateOf(0L) }

    suspend fun loadHome() {
        loading = true; error = null
        try { catalog = fetchHome() } catch (e: Exception) { error = e.message ?: "Katalog tidak dapat dimuat." }
        finally { loading = false }
    }
    suspend fun runSearch() {
        if (query.isBlank()) { searching = false; loadHome(); return }
        loading = true; searching = true; error = null
        try { catalog = searchCatalog(query.trim()) } catch (e: Exception) { error = e.message ?: "Pencarian gagal." }
        finally { loading = false }
    }
    suspend fun refreshDownloads() { downloads = loadDownloads(context) }
    fun toggleFavorite(id: String) {
        val next = favorites.toMutableSet()
        if (!next.add(id)) next.remove(id)
        favorites = next
        prefs.edit().putStringSet("favorites", next).apply()
    }
    suspend fun startDownload(request: PlayRequest, cover: String) {
        if (wifiOnly && !hasWifi(context)) {
            downloadMessage = "Pengaturan hanya Wi-Fi aktif. Sambungkan perangkat ke Wi-Fi untuk mengunduh."
            return
        }
        downloadBusy = true
        downloadStage = "Mengambil sumber video…"
        downloadPercent = null
        downloadBytes = 0L
        downloadExpectedBytes = 0L
        downloadMessage = "Menyiapkan unduhan…"
        try {
            downloadMedia(context, request, cover, quality) { stage, done, total ->
                Handler(Looper.getMainLooper()).post {
                    downloadStage = "Mengunduh $stage"
                    downloadBytes = done
                    downloadExpectedBytes = total
                    downloadPercent = if (total > 0L) ((done * 100L) / total).toInt().coerceIn(0, 100) else null
                    downloadMessage = if (total > 0L) "Mengunduh $stage · $downloadPercent%" else
                        "Mengunduh $stage · ${android.text.format.Formatter.formatFileSize(context, done)}"
                }
            }
            refreshDownloads()
            downloadMessage = "Unduhan selesai dan tersimpan di perangkat."
            downloadStage = "Selesai"
            downloadPercent = 100
            selected = null
            selectedTab = "Unduhan"
        } catch (e: Exception) {
            downloadStage = "Gagal"
            downloadMessage = e.message ?: "Unduhan gagal. Coba lagi."
        } finally { downloadBusy = false }
    }

    LaunchedEffect(Unit) { loadHome(); refreshDownloads() }

    val scheme = if (dark) darkColorScheme(
        background = p.background, surface = p.surface, primary = p.accent,
        secondary = p.accent2, onBackground = p.text, onSurface = p.text
    ) else lightColorScheme(
        background = p.background, surface = p.surface, primary = p.accent,
        secondary = p.accent2, onBackground = p.text, onSurface = p.text
    )

    MaterialTheme(colorScheme = scheme) {
        Surface(Modifier.fillMaxSize(), color = p.background) {
            Box(Modifier.fillMaxSize()) {
            when {
                showAbout -> AboutScreen(p) { showAbout = false }
                playRequest != null -> PlayerScreen(
                    request = playRequest!!, offline = offlineMedia, palette = p,
                    autoplay = autoplay, quality = quality, onBack = { playRequest = null; offlineMedia = null }
                )
                selected != null -> DetailScreen(
                    item = selected!!, palette = p, isFavorite = favorites.contains(selected!!.id),
                    downloading = downloadBusy, message = downloadMessage,
                    downloadPercent = downloadPercent, downloadStage = downloadStage,
                    onBack = { selected = null; downloadMessage = null },
                    onPlay = {
                        val item = selected!!
                        if (item.type == "ogv") {
                            scope.launch {
                                try {
                                    val firstEpisode = fetchEpisodes(item.id).firstOrNull()
                                        ?: throw IllegalStateException("Episode belum tersedia untuk judul ini.")
                                    playRequest = PlayRequest(firstEpisode.id, "ogv", "${item.title} · ${firstEpisode.title}")
                                    offlineMedia = null
                                } catch (e: Exception) {
                                    downloadMessage = e.message ?: "Episode tidak dapat dimuat."
                                }
                            }
                        } else {
                            playRequest = PlayRequest(item.id, "ugc", item.title)
                            offlineMedia = null
                        }
                    },
                    onDownload = {
                        val item = selected!!
                        scope.launch {
                            if (item.type == "ogv") {
                                try {
                                    val firstEpisode = fetchEpisodes(item.id).firstOrNull()
                                        ?: throw IllegalStateException("Episode belum tersedia untuk judul ini.")
                                    startDownload(PlayRequest(firstEpisode.id, "ogv", "${item.title} · ${firstEpisode.title}"), firstEpisode.cover.ifBlank { item.cover })
                                } catch (e: Exception) {
                                    downloadMessage = e.message ?: "Episode tidak dapat disiapkan untuk diunduh."
                                }
                            } else {
                                startDownload(PlayRequest(item.id, "ugc", item.title), item.cover)
                            }
                        }
                    },
                    onToggleFavorite = { toggleFavorite(selected!!.id) },
                    onPlayEpisode = { ep -> playRequest = PlayRequest(ep.id, "ogv", "${selected!!.title} · ${ep.title}"); offlineMedia = null },
                    onDownloadEpisode = { ep -> scope.launch { startDownload(PlayRequest(ep.id, "ogv", "${selected!!.title} · ${ep.title}"), ep.cover.ifBlank { selected!!.cover }) } },
                    onDownloadAll = { eps -> scope.launch { eps.forEachIndexed { index, ep ->
                        downloadMessage = "Mengunduh episode ${index + 1} dari ${eps.size}…"
                        startDownload(PlayRequest(ep.id, "ogv", "${selected!!.title} · ${ep.title}"), ep.cover.ifBlank { selected!!.cover })
                        if (downloadMessage?.contains("gagal", true) == true) return@launch
                    } } }
                )
                selectedTab == "Unduhan" -> DownloadsScreen(
                    p, downloads, onRefresh = { scope.launch { refreshDownloads() } },
                    onPlay = { media -> offlineMedia = media; playRequest = PlayRequest(media.id, media.type, media.title) },
                    onDelete = { media -> scope.launch { removeDownload(context, media); refreshDownloads() } }
                )
                selectedTab == "Favorit" -> FavoritesScreen(p, catalog.filter { favorites.contains(it.id) }, favorites,
                    onOpen = { selected = it }, onRefresh = { scope.launch { loadHome() } })
                selectedTab == "Pengaturan" -> SettingsScreen(
                    p, themeMode, quality, wifiOnly, autoplay, downloads,
                    onTheme = { themeMode = it; prefs.edit().putString("theme", it).apply() },
                    onQuality = { quality = it; prefs.edit().putInt("quality", it).apply() },
                    onWifi = { wifiOnly = it; prefs.edit().putBoolean("wifi_only", it).apply() },
                    onAutoplay = { autoplay = it; prefs.edit().putBoolean("autoplay", it).apply() },
                    onClearDownloads = { scope.launch { downloads.forEach { removeDownload(context, it) }; refreshDownloads() } }
                )
                else -> HomeScreen(
                    p, query, catalog, loading, error, searching, favorites,
                    onQuery = { query = it }, onSearch = { scope.launch { runSearch() } },
                    onOpen = { selected = it }, onAbout = { showAbout = true },
                    onRefresh = { scope.launch { if (searching) runSearch() else loadHome() } },
                    onClear = { query = ""; searching = false; scope.launch { loadHome() } }
                )
            }
            if (!showAbout && playRequest == null && selected == null) {
                BottomNav(p, selectedTab, Modifier.align(Alignment.BottomCenter)) { selectedTab = it; if (it == "Beranda") { searching = false; query = ""; scope.launch { loadHome() } }; if (it == "Unduhan") scope.launch { refreshDownloads() } }
            }
              }
        }
    }
}

@Composable
private fun NeoCard(p: Palette, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Box(modifier) {
        Box(Modifier.matchParentSize().padding(start = 4.dp, top = 4.dp).clip(RoundedCornerShape(9.dp)).background(p.border))
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(9.dp)).background(p.surface)
            .border(BorderStroke(2.dp, p.border), RoundedCornerShape(9.dp)).padding(14.dp), content = content)
    }
}

@Composable
private fun NeoButton(text: String, p: Palette, modifier: Modifier = Modifier, accent: Color = p.accent, enabled: Boolean = true, onClick: () -> Unit) {
    Box(modifier.heightIn(min = 48.dp)) {
        Box(Modifier.matchParentSize().padding(start = 3.dp, top = 3.dp).clip(RoundedCornerShape(7.dp)).background(p.border))
        Surface(
            modifier = Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = onClick),
            shape = RoundedCornerShape(7.dp), color = if (enabled) accent else p.surfaceAlt,
            border = BorderStroke(2.dp, p.border)
        ) {
            Box(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), contentAlignment = Alignment.Center) {
                Text(text, color = Color(0xFF171717), fontWeight = FontWeight.Black, fontSize = 12.sp, letterSpacing = .5.sp)
            }
        }
    }
}

@Composable
private fun SectionTitle(title: String, p: Palette, subtitle: String? = null) {
    Column(Modifier.padding(bottom = 10.dp)) {
        Text(title.uppercase(), color = p.text, fontSize = 19.sp, fontWeight = FontWeight.Black, letterSpacing = .4.sp)
        if (subtitle != null) Text(subtitle, color = p.muted, fontSize = 11.sp)
    }
}

@Composable
private fun HomeScreen(
    p: Palette, query: String, catalog: List<CatalogItem>, loading: Boolean, error: String?,
    searching: Boolean, favorites: Set<String>, onQuery: (String) -> Unit, onSearch: () -> Unit,
    onOpen: (CatalogItem) -> Unit, onAbout: () -> Unit, onRefresh: () -> Unit, onClear: () -> Unit
) {
    var catalogFilter by remember { mutableStateOf("semua") }
    val visibleCatalog = when (catalogFilter) {
        "ugc" -> catalog.filter { it.type == "ugc" }
        "ogv" -> catalog.filter { it.type == "ogv" }
        else -> catalog
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 100.dp)) {
        item {
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("XSTREAM.", color = p.text, fontSize = 28.sp, fontWeight = FontWeight.Black, letterSpacing = -1.sp)
                    Text("TEMUKAN CERITA FAVORITMU", color = p.muted, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
                }
                Box(Modifier.width(48.dp).height(46.dp)) {
                    Box(Modifier.matchParentSize().padding(start = 3.dp, top = 3.dp).clip(RoundedCornerShape(7.dp)).background(p.border))
                    Surface(Modifier.fillMaxSize().clickable(onClick = onAbout), color = p.accent2,
                        shape = RoundedCornerShape(7.dp), border = BorderStroke(2.dp, p.border)) {
                        Box(contentAlignment = Alignment.Center) { Icon(Icons.Default.Info, "Tentang aplikasi", tint = Color(0xFF171717)) }
                    }
                }
            }
        }
        item {
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp).clip(RoundedCornerShape(8.dp))
                .background(p.surface).border(2.dp, p.border, RoundedCornerShape(8.dp)).padding(start = 12.dp, end = 5.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Search, null, tint = p.text)
                TextField(value = query, onValueChange = onQuery, modifier = Modifier.weight(1f),
                    placeholder = { Text("Cari judul atau serial…", color = p.muted, fontSize = 13.sp) },
                    singleLine = true, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { onSearch() }),
                    colors = TextFieldDefaults.colors(focusedTextColor = p.text, unfocusedTextColor = p.text,
                        focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
                        focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
                        cursorColor = p.text))
                IconButton(onClick = onSearch) { Icon(Icons.Default.Search, "Cari", tint = p.text) }
            }
            Spacer(Modifier.height(18.dp))
        }
        item {
            Box(Modifier.fillMaxWidth().padding(horizontal = 20.dp).height(174.dp)) {
                Box(Modifier.matchParentSize().padding(start = 5.dp, top = 5.dp).clip(RoundedCornerShape(10.dp)).background(p.border))
                Column(Modifier.fillMaxSize().clip(RoundedCornerShape(10.dp)).background(p.accent)
                    .border(2.dp, p.border, RoundedCornerShape(10.dp)).padding(18.dp), verticalArrangement = Arrangement.SpaceBetween) {
                    Text("BSTATION • KATALOG", color = Color(0xFF171717), fontSize = 10.sp, fontWeight = FontWeight.Black, letterSpacing = 1.4.sp)
                    Column {
                        Text("CERITA BARU.\nWAKTU NONTONMU.", color = Color(0xFF171717), fontSize = 24.sp, lineHeight = 27.sp, fontWeight = FontWeight.Black)
                        Text("Jelajahi video dan serial pilihan.", color = Color(0xFF343434), fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            Spacer(Modifier.height(23.dp))
        }
        item {
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    SectionTitle(if (searching) "Hasil pencarian" else "Rekomendasi", p, "Katalog dari Bstation")
                }
                TextButton(onClick = if (searching) onClear else onRefresh) {
                    Text(if (searching) "HAPUS" else "SEGARKAN", color = p.text, fontWeight = FontWeight.Black, fontSize = 10.sp)
                }
            }
        }
        if (!searching) item {
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NeoButton("SEMUA", p, Modifier.weight(1f), if (catalogFilter == "semua") p.accent else p.surfaceAlt,
                    onClick = { catalogFilter = "semua" })
                NeoButton("UGC", p, Modifier.weight(1f), if (catalogFilter == "ugc") p.accent else p.surfaceAlt,
                    onClick = { catalogFilter = "ugc" })
                NeoButton("OGV", p, Modifier.weight(1f), if (catalogFilter == "ogv") p.accent else p.surfaceAlt,
                    onClick = { catalogFilter = "ogv" })
            }
        }
        if (loading) item { Box(Modifier.fillMaxWidth().padding(28.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = p.text) } }
        if (!loading && error != null) item {
            NeoCard(p, Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
                Text("Katalog belum bisa dimuat", color = p.text, fontWeight = FontWeight.Black)
                Text(error, color = p.muted, fontSize = 12.sp)
                NeoButton("COBA LAGI", p, onClick = onRefresh)
            }
        }
        if (!loading && error == null && visibleCatalog.isEmpty()) item {
            Text("Belum ada judul untuk ditampilkan.", color = p.muted, modifier = Modifier.padding(22.dp))
        }
        items(visibleCatalog, key = { "${it.type}-${it.id}" }) { item ->
            MediaCard(item, p, favorites.contains(item.id), Modifier.padding(horizontal = 20.dp, vertical = 6.dp)) { onOpen(item) }
        }
    }
}

@Composable
private fun MediaCard(item: CatalogItem, p: Palette, favorite: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(modifier) {
        Box(Modifier.matchParentSize().padding(start = 4.dp, top = 4.dp).clip(RoundedCornerShape(9.dp)).background(p.border))
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(9.dp)).background(p.surface)
            .border(2.dp, p.border, RoundedCornerShape(9.dp)).clickable(onClick = onClick).padding(9.dp),
            verticalAlignment = Alignment.CenterVertically) {
            if (item.cover.isNotBlank()) AsyncImage(item.cover, item.title, Modifier.width(100.dp).height(112.dp).clip(RoundedCornerShape(5.dp)))
            else Box(Modifier.width(100.dp).height(112.dp).background(p.accent2, RoundedCornerShape(5.dp)), contentAlignment = Alignment.Center) {
                Text("X", color = Color(0xFF171717), fontSize = 32.sp, fontWeight = FontWeight.Black)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(if (item.type == "ogv") "SERIAL RESMI" else "VIDEO KOMUNITAS", color = p.text, fontSize = 9.sp, fontWeight = FontWeight.Black, letterSpacing = 1.3.sp)
                Spacer(Modifier.height(5.dp))
                Text(item.title, color = p.text, fontSize = 14.sp, fontWeight = FontWeight.ExtraBold, maxLines = 3)
                if (item.author.isNotBlank()) Text(item.author, color = p.muted, fontSize = 10.sp, maxLines = 1, modifier = Modifier.padding(top = 5.dp))
                if (item.duration.isNotBlank()) Text(item.duration, color = p.muted, fontSize = 10.sp, modifier = Modifier.padding(top = 3.dp))
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("LIHAT DETAIL  ↗", color = p.text, fontSize = 9.sp, fontWeight = FontWeight.Black)
                    if (favorite) { Spacer(Modifier.width(7.dp)); Icon(Icons.Default.Favorite, null, tint = p.accent2, modifier = Modifier.size(13.dp)) }
                }
            }
        }
    }
}

@Composable
private fun DetailScreen(
    item: CatalogItem, palette: Palette, isFavorite: Boolean, downloading: Boolean, message: String?,
    downloadPercent: Int?, downloadStage: String,
    onBack: () -> Unit, onPlay: () -> Unit, onDownload: () -> Unit, onToggleFavorite: () -> Unit,
    onPlayEpisode: (EpisodeItem) -> Unit, onDownloadEpisode: (EpisodeItem) -> Unit,
    onDownloadAll: (List<EpisodeItem>) -> Unit
) {
    val p = palette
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
    Column(Modifier.fillMaxSize().background(p.background)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("← KEMBALI", color = p.text, fontSize = 11.sp, fontWeight = FontWeight.Black, modifier = Modifier.clickable(onClick = onBack).padding(8.dp))
            Spacer(Modifier.weight(1f))
            Text(if (isFavorite) "TERSIMPAN" else "FAVORIT +", color = p.text, fontSize = 10.sp, fontWeight = FontWeight.Black,
                modifier = Modifier.clickable(onClick = onToggleFavorite).padding(8.dp))
        }
        LazyColumn(contentPadding = PaddingValues(bottom = 30.dp)) {
            item {
                Box(Modifier.fillMaxWidth().height(220.dp)) {
                    if (item.cover.isNotBlank()) AsyncImage(item.cover, item.title, Modifier.fillMaxSize())
                    else Box(Modifier.fillMaxSize().background(p.accent2))
                    Box(Modifier.fillMaxSize().background(p.background.copy(alpha = .42f)))
                    Text(if (item.type == "ogv") "SERIAL RESMI" else "VIDEO KOMUNITAS", color = p.text, fontSize = 12.sp,
                        fontWeight = FontWeight.Black, modifier = Modifier.align(Alignment.BottomStart).padding(20.dp))
                }
            }
            item {
                Column(Modifier.padding(20.dp)) {
                    Text(item.title, color = p.text, fontSize = 24.sp, fontWeight = FontWeight.Black, lineHeight = 28.sp)
                    if (item.author.isNotBlank()) Text(item.author, color = p.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 7.dp))
                    Spacer(Modifier.height(16.dp))
                    if (item.type != "ogv") {
                        NeoButton("▶  TONTON SEKARANG", p, Modifier.fillMaxWidth(), onClick = onPlay)
                        Spacer(Modifier.height(10.dp))
                        NeoButton(if (downloading) "SEDANG MENGUNDUH…" else "↓  UNDUH VIDEO", p, Modifier.fillMaxWidth(), p.accent2, !downloading, onDownload)
                    } else {
                        SectionTitle("Daftar episode", p, "${episodes.size} episode tersedia")
                        if (episodes.isNotEmpty()) NeoButton("↓  UNDUH SEMUA EPISODE", p, Modifier.fillMaxWidth(), p.accent, !downloading) { onDownloadAll(episodes) }
                    }
                    if (message != null) {
                        Text(message, color = p.text, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 12.dp))
                        if (downloading) {
                            Spacer(Modifier.height(8.dp))
                            if (downloadPercent != null) {
                                LinearProgressIndicator(progress = { downloadPercent / 100f }, modifier = Modifier.fillMaxWidth())
                                Text("$downloadPercent% · $downloadStage", color = p.text, fontSize = 11.sp, fontWeight = FontWeight.Black)
                            } else {
                                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                                Text("$downloadStage · menghitung ukuran data", color = p.muted, fontSize = 11.sp)
                            }
                        }
                    }
                }
            }
            if (item.type == "ogv") {
                if (loading) item { Box(Modifier.fillMaxWidth().padding(25.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = p.text) } }
                if (error != null) item { Text(error!!, color = p.danger, modifier = Modifier.padding(horizontal = 20.dp)) }
                items(episodes, key = { it.id }) { ep ->
                    NeoCard(p, Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (ep.cover.isNotBlank()) AsyncImage(ep.cover, ep.title, Modifier.size(82.dp, 62.dp).clip(RoundedCornerShape(5.dp)))
                            else Box(Modifier.size(82.dp, 62.dp).background(p.accent2), contentAlignment = Alignment.Center) { Text("EP", color = Color(0xFF171717), fontWeight = FontWeight.Black) }
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(ep.title, color = p.text, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 2)
                                Text("EPISODE", color = p.muted, fontSize = 9.sp, fontWeight = FontWeight.Black)
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            NeoButton("▶ TONTON", p, Modifier.weight(1f), p.accent) { onPlayEpisode(ep) }
                            NeoButton("↓ UNDUH", p, Modifier.weight(1f), p.accent2, !downloading) { onDownloadEpisode(ep) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PlayerScreen(request: PlayRequest, offline: DownloadedMedia?, palette: Palette, autoplay: Boolean, quality: Int, onBack: () -> Unit) {
    val p = palette
    var stream by remember(request, offline) { mutableStateOf<StreamInfo?>(null) }
    var loading by remember(request, offline) { mutableStateOf(offline == null) }
    var error by remember(request, offline) { mutableStateOf<String?>(null) }
    LaunchedEffect(request, offline) {
        if (offline == null) {
            try { stream = fetchStream(request, quality) }
            catch (e: Exception) { error = friendlyPlaybackError(e.message) }
            finally { loading = false }
        }
    }
    Column(Modifier.fillMaxSize().background(p.background)) {
        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("← KEMBALI", color = p.text, fontSize = 11.sp, fontWeight = FontWeight.Black, modifier = Modifier.clickable(onClick = onBack).padding(8.dp))
            Spacer(Modifier.weight(1f))
            Text(if (offline != null) "PUTAR OFFLINE" else "XSTREAM PLAYER", color = p.text, fontSize = 11.sp, fontWeight = FontWeight.Black)
        }
        Text(request.title, color = p.text, fontSize = 17.sp, fontWeight = FontWeight.Black, modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp))
        when {
            loading -> Box(Modifier.fillMaxWidth().height(230.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = p.text) }
            error != null -> NeoCard(p, Modifier.fillMaxWidth().padding(18.dp)) {
                Text("Video belum bisa diputar", color = p.text, fontWeight = FontWeight.Black)
                Text(error.orEmpty(), color = p.danger, fontSize = 12.sp)
            }
            offline != null -> OfflinePlayerSurface(offline, autoplay)
            stream != null -> OnlinePlayerSurface(stream!!, autoplay)
        }
    }
}

@Composable
private fun OnlinePlayerSurface(stream: StreamInfo, autoplay: Boolean) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val exoPlayer = remember(stream) {
        val http = DefaultHttpDataSource.Factory().setUserAgent(USER_AGENT)
            .setDefaultRequestProperties(mapOf(
                "Referer" to "https://www.bilibili.tv/",
                "Origin" to "https://www.bilibili.tv",
                "Accept" to "*/*",
                "Accept-Language" to "id-ID,id;q=0.9,en;q=0.8"
            ))
            .setConnectTimeoutMs(20000).setReadTimeoutMs(45000)
        val factory = DefaultMediaSourceFactory(http)
        ExoPlayer.Builder(context).build().apply {
            fun sourceFor(videoUrl: String): androidx.media3.exoplayer.source.MediaSource {
                val videoItem = ExoMediaItem.Builder().setUri(videoUrl)
                    .setMimeType(MimeTypes.VIDEO_MP4).build()
                val video = factory.createMediaSource(videoItem)
                return stream.audioUrl?.takeIf { it.isNotBlank() }?.let { audioUrl ->
                    val audioItem = ExoMediaItem.Builder().setUri(audioUrl)
                        .setMimeType(MimeTypes.AUDIO_MP4).build()
                    MergingMediaSource(video, factory.createMediaSource(audioItem))
                } ?: video
            }
            var backupIndex = 0
            val allVideoUrls = (listOf(stream.videoUrl) + stream.videoBackups).distinct()
            addListener(object : androidx.media3.common.Player.Listener {
                override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                    if (backupIndex < allVideoUrls.lastIndex) {
                        backupIndex++
                        setMediaSource(sourceFor(allVideoUrls[backupIndex]))
                        prepare()
                        playWhenReady = true
                    }
                }
            })
            setMediaSource(sourceFor(stream.videoUrl))
            prepare()
            playWhenReady = autoplay
        }
    }
    DisposableEffect(exoPlayer) { onDispose { exoPlayer.release() } }
    AndroidView(factory = { ctx -> PlayerView(ctx).apply { player = exoPlayer; useController = true } },
        update = { it.player = exoPlayer }, modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(Color.Black))
}

@Composable
private fun OfflinePlayerSurface(media: DownloadedMedia, autoplay: Boolean) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val exoPlayer = remember(media) {
        val factory = DefaultMediaSourceFactory(DefaultDataSource.Factory(context))
        ExoPlayer.Builder(context).build().apply {
            val videoItem = ExoMediaItem.Builder().setUri(Uri.fromFile(File(media.videoPath)))
                .setMimeType(MimeTypes.VIDEO_MP4).build()
            val video = factory.createMediaSource(videoItem)
            val source = if (media.audioPath.isNotBlank() && File(media.audioPath).exists()) {
                val audioItem = ExoMediaItem.Builder().setUri(Uri.fromFile(File(media.audioPath)))
                    .setMimeType(MimeTypes.AUDIO_MP4).build()
                MergingMediaSource(video, factory.createMediaSource(audioItem))
            } else video
            setMediaSource(source); prepare(); playWhenReady = autoplay
        }
    }
    DisposableEffect(exoPlayer) { onDispose { exoPlayer.release() } }
    AndroidView(factory = { ctx -> PlayerView(ctx).apply { player = exoPlayer; useController = true } },
        update = { it.player = exoPlayer }, modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(Color.Black))
}

@Composable
private fun DownloadsScreen(
    p: Palette, downloads: List<DownloadedMedia>, onRefresh: () -> Unit,
    onPlay: (DownloadedMedia) -> Unit, onDelete: (DownloadedMedia) -> Unit
) {
    Column(Modifier.fillMaxSize().background(p.background)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("UNDUHAN.", color = p.text, fontSize = 26.sp, fontWeight = FontWeight.Black)
                Text("TERSIMPAN DI PERANGKAT INI", color = p.muted, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
            }
            IconButton(onClick = onRefresh) { Icon(Icons.Default.Refresh, "Perbarui", tint = p.text) }
        }
        if (downloads.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                NeoCard(p, Modifier.fillMaxWidth()) {
                    Icon(Icons.Default.Download, null, tint = p.text, modifier = Modifier.size(34.dp))
                    Text("Belum ada unduhan", color = p.text, fontWeight = FontWeight.Black, fontSize = 18.sp)
                    Text("Video dan episode yang berhasil diunduh akan muncul di sini dan bisa diputar tanpa internet.", color = p.muted, fontSize = 12.sp)
                }
            }
        } else {
            LazyColumn(contentPadding = PaddingValues(start = 18.dp, end = 18.dp, bottom = 100.dp)) {
                item { Text("${downloads.size} BERKAS TERSIMPAN", color = p.muted, fontSize = 10.sp, fontWeight = FontWeight.Black, modifier = Modifier.padding(bottom = 8.dp)) }
                items(downloads, key = { "${it.type}-${it.id}" }) { media ->
                    NeoCard(p, Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (media.cover.isNotBlank()) AsyncImage(media.cover, media.title, Modifier.size(88.dp, 72.dp).clip(RoundedCornerShape(5.dp)))
                            else Box(Modifier.size(88.dp, 72.dp).background(p.accent), contentAlignment = Alignment.Center) { Text("X", color = Color(0xFF171717), fontWeight = FontWeight.Black, fontSize = 26.sp) }
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(media.title, color = p.text, fontSize = 13.sp, fontWeight = FontWeight.Black, maxLines = 2)
                                Text(if (media.type == "ogv") "EPISODE SERIAL" else "VIDEO", color = p.muted, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                                Text("SIAP DIPUTAR OFFLINE", color = p.text, fontSize = 9.sp, fontWeight = FontWeight.Black)
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            NeoButton("▶ PUTAR", p, Modifier.weight(1f), p.accent) { onPlay(media) }
                            NeoButton("HAPUS", p, Modifier.weight(1f), p.accent2) { onDelete(media) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FavoritesScreen(p: Palette, items: List<CatalogItem>, favorites: Set<String>, onOpen: (CatalogItem) -> Unit, onRefresh: () -> Unit) {
    Column(Modifier.fillMaxSize().background(p.background)) {
        Row(Modifier.fillMaxWidth().padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("FAVORIT.", color = p.text, fontSize = 26.sp, fontWeight = FontWeight.Black)
                Text("JUDUL YANG KAMU SIMPAN", color = p.muted, fontSize = 9.sp, fontWeight = FontWeight.Bold)
            }
            IconButton(onClick = onRefresh) { Icon(Icons.Default.Refresh, "Muat ulang", tint = p.text) }
        }
        if (items.isEmpty()) {
            NeoCard(p, Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
                Icon(Icons.Default.Favorite, null, tint = p.text)
                Text("Belum ada favorit", color = p.text, fontWeight = FontWeight.Black)
                Text("Simpan judul dari halaman detail untuk menemukannya lagi di sini.", color = p.muted, fontSize = 12.sp)
            }
        } else LazyColumn(contentPadding = PaddingValues(bottom = 100.dp)) {
            items(items, key = { "${it.type}-${it.id}" }) { item -> MediaCard(item, p, true, Modifier.padding(horizontal = 20.dp, vertical = 6.dp)) { onOpen(item) } }
        }
    }
}

@Composable
private fun SettingsScreen(
    p: Palette, theme: String, quality: Int, wifiOnly: Boolean, autoplay: Boolean,
    downloads: List<DownloadedMedia>, onTheme: (String) -> Unit, onQuality: (Int) -> Unit,
    onWifi: (Boolean) -> Unit, onAutoplay: (Boolean) -> Unit, onClearDownloads: () -> Unit
) {
    var confirmClear by remember { mutableStateOf(false) }
    LazyColumn(Modifier.fillMaxSize().background(p.background), contentPadding = PaddingValues(20.dp, 18.dp, 20.dp, 110.dp)) {
        item {
            Text("PENGATURAN.", color = p.text, fontSize = 26.sp, fontWeight = FontWeight.Black)
            Text("ATUR XSTREAM SESUAI KEBUTUHANMU", color = p.muted, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = .8.sp)
            Spacer(Modifier.height(20.dp))
        }
        item {
            NeoCard(p, Modifier.fillMaxWidth()) {
                SectionTitle("Tampilan", p, "Neo-Brutalism • pilih suasana layar")
                Text("Mode tema", color = p.text, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    listOf("system" to "Sistem", "terang" to "Terang", "gelap" to "Gelap").forEach { (value, label) ->
                        val selected = theme == value
                        Surface(Modifier.weight(1f).clickable { onTheme(value) }, color = if (selected) p.accent else p.surfaceAlt,
                            shape = RoundedCornerShape(6.dp), border = BorderStroke(2.dp, p.border)) {
                            Box(Modifier.padding(vertical = 11.dp), contentAlignment = Alignment.Center) {
                                Text(label, color = Color(0xFF171717), fontWeight = FontWeight.Black, fontSize = 11.sp)
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
        }
        item {
            NeoCard(p, Modifier.fillMaxWidth()) {
                SectionTitle("Pemutaran", p, "Kualitas dan perilaku pemutar")
                Text("Kualitas video", color = p.text, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(32 to "Hemat data", 64 to "Standar", 80 to "Tinggi", 112 to "Maksimum").forEach { (value, label) ->
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).background(if (quality == value) p.accent else p.surfaceAlt)
                            .border(1.dp, p.border, RoundedCornerShape(6.dp)).clickable { onQuality(value) }.padding(11.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Text(label, color = Color(0xFF171717), fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                            if (quality == value) Text("AKTIF", color = Color(0xFF171717), fontSize = 9.sp, fontWeight = FontWeight.Black)
                        }
                    }
                }
                SettingSwitch("Putar otomatis", "Mulai video saat pemutar dibuka", autoplay, p, onAutoplay)
            }
            Spacer(Modifier.height(14.dp))
        }
        item {
            NeoCard(p, Modifier.fillMaxWidth()) {
                SectionTitle("Unduhan", p, "Atur penyimpanan offline")
                SettingSwitch("Hanya melalui Wi-Fi", "Cegah unduhan memakai data seluler", wifiOnly, p, onWifi)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Download, null, tint = p.text)
                    Spacer(Modifier.width(9.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Unduhan tersimpan", color = p.text, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        Text("${downloads.size} berkas di penyimpanan aplikasi", color = p.muted, fontSize = 10.sp)
                    }
                }
                NeoButton("HAPUS SEMUA UNDUHAN", p, Modifier.fillMaxWidth(), p.accent2, downloads.isNotEmpty()) { confirmClear = true }
            }
            Spacer(Modifier.height(14.dp))
        }
        item {
            NeoCard(p, Modifier.fillMaxWidth()) {
                SectionTitle("Aplikasi", p)
                Text("Xstream dibuat untuk menjelajahi katalog, menonton, dan menyimpan video yang tersedia untuk akun atau akses pengguna.", color = p.muted, fontSize = 12.sp, lineHeight = 18.sp)
                Text("Pengembang: PiiZx", color = p.text, fontSize = 12.sp, fontWeight = FontWeight.Black)
                Text("Versi 1.2.0", color = p.muted, fontSize = 10.sp)
            }
        }
    }
    if (confirmClear) AlertDialog(
        onDismissRequest = { confirmClear = false },
        title = { Text("Hapus semua unduhan?") },
        text = { Text("Semua video dan episode yang tersimpan di perangkat akan dihapus.") },
        confirmButton = { TextButton(onClick = { confirmClear = false; onClearDownloads() }) { Text("HAPUS") } },
        dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("BATAL") } }
    )
}

@Composable
private fun SettingSwitch(title: String, description: String, checked: Boolean, p: Palette, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, color = p.text, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            Text(description, color = p.muted, fontSize = 10.sp)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun BottomNav(p: Palette, selected: String, modifier: Modifier = Modifier, onSelect: (String) -> Unit) {
    NavigationBar(modifier = modifier, containerColor = p.surface, contentColor = p.text, tonalElevation = 0.dp) {
        listOf("Beranda", "Unduhan", "Favorit", "Pengaturan").forEach { tab ->
            val icon = when (tab) {
                "Beranda" -> Icons.Default.Home
                "Unduhan" -> Icons.Default.Download
                "Favorit" -> Icons.Default.Favorite
                else -> Icons.Default.Settings
            }
            NavigationBarItem(selected = selected == tab, onClick = { onSelect(tab) },
                icon = { Icon(icon, contentDescription = tab) }, label = { Text(tab, fontSize = 9.sp, fontWeight = FontWeight.Bold) },
                colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = Color(0xFF171717), selectedTextColor = p.text,
                    indicatorColor = p.accent, unselectedIconColor = p.muted, unselectedTextColor = p.muted
                ))
        }
    }
}

@Composable
private fun AboutScreen(p: Palette, onBack: () -> Unit) {
    Column(Modifier.fillMaxSize().background(p.background).padding(22.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("← KEMBALI", color = p.text, fontSize = 11.sp, fontWeight = FontWeight.Black, modifier = Modifier.clickable(onClick = onBack).padding(7.dp))
        NeoCard(p, Modifier.fillMaxWidth()) {
            Box(Modifier.size(76.dp).background(p.accent, RoundedCornerShape(8.dp)).border(2.dp, p.border, RoundedCornerShape(8.dp)), contentAlignment = Alignment.Center) {
                Text("X", color = Color(0xFF171717), fontSize = 42.sp, fontWeight = FontWeight.Black)
            }
            Text("XSTREAM.", color = p.text, fontSize = 29.sp, fontWeight = FontWeight.Black)
            Text("Temukan cerita. Simpan tontonan. Putar kapan saja.", color = p.muted, fontSize = 12.sp)
        }
        NeoCard(p, Modifier.fillMaxWidth()) {
            SectionTitle("Informasi aplikasi", p)
            AboutRow("Nama aplikasi", "Xstream", p)
            AboutRow("Pengembang", "PiiZx", p)
            AboutRow("Versi", "1.2.0", p)
            AboutRow("ID aplikasi", "com.piizx.xstream", p)
            AboutRow("Platform katalog", "Bstation", p)
        }
        NeoCard(p, Modifier.fillMaxWidth()) {
            SectionTitle("Tentang Xstream", p)
            Text("Xstream adalah aplikasi penjelajah katalog dan pemutar video. Kamu dapat mencari judul, melihat episode, menyimpan unduhan di perangkat, serta mengatur pengalaman menonton.", color = p.text, fontSize = 12.sp, lineHeight = 19.sp)
            Spacer(Modifier.height(6.dp))
            Text("Ketersediaan video, kualitas, subtitle, dan fitur unduhan bergantung pada layanan sumber serta izin akses konten. Unduhan tersimpan di ruang aplikasi pada perangkat ini.", color = p.muted, fontSize = 11.sp, lineHeight = 17.sp)
        }
        Spacer(Modifier.weight(1f))
        Text("© 2026 PiiZx • Dibuat dengan semangat.", color = p.muted, fontSize = 10.sp)
    }
}

@Composable
private fun AboutRow(label: String, value: String, p: Palette) {
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = p.muted, fontSize = 11.sp, modifier = Modifier.weight(1f))
        Text(value, color = p.text, fontSize = 11.sp, fontWeight = FontWeight.Bold)
    }
}
