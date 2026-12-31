package com.me.gallery

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import android.text.format.DateUtils
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import dev.chrisbanes.haze.*
import java.text.SimpleDateFormat
import java.util.*

val glass = Color(0xD9333336)

fun label(time: Long, cols: Int): String {
    if (cols == 4 && DateUtils.isToday(time)) return "Today"
    if (cols == 4 && DateUtils.isToday(time + DateUtils.DAY_IN_MILLIS)) return "Yesterday"
    val f = when (cols) { 4 -> "d MMM"; 24 -> "yyyy"; else -> "MMM yyyy" }
    return SimpleDateFormat(f, Locale.getDefault()).format(Date(time))
}

@Composable
fun Home(media: List<Media>, open: (Int) -> Unit) {
    val d = LocalDensity.current
    ThemeSync()
    MaterialTheme(if (dark) darkColorScheme() else lightColorScheme()) {
        CompositionLocalProvider(
            LocalDensity provides Density(d.density, minOf(d.fontScale, 1f))
        ) { HomeContent(media, open) }
    }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun HomeContent(media: List<Media>, open: (Int) -> Unit) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val haze = remember { HazeState() }
    val levels = listOf(4, 7, 12, 24)
    var level by remember { mutableIntStateOf(0) }
    var tab by remember { mutableIntStateOf(0) }
    var album by remember { mutableStateOf<String?>(null) }
    var filter by remember { mutableStateOf("Videos") }
    var menu by remember { mutableStateOf(false) }
    var more by remember { mutableStateOf(false) }
    var bin by remember { mutableStateOf(false) }
    var searching by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf(emptySet<Uri>()) }
    val cols = levels[level]
    val px = if (cols == 4) 256 else if (cols == 7) 160 else 96
    val state = rememberLazyGridState()
    val albums = remember(media) { media.groupBy { it.path } }
    val favs = Favs.ids
    val shown = remember(media, tab, album, filter, favs, query) {
        if (query.isNotBlank()) media.filter {
            it.name.contains(query, true) || it.path.contains(query, true)
        } else when (tab) {
            1 -> albums[album].orEmpty()
            3 -> media.filter {
                if (filter == "Videos") it.video else it.id.toString() in favs
            }
            else -> media
        }
    }
    val rows = remember(shown, cols) {
        shown.groupBy { label(it.date, cols) }.flatMap { (k, v) -> listOf<Any>(k) + v }
    }
    val trash = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { if (it.resultCode == Activity.RESULT_OK) selected = emptySet() }

    val enter = remember { Animatable(1f) }
    LaunchedEffect(tab, album) {
        enter.snapTo(0f)
        enter.animateTo(1f, spring(dampingRatio = 0.7f, stiffness = 250f))
    }
    LaunchedEffect(Unit) { Favs.load(context) }
    fun toggle(u: Uri) { selected = if (u in selected) selected - u else selected + u }

    BackHandler(selected.isNotEmpty() || searching || album != null || tab != 0) {
        if (selected.isNotEmpty()) selected = emptySet()
        else if (searching) { searching = false; query = "" }
        else if (album != null) album = null
        else tab = 0
    }

    Box(Modifier.fillMaxSize().hidePillsOnScroll()) {
        Box(Modifier.fillMaxSize().hazeSource(haze).background(paper)
            .graphicsLayer {
                alpha = enter.value.coerceIn(0f, 1f)
                translationY = (1f - enter.value) * 120f
            }
        ) {
            val grid = query.isNotBlank() || tab == 0 || tab == 3 ||
                (tab == 1 && album != null)
            if (grid) LazyVerticalGrid(
                GridCells.Fixed(cols), state = state,
                contentPadding = PaddingValues(top = 90.dp, bottom = 110.dp),
                horizontalArrangement = Arrangement.spacedBy(1.dp),
                verticalArrangement = Arrangement.spacedBy(1.dp),
                modifier = Modifier.fillMaxSize().pointerInput(Unit) {
                    awaitEachGesture {
                        awaitFirstDown(false, PointerEventPass.Initial)
                        var zoom = 1f
                        do {
                            val e = awaitPointerEvent(PointerEventPass.Initial)
                            if (e.changes.count { it.pressed } > 1) {
                                zoom *= e.calculateZoom()
                                val step = if (zoom > 1.25f) -1 else if (zoom < 0.8f) 1 else 0
                                if (step != 0) {
                                    level = (level + step).coerceIn(0, levels.lastIndex)
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    zoom = 1f
                                }
                                e.changes.forEach { it.consume() }
                            }
                        } while (e.changes.any { it.pressed })
                    }
                }
            ) {
                item(span = { GridItemSpan(maxLineSpan) }, key = "title") {
                    val title = when {
                        query.isNotBlank() -> "Search"
                        tab == 1 -> album?.trimEnd('/')?.substringAfterLast('/') ?: ""
                        tab == 3 -> filter
                        else -> "Pictures"
                    }
                    Text(title, fontSize = 28.sp, color = ink,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().graphicsLayer {
                            alpha = if (state.firstVisibleItemIndex > 0) 0f
                            else (1f - state.firstVisibleItemScrollOffset / 250f).coerceIn(0f, 1f)
                        }.padding(vertical = 36.dp))
                }
                items(rows,
                    key = { if (it is Media) it.id else it },
                    contentType = { it is Media },
                    span = { GridItemSpan(if (it is Media) 1 else maxLineSpan) }
                ) { row ->
                    if (row is Media) {
                        val on = row.uri in selected
                        val s by animateFloatAsState(if (on) 0.85f else 1f, label = "sel")
                        Box(Modifier.aspectRatio(1f).combinedClickable(
                            onClick = {
                                if (selected.isEmpty()) open(media.indexOf(row))
                                else toggle(row.uri)
                            },
                            onLongClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                toggle(row.uri)
                            })
                        ) {
                            Thumb(row, px, Modifier.fillMaxSize().graphicsLayer {
                                scaleX = s; scaleY = s
                            })
                            if (row.video && cols < 12) Text("▶", color = Color.White,
                                fontSize = 12.sp,
                                modifier = Modifier.align(Alignment.BottomStart).padding(6.dp))
                            if (on) Text("✓", color = Color.White,
                                modifier = Modifier.clip(CircleShape)
                                    .background(Color(0xFF3B82F6)).padding(horizontal = 4.dp))
                        }
                    } else Text(row as String, color = ink, fontSize = 15.sp,
                        modifier = Modifier.padding(12.dp, 14.dp, 12.dp, 10.dp))
                }
            } else if (tab == 1) LazyVerticalGrid(
                GridCells.Fixed(3),
                contentPadding = PaddingValues(12.dp, 100.dp, 12.dp, 110.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(albums.keys.toList(), key = { it }) { path ->
                    val list = albums.getValue(path)
                    Column(Modifier.bounce { album = path }) {
                        Thumb(list.first(), 320,
                            Modifier.aspectRatio(0.8f).clip(RoundedCornerShape(20.dp)))
                        Text(path.trimEnd('/').substringAfterLast('/'),
                            color = ink, fontSize = 14.sp, maxLines = 1)
                        Text("${list.size}", color = Color.Gray, fontSize = 12.sp)
                    }
                }
            } else Collections(media) { open(media.indexOf(it)) }
        }

        if (dark) {
            EdgeFade(haze, true, Modifier.align(Alignment.TopCenter))
            EdgeFade(haze, false, Modifier.align(Alignment.BottomCenter))
        } else Box(Modifier.fillMaxWidth().background(paper.copy(alpha = 0.9f))
            .statusBarsPadding())

        Row(Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(12.dp),
            verticalAlignment = Alignment.CenterVertically) {
            if (selected.isNotEmpty()) Row(Modifier.liquid(haze),
                verticalAlignment = Alignment.CenterVertically) {
                TextButton({ selected = emptySet() }) { Text("Cancel") }
                Text("${selected.size} selected", color = Color.White, fontSize = 14.sp)
                TextButton({ selected = shown.map { it.uri }.toSet() }) { Text("All") }
            } else Row(Modifier.liquid(haze),
                verticalAlignment = Alignment.CenterVertically) {
                if (searching) BasicTextField(query, { query = it },
                    Modifier.width(200.dp).padding(start = 18.dp),
                    singleLine = true,
                    textStyle = TextStyle(color = Color.White, fontSize = 16.sp),
                    cursorBrush = SolidColor(Color.White),
                    decorationBox = { field ->
                        if (query.isEmpty()) Text("Search", color = Color.LightGray)
                        field()
                    })
                IconButton({ searching = !searching; query = "" }) {
                    Icon(if (searching) Icons.Default.Close else Icons.Default.Search,
                        "Search", tint = Color.White)
                }
                Box {
                    IconButton({ more = true }) {
                        Icon(Icons.Default.MoreVert, "More", tint = Color.White)
                    }
                    DropdownMenu(more, { more = false }) {
                        DropdownMenuItem(
                            { Text(if (dark) "Dark mode: On" else "Dark mode: Off") },
                            { toggleDark(context); more = false })
                        DropdownMenuItem({ Text("Select all") }, {
                            selected = shown.map { it.uri }.toSet(); more = false
                        })
                        DropdownMenuItem({ Text("Grid size badlo") }, {
                            level = (level + 1) % levels.size; more = false
                        })
                        DropdownMenuItem({ Text("Recycle bin") }, {
                            bin = true; more = false
                        })
                    }
                }
            }
        }

        val bottom = Modifier.align(Alignment.BottomCenter)
            .navigationBarsPadding().padding(bottom = 10.dp)
        if (selected.isEmpty()) BottomBar(haze, tab, bottom) {
            if (it == 3) menu = true
            else { tab = it; album = null; searching = false; query = "" }
        } else Row(bottom.liquid(haze).padding(horizontal = 16.dp)) {
            TextButton({
                runCatching {
                    context.startActivity(Intent.createChooser(
                        Intent(Intent.ACTION_SEND_MULTIPLE).setType("*/*")
                            .putParcelableArrayListExtra(
                                Intent.EXTRA_STREAM, ArrayList(selected))
                            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Share"))
                }
            }) { Text("Share") }
            TextButton({
                runCatching {
                    val req = MediaStore.createTrashRequest(
                        context.contentResolver, selected.toList(), true)
                    trash.launch(IntentSenderRequest.Builder(req.intentSender).build())
                }
            }) { Text("Delete") }
        }

        if (menu) ModalBottomSheet({ menu = false }) {
            Row(Modifier.fillMaxWidth().padding(24.dp),
                horizontalArrangement = Arrangement.SpaceEvenly) {
                listOf("▶" to "Videos", "♡" to "Favourites", "🗑" to "Recycle bin")
                    .forEach { (icon, name) ->
                        Column(Modifier.bounce {
                            menu = false
                            if (name == "Recycle bin") bin = true
                            else { filter = name; tab = 3 }
                        }, horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(icon, fontSize = 26.sp)
                            Text(name, fontSize = 13.sp)
                        }
                    }
            }
        }
        if (bin) Box(Modifier.fillMaxSize().background(Color.Black).statusBarsPadding()) {
            MaterialTheme(darkColorScheme()) { RecycleBin { bin = false } }
        }
    }
}
