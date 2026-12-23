package com.piizx.xstream

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Home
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

private val Ink = Color(0xFF090A10)
private val Panel = Color(0xFF151722)
private val Muted = Color(0xFF9699AA)
private val Violet = Color(0xFF8B5CF6)
private val Cyan = Color(0xFF43D9D2)

data class MediaItem(val title: String, val subtitle: String, val tag: String, val colors: List<Color>)
private val demoItems = listOf(
    MediaItem("Beyond the Horizon", "Adventure · 2025", "NEW", listOf(Color(0xFF243B72), Color(0xFF8B5CF6))),
    MediaItem("Midnight Signals", "Mystery · 2024", "TRENDING", listOf(Color(0xFF172D3A), Color(0xFF238A91))),
    MediaItem("Paper Skies", "Drama · 2023", "SERIES", listOf(Color(0xFF673B56), Color(0xFFE69B86))),
    MediaItem("The Last Orbit", "Sci-Fi · 2025", "MOVIE", listOf(Color(0xFF27304D), Color(0xFF4E87C9))),
    MediaItem("Summer Frequency", "Slice of life · 2024", "SERIES", listOf(Color(0xFF9A6748), Color(0xFFE4B66A)))
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { XstreamApp() }
    }
}

@Composable
fun XstreamApp() {
    var selectedTab by remember { mutableStateOf("Home") }
    var query by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf<MediaItem?>(null) }
    var category by remember { mutableStateOf("For you") }

    MaterialTheme(colorScheme = darkColorScheme(background = Ink, surface = Panel, primary = Violet, secondary = Cyan)) {
        Surface(Modifier.fillMaxSize(), color = Ink) {
            if (selected != null) DetailScreen(selected!!, onBack = { selected = null })
            else if (selectedTab == "Settings") AboutScreen(onBack = { selectedTab = "Home" })
            else Column(Modifier.fillMaxSize()) {
                LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 20.dp)) {
                    item {
                        Row(Modifier.fillMaxWidth().padding(start = 22.dp, end = 22.dp, top = 22.dp, bottom = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("XSTREAM", color = Color.White, fontSize = 25.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp)
                                Text("YOUR NEXT WATCH STARTS HERE", color = Muted, fontSize = 9.sp, letterSpacing = 1.5.sp)
                            }
                            Box(Modifier.size(40.dp).clip(CircleShape).background(Panel), contentAlignment = Alignment.Center) {
                                Text("X", color = Cyan, fontWeight = FontWeight.Bold, fontSize = 20.sp)
                            }
                        }
                    }
                    item {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp).clip(RoundedCornerShape(16.dp)).background(Panel).padding(horizontal = 14.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Search, null, tint = Muted)
                            Spacer(Modifier.width(10.dp))
                            BasicTextField(value = query, onValueChange = { query = it }, singleLine = true,
                                textStyle = LocalTextStyle.current.copy(color = Color.White, fontSize = 14.sp),
                                modifier = Modifier.weight(1f),
                                decorationBox = { inner -> Box { if (query.isEmpty()) Text("Search titles and genres...", color = Muted, fontSize = 14.sp); inner() } })
                        }
                        Spacer(Modifier.height(22.dp))
                    }
                    item {
                        Column(Modifier.padding(horizontal = 20.dp)) {
                            Text("FEATURED", color = Cyan, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                            Spacer(Modifier.height(10.dp))
                            Box(Modifier.fillMaxWidth().height(190.dp).clip(RoundedCornerShape(22.dp)).background(Brush.linearGradient(listOf(Color(0xFF222B50), Color(0xFF673B9D), Color(0xFF10131F)))).clickable { selected = demoItems[0] }) {
                                Column(Modifier.align(Alignment.BottomStart).padding(20.dp)) {
                                    Text("XSTREAM ORIGINAL", color = Cyan, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
                                    Text("Stories beyond\nboundaries.", color = Color.White, fontSize = 27.sp, fontWeight = FontWeight.ExtraBold, lineHeight = 30.sp)
                                    Spacer(Modifier.height(8.dp))
                                    Text("Explore the collection  →", color = Color.White.copy(alpha = .8f), fontSize = 12.sp)
                                }
                                Text("✦", Modifier.align(Alignment.TopEnd).padding(20.dp), color = Color.White.copy(alpha = .35f), fontSize = 44.sp)
                            }
                        }
                        Spacer(Modifier.height(25.dp))
                    }
                    item {
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                            listOf("For you", "Anime", "Movies", "Series", "Recently added").forEach { label ->
                                val active = category == label
                                Box(Modifier.clip(CircleShape).background(if (active) Violet else Panel).clickable { category = label }.padding(horizontal = 16.dp, vertical = 10.dp)) {
                                    Text(label, color = Color.White, fontSize = 12.sp, fontWeight = if (active) FontWeight.Bold else FontWeight.Medium)
                                }
                            }
                        }
                        Spacer(Modifier.height(25.dp))
                    }
                    item {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(if (query.isBlank()) "Popular this week" else "Search results", color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.weight(1f))
                            Text("VIEW ALL", color = Cyan, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                        }
                        Spacer(Modifier.height(13.dp))
                    }
                    val filtered = demoItems.filter { it.title.contains(query, true) || it.subtitle.contains(query, true) }
                    items(filtered) { item -> MediaRow(item) { selected = item } }
                    if (filtered.isEmpty()) item { Text("No titles found. Try another search.", color = Muted, modifier = Modifier.padding(24.dp)) }
                    item { Text("Demo catalogue · Connect an authorized catalogue API to publish real titles.", color = Muted, fontSize = 10.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 18.dp)) }
                }
                NavigationBar(containerColor = Color(0xFF10121B), contentColor = Color.White) {
                    listOf("Home", "Discover", "Watchlist", "Settings").forEach { tab ->
                        NavigationBarItem(selected = selectedTab == tab, onClick = { selectedTab = tab },
                            icon = { Icon(when (tab) { "Home" -> Icons.Default.Home; "Discover" -> Icons.Default.Search; "Watchlist" -> Icons.Default.BookmarkBorder; else -> Icons.Default.Settings }, contentDescription = tab) },
                            label = { Text(tab, fontSize = 10.sp) },
                            colors = NavigationBarItemDefaults.colors(selectedIconColor = Cyan, selectedTextColor = Cyan, indicatorColor = Violet.copy(alpha = .2f), unselectedIconColor = Muted, unselectedTextColor = Muted))
                    }
                }
            }
        }
    }
}

