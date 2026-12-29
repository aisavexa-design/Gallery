package com.me.gallery

import android.app.Activity
import android.content.Intent
import android.provider.MediaStore
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.pager.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.unit.dp
import androidx.core.view.*
import coil.compose.AsyncImage
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.launch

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
    val current = media[pager.currentPage.coerceIn(0, media.lastIndex)]
    val trash = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { if (it.resultCode == Activity.RESULT_OK) onChanged() }

    LaunchedEffect(pager.currentPage) {
        strip.animateScrollToItem((pager.currentPage - 3).coerceAtLeast(0))
    }
    DisposableEffect(bars) {
        val window = (view.context as Activity).window
        val c = WindowCompat.getInsetsController(window, view)
        if (bars) c.show(WindowInsetsCompat.Type.systemBars())
        else c.hide(WindowInsetsCompat.Type.systemBars())
        onDispose { c.show(WindowInsetsCompat.Type.systemBars()) }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        HorizontalPager(pager, key = { media[it].id }) { page ->
            val m = media[page]
            var scale by remember { mutableFloatStateOf(1f) }
            var offset by remember { mutableStateOf(Offset.Zero) }
            LaunchedEffect(pager.settledPage) {
                if (pager.settledPage != page) { scale = 1f; offset = Offset.Zero }
            }
            Box(Modifier.fillMaxSize()
                .pointerInput(Unit) {
                    var drag = 0f
                    detectVerticalDragGestures(
                        onDragStart = { drag = 0f },
                        onDragEnd = {
                            if (drag < -150f) info = true
                            else if (drag > 250f) close()
                        }
                    ) { _, dy -> drag += dy }
                }
                .pointerInput(Unit) {
                    detectTapGestures(
                        onTap = { bars = !bars },
                        onDoubleTap = {
                            scale = if (scale > 1f) 1f else 2.5f
                            offset = Offset.Zero
                        })
                }
                .pointerInput(Unit) {
                    awaitEachGesture {
                        awaitFirstDown(false)
                        do {
                            val e = awaitPointerEvent()
                            if (e.changes.count { it.pressed } > 1 || scale > 1f) {
                                scale = (scale * e.calculateZoom()).coerceIn(1f, 5f)
                                val x = size.width * (scale - 1) / 2
                                val y = size.height * (scale - 1) / 2
                                val p = offset + e.calculatePan()
                                offset = Offset(p.x.coerceIn(-x, x), p.y.coerceIn(-y, y))
                                e.changes.forEach { if (it.positionChanged()) it.consume() }
                            }
                        } while (e.changes.any { it.pressed })
                    }
                }
            ) {
                AsyncImage(m.uri, m.name, Modifier.fillMaxSize().graphicsLayer {
                    scaleX = scale; scaleY = scale
                    translationX = offset.x; translationY = offset.y
                })
                if (m.video) Btn(Icons.Default.PlayArrow, Modifier.align(Alignment.Center)) {
                    runCatching {
                        context.startActivity(Intent(Intent.ACTION_VIEW)
                            .setDataAndType(m.uri, "video/*")
                            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                    }
                }
            }
        }

        AnimatedVisibility(bars, Modifier.align(Alignment.TopCenter),
            enter = fadeIn() + slideInVertically { -it },
            exit = fadeOut() + slideOutVertically { -it }
        ) {
            Row(Modifier.fillMaxWidth().statusBarsPadding().padding(12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically) {
                Btn(Icons.AutoMirrored.Filled.ArrowBack, onClick = close)
                AutoEditButton(current)
            }
        }

        AnimatedVisibility(bars, Modifier.align(Alignment.BottomCenter),
            enter = fadeIn() + slideInVertically { it },
            exit = fadeOut() + slideOutVertically { it }
        ) {
            Column(Modifier.navigationBarsPadding(),
                horizontalAlignment = Alignment.CenterHorizontally) {
                LazyRow(state = strip,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    items(media.size, key = { media[it].id }) { i ->
                        Thumb(media[i], 96, Modifier
                            .size(if (i == pager.currentPage) 56.dp else 44.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .clickable { scope.launch { pager.scrollToPage(i) } })
                    }
                }
                Row(Modifier.padding(12.dp).clip(CircleShape).background(glass)
                    .padding(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                    Btn(if (current.id.toString() in Favs.ids) Icons.Default.Favorite
                        else Icons.Default.FavoriteBorder) {
                        Favs.toggle(context, current.id)
                    }
                    Btn(Icons.Default.Info) { info = true }
                    Btn(Icons.Default.Share) {
                        runCatching {
                            context.startActivity(Intent.createChooser(
                                Intent(Intent.ACTION_SEND)
                                    .setType(if (current.video) "video/*" else "image/*")
                                    .putExtra(Intent.EXTRA_STREAM, current.uri)
                                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Share"))
                        }
                    }
                    Btn(Icons.Default.Delete) {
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
    }
}

@Composable
fun Btn(icon: ImageVector, modifier: Modifier = Modifier, onClick: () -> Unit) {
    IconButton(onClick, modifier.clip(CircleShape).background(glass)) {
        Icon(icon, null, tint = Color.White)
    }
}
