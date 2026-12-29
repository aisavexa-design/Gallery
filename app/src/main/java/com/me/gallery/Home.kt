package com.me.gallery

import android.text.format.DateUtils
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import coil.compose.AsyncImage
import java.text.SimpleDateFormat
import java.util.*

val glass = Color(0xD9333336)

fun label(time: Long, cols: Int): String {
    if (cols == 4 && DateUtils.isToday(time)) return "Today"
    if (cols == 4 && DateUtils.isToday(time + DateUtils.DAY_IN_MILLIS)) return "Yesterday"
    val f = when (cols) { 4 -> "d MMM yyyy"; 24 -> "yyyy"; else -> "MMM yyyy" }
    return SimpleDateFormat(f, Locale.getDefault()).format(Date(time))
}

@Composable
fun Home(media: List<Media>, open: (Int) -> Unit) {
    val levels = listOf(4, 7, 12, 24)
    var level by remember { mutableIntStateOf(0) }
    var tab by remember { mutableIntStateOf(0) }
    val cols = levels[level]
    val state = rememberLazyGridState()
    val haptic = LocalHapticFeedback.current
    val rows = remember(media, cols) {
        media.groupBy { label(it.date, cols) }
            .flatMap { (k, v) -> listOf<Any>(k) + v }
    }

    Box(Modifier.fillMaxSize().statusBarsPadding()) {
        if (tab == 0) LazyVerticalGrid(
            GridCells.Fixed(cols), state = state,
            contentPadding = PaddingValues(bottom = 110.dp),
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
                Text("Pictures", fontSize = 34.sp, textAlign = TextAlign.Center,
                    color = Color.White,
                    modifier = Modifier.fillMaxWidth().graphicsLayer {
                        alpha = if (state.firstVisibleItemIndex > 0) 0f
                        else (1f - state.firstVisibleItemScrollOffset / 300f).coerceIn(0f, 1f)
                    }.padding(vertical = 60.dp))
            }
            items(rows,
                key = { if (it is Media) it.id else it },
                span = { GridItemSpan(if (it is Media) 1 else maxLineSpan) }
            ) { row ->
                if (row is Media) Box(
                    Modifier.animateItem().aspectRatio(1f).clickable {
                        open(media.indexOf(row))
                    }
                ) {
                    AsyncImage(row.uri, null, Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop)
                    if (row.video && cols < 12) Text("▶", color = Color.White,
                        modifier = Modifier.align(Alignment.BottomStart).padding(4.dp))
                } else Text(row as String, color = Color.White, fontSize = 18.sp,
                    modifier = Modifier.animateItem().padding(14.dp))
            }
        } else Text("Ye tab agle phase mein", color = Color.Gray,
            modifier = Modifier.align(Alignment.Center))

        Row(Modifier.align(Alignment.BottomCenter).navigationBarsPadding()
            .padding(12.dp).clip(CircleShape).background(glass)
            .border(1.dp, Color(0x33FFFFFF), CircleShape).padding(4.dp)
        ) {
            listOf("Pictures", "Albums", "Collections", "Menu").forEachIndexed { i, t ->
                Text(t, color = Color.White, fontSize = 13.sp,
                    modifier = Modifier.clip(CircleShape)
                        .background(if (i == tab) Color(0x33FFFFFF) else Color.Transparent)
                        .clickable { tab = i }.padding(horizontal = 12.dp, vertical = 14.dp))
            }
        }
    }
}