@Composable
private fun MediaRow(item: MediaItem, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 7.dp).clip(RoundedCornerShape(16.dp)).background(Panel).clickable(onClick = onClick).padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(88.dp).height(112.dp).clip(RoundedCornerShape(12.dp)).background(Brush.linearGradient(item.colors)), contentAlignment = Alignment.Center) {
            Text("✦", color = Color.White.copy(alpha = .7f), fontSize = 30.sp)
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(item.tag, color = Cyan, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
            Spacer(Modifier.height(5.dp))
            Text(item.title, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(4.dp))
            Text(item.subtitle, color = Muted, fontSize = 11.sp)
            Spacer(Modifier.height(12.dp))
            Text("View details  →", color = Violet, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun DetailScreen(item: MediaItem, onBack: () -> Unit) {
    Column(Modifier.fillMaxSize().background(Ink)) {
        Box(Modifier.fillMaxWidth().height(300.dp).background(Brush.linearGradient(item.colors))) {
            Text("‹", Modifier.align(Alignment.TopStart).padding(20.dp).clickable { onBack() }, color = Color.White, fontSize = 36.sp)
            Text(item.tag, Modifier.align(Alignment.BottomStart).padding(22.dp), color = Cyan, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
        }
        Column(Modifier.padding(22.dp)) {
            Text(item.title, color = Color.White, fontSize = 27.sp, fontWeight = FontWeight.ExtraBold)
            Text(item.subtitle, color = Muted, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
            Spacer(Modifier.height(18.dp))
            Text("About this title", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            Spacer(Modifier.height(7.dp))
            Text("Discover stories, characters, and worlds in the Xstream collection. This preview title is sample content for the first app build.", color = Muted, fontSize = 13.sp, lineHeight = 20.sp)
            Spacer(Modifier.height(24.dp))
            Button(onClick = { }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Violet), shape = RoundedCornerShape(14.dp)) { Text("PLAY", fontWeight = FontWeight.Bold, letterSpacing = 1.sp) }
            Text("Playback will be enabled for licensed or owner-authorized video sources.", color = Muted, fontSize = 10.sp, modifier = Modifier.padding(top = 12.dp))
        }
    }
}

@Composable
private fun AboutScreen(onBack: () -> Unit) {
    Column(
        Modifier.fillMaxSize().background(Ink).padding(22.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        Text("‹  BACK", color = Cyan, fontSize = 12.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.clickable { onBack() })
        Spacer(Modifier.height(8.dp))
        Box(
            Modifier.size(76.dp).clip(RoundedCornerShape(22.dp))
                .background(Brush.linearGradient(listOf(Violet, Cyan))),
            contentAlignment = Alignment.Center
        ) {
            Text("X", color = Color.White, fontSize = 38.sp, fontWeight = FontWeight.Black)
        }
        Text("XSTREAM", color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp)
        Text("Your next watch starts here.", color = Muted, fontSize = 14.sp)
        Spacer(Modifier.height(8.dp))
        Text("ABOUT THE APP", color = Cyan, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.8.sp)
        Text("Xstream is a streaming discovery app created to bring your entertainment catalogue into one clean experience.",
            color = Color.White, fontSize = 14.sp, lineHeight = 21.sp)
        Spacer(Modifier.height(6.dp))
        AboutInfoRow("Developer", "PiiZx")
        AboutInfoRow("Application", "Xstream")
        AboutInfoRow("Version", "1.0.0")
        AboutInfoRow("Package", "com.piizx.xstream")
        Spacer(Modifier.height(12.dp))
        Text("Playback availability depends on the rights and access provided by each content source.",
            color = Muted, fontSize = 11.sp, lineHeight = 17.sp)
        Spacer(Modifier.weight(1f))
        Text("© 2026 PiiZx", color = Muted, fontSize = 11.sp)
    }
}

@Composable
private fun AboutInfoRow(label: String, value: String) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(13.dp)).background(Panel).padding(15.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, color = Muted, fontSize = 12.sp, modifier = Modifier.weight(1f))
        Text(value, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}
