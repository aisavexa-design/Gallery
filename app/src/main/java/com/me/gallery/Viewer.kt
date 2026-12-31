package com.me.gallery

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import android.text.format.Formatter
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.pager.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.unit.*
import androidx.core.view.*
import coil.compose.AsyncImage
import coil.request.ImageRequest
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.*

var light by mutableStateOf(false)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Viewer(media: List<Media>, start: Int, onChanged: () -> Unit, close: () -> Unit) {
    if (media.isEmpty()) { LaunchedEffect(Unit) { close() }; return }
    val context = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val pager = rememberPagerState(start.coerceIn(0, media.lastIndex)) { media.size }
    val strip = rememberLazyListState()
    var bars by remember { mutableStateOf(true) }
    var info by remember { mutableStateOf(false) }
    var more by remember { mutableStateOf(false) }
    var slide by remember { mutableStateOf(false) }
    var playing by remember { mutableStateOf<Uri?>(null) }
    var turns by remember { mutableStateOf(emptyMap<Long, Int>()) }
    val current = media[pager.currentPage.coerceIn(0, media.lastIndex)]
    val bg by animateColorAsState(if (light) Color.White else Color.Black, label = "bg")
    val pill = if (light) Color(0xFFEDEDF0) else Color(0xFF1F1F22)
    val ink = if (light) Color.Black else Color.White
    val trash = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { if (it.resultCode == Activity.RESULT_OK) onChanged() }

    fun launch(i: Intent) {
        runCatching { context.startActivity(i) }.onFailure {
            Toast.makeText(context, "App nahi mila", Toast.LENGTH_SHORT).show()
        }
    }
    fun send() = Intent(Intent.ACTION_SEND)
        .setType(if (current.video) "video/*" else "image/*")
        .putExtra(Intent.EXTRA_STREAM, current.uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)

    LaunchedEffect(slide) {
        while (slide) {
            delay(3000)
            pager.animateScrollToPage((pager.currentPage + 1) % media.size)
        }
    }
    LaunchedEffect(pager.currentPage) {
        strip.animateScrollToItem((pager.currentPage - 3).coerceAtLeast(0))
    }
    DisposableEffect(bars, light) {
        val window = (view.context as Activity).window
        val c = WindowCompat.getInsetsController(window, view)
        c.isAppearanceLightStatusBars = light
        if (bars) c.show(WindowInsetsCompat.Type.systemBars())
        else c.hide(WindowInsetsCompat.Type.systemBars())
        onDispose {
            c.isAppearanceLightStatusBars = false
            c.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    Box(Modifier.fillMaxSize().background(bg)) {
        HorizontalPager(pager, key = { media[it].id }) { page ->
            val m = media[page]
            var scale by remember { mutableFloatStateOf(1f) }
            var offset by remember { mutableStateOf(Offset.Zero) }
            var img by remember { mutableStateOf(IntSize.Zero) }
            var job by remember { mutableStateOf<Job?>(null) }
            val turn = turns[m.id] ?: 0
            val angle by animateFloatAsState(turn * 90f, label = "rotate")

            fun limit(o: Offset, s: Float, box: IntSize): Offset {
                if (img.width <= 0 || img.height <= 0) return Offset.Zero
                val k = minOf(box.width.toFloat() / img.width,
                    box.height.toFloat() / img.height)
                val x = maxOf(0f, (img.width * k * s - box.width) / 2)
                val y = maxOf(0f, (img.height * k * s - box.height) / 2)
                return Offset(o.x.coerceIn(-x, x), o.y.coerceIn(-y, y))
            }
            fun animateTo(s: Float, o: Offset) {
                job?.cancel()
                val s0 = scale
                val o0 = offset
                job = scope.launch {
                    animate(0f, 1f, animationSpec = spring(0.85f, 350f)) { t, _ ->
                        scale = s0 + (s - s0) * t
                        offset = lerp(o0, o, t)
                    }
                }
            }
            LaunchedEffect(pager.settledPage) {
                if (pager.settledPage != page) { scale = 1f; offset = Offset.Zero }
            }

            Box(Modifier.fillMaxSize()
                .pointerInput(m.id) {
                    detectTapGestures(
                        onTap = {
                            if (slide) { slide = false; bars = true } else bars = !bars
                        },
                        onDoubleTap = { pos ->
                            if (scale > 1.05f) animateTo(1f, Offset.Zero)
                            else {
                                val c = pos - Offset(size.width / 2f, size.height / 2f)
                                bars = false
                                animateTo(3f, limit(c * -2f, 3f, size))
                            }
                        })
                }
                .pointerInput(m.id) {
                    awaitEachGesture {
                        awaitFirstDown(false)
                        job?.cancel()
                        var zoomed = false
                        var drag = Offset.Zero
                        do {
                            val e = awaitPointerEvent()
                            val fingers = e.changes.count { it.pressed }
                            if (fingers > 1 || (fingers == 1 && scale > 1.01f)) {
                                zoomed = true
                                val old = scale
                                scale = (old * e.calculateZoom()).coerceIn(0.7f, 8f)
                                val c = e.calculateCentroid() -
                                    Offset(size.width / 2f, size.height / 2f)
                                val moved = c - (c - offset) * (scale / old) +
                                    e.calculatePan()
                                offset = limit(moved, scale, size)
                                if (fingers > 1) bars = false
                                e.changes.forEach { if (it.positionChanged()) it.consume() }
                            } else if (fingers == 1 && !zoomed) {
                                drag += e.calculatePan()
                                if (kotlin.math.abs(drag.y) > viewConfiguration.touchSlop &&
                                    kotlin.math.abs(drag.y) > kotlin.math.abs(drag.x) * 1.5f
                                ) e.changes.forEach { it.consume() }
                            }
                        } while (e.changes.any { it.pressed })
                        if (scale < 1.05f) {
                            if (zoomed) animateTo(1f, Offset.Zero)
                            else if (kotlin.math.abs(drag.y) > kotlin.math.abs(drag.x) * 1.5f) {
                                if (drag.y < -150f) info = true
                                else if (drag.y > 250f) close()
                            }
                        }
                    }
                }
            ) {
                Box(Modifier.fillMaxSize().graphicsLayer {
                    var fit = 1f
                    if (turn % 2 == 1 && img.width > 0 && img.height > 0) {
                        val a = minOf(size.width / img.width, size.height / img.height)
                        val b = minOf(size.width / img.height, size.height / img.width)
                        fit = b / a
                    }
                    scaleX = scale * fit; scaleY = scale * fit
                    translationX = offset.x; translationY = offset.y
                    rotationZ = angle
                }) {
                    AsyncImage(m.uri, m.name, Modifier.fillMaxSize(), onSuccess = {
                        img = IntSize(it.result.drawable.intrinsicWidth,
                            it.result.drawable.intrinsicHeight)
                    })
                    val sharp by remember { derivedStateOf { scale > 1.5f } }
                    if (sharp && !m.video) AsyncImage(
                        ImageRequest.Builder(context).data(m.uri)
                            .size(4096, 4096).crossfade(false).build(),
                        null, Modifier.fillMaxSize())
                }
                if (m.video) Btn(Icons.Default.PlayArrow, Modifier.align(Alignment.Center)) {
                    playing = m.uri
                }
            }
        }

        AnimatedVisibility(bars, Modifier.align(Alignment.TopCenter),
            enter = fadeIn() + slideInVertically { -it / 2 },
            exit = fadeOut() + slideOutVertically { -it / 2 }
        ) {
            Column(Modifier.fillMaxWidth().statusBarsPadding().padding(12.dp),
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween) {
                    Btn(Icons.AutoMirrored.Filled.ArrowBack, pill = pill, ink = ink,
                        onClick = close)
                    Row(Modifier.clip(CircleShape).background(pill)) {
                        Act(Icons.Outlined.SlowMotionVideo, ink) {
                            slide = true; bars = false
                        }
                        Act(Icons.Outlined.Visibility, ink) {
                            launch(send().setPackage(
                                "com.google.android.googlequicksearchbox"))
                        }
                        Act(Icons.Outlined.ScreenRotation, ink) {
                            turns = turns + (current.id to (turns[current.id] ?: 0) + 1)
                        }
                        Act(if (light) Icons.Outlined.DarkMode
                            else Icons.Outlined.LightMode, ink) { light = !light }
                        Box {
                            Act(Icons.Default.MoreVert, ink) { more = true }
                            DropdownMenu(more, { more = false }) {
                                DropdownMenuItem({ Text("Wallpaper lagao") }, {
                                    more = false
                                    launch(Intent(Intent.ACTION_ATTACH_DATA)
                                        .setDataAndType(current.uri, "image/*")
                                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                                })
                                DropdownMenuItem({ Text("Details") }, {
                                    more = false; info = true
                                })
                            }
                        }
                    }
                }
                AutoEditButton(current)
            }
        }

        AnimatedVisibility(bars, Modifier.align(Alignment.BottomCenter),
            enter = fadeIn() + slideInVertically { it / 2 },
            exit = fadeOut() + slideOutVertically { it / 2 }
        ) {
            Column(Modifier.navigationBarsPadding(),
                horizontalAlignment = Alignment.CenterHorizontally) {
                LazyRow(state = strip, verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    items(media.size, key = { media[it].id }) { i ->
                        val on = i == pager.currentPage
                        Thumb(media[i], 96, Modifier
                            .size(if (on) 34.dp else 28.dp, if (on) 46.dp else 38.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .clickable { scope.launch { pager.scrollToPage(i) } })
                    }
                }
                Row(Modifier.padding(12.dp).fillMaxWidth(0.86f).clip(CircleShape)
                    .background(pill).padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly) {
                    Act(if (current.id.toString() in Favs.ids) Icons.Default.Favorite
                        else Icons.Default.FavoriteBorder, ink) {
                        Favs.toggle(context, current.id)
                    }
                    Act(Icons.Outlined.Edit, ink) {
                        launch(Intent.createChooser(Intent(Intent.ACTION_EDIT)
                            .setDataAndType(current.uri,
                                if (current.video) "video/*" else "image/*")
                            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Edit"))
                    }
                    Act(Icons.Outlined.Info, ink) { info = true }
                    Act(Icons.Outlined.Share, ink) {
                        launch(Intent.createChooser(send(), "Share"))
                    }
                    Act(Icons.Outlined.Delete, ink) {
                        runCatching {
                            val req = MediaStore.createTrashRequest(
                                context.contentResolver, listOf(current.uri), true)
                            trash.launch(IntentSenderRequest.Builder(req.intentSender).build())
                        }
                    }
                }
            }
        }

        if (info) ModalBottomSheet({ info = false }) {
            Column(Modifier.padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(DateFormat.getDateTimeInstance().format(Date(current.date)))
                Text(current.name)
                Text(current.path)
                Text(Formatter.formatFileSize(context, current.size) +
                    "  |  ${current.w} x ${current.h}")
            }
        }
        playing?.let { VideoDialog(it) { playing = null } }
    }
}

@Composable
private fun Act(icon: ImageVector, ink: Color, onClick: () -> Unit) {
    IconButton(onClick) { Icon(icon, null, tint = ink) }
}

@Composable
fun Btn(
    icon: ImageVector, modifier: Modifier = Modifier,
    pill: Color = glass, ink: Color = Color.White, onClick: () -> Unit
) {
    IconButton(onClick, modifier.clip(CircleShape).background(pill)) {
        Icon(icon, null, tint = ink)
    }
}
