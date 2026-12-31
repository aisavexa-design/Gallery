package com.me.gallery

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.MediaStore
import android.view.TextureView
import android.widget.Toast
import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.*
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.*
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.media3.common.*
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.*

private var muted by mutableStateOf(true)
private val shade = Color(0xCC1F1F22)

private fun time(ms: Long) = "%02d:%02d".format(ms / 60000, ms / 1000 % 60)

private fun <T> frames(c: Context, uri: Uri, block: (MediaMetadataRetriever) -> T): T? {
    val r = MediaMetadataRetriever()
    return try { r.setDataSource(c, uri); block(r) }
    catch (e: Exception) { null }
    finally { r.release() }
}

private fun savePhoto(c: Context, b: Bitmap): Boolean = runCatching {
    val values = ContentValues().apply {
        put("_display_name", "Frame_${System.currentTimeMillis()}.jpg")
        put("mime_type", "image/jpeg")
        put("relative_path", "Pictures/Frames")
    }
    val uri = c.contentResolver.insert(
        MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)!!
    c.contentResolver.openOutputStream(uri)!!.use {
        check(b.compress(Bitmap.CompressFormat.JPEG, 95, it))
    }
}.isSuccess

@Composable
fun InlineVideo(m: Media, active: Boolean, bars: Boolean) {
    if (!active) return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val player = remember {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(m.uri))
            repeatMode = Player.REPEAT_MODE_ONE
            volume = if (muted) 0f else 1f
            prepare()
            play()
        }
    }
    var ratio by remember { mutableFloatStateOf(0f) }
    var pos by remember { mutableLongStateOf(0L) }
    var length by remember { mutableLongStateOf(0L) }
    var running by remember { mutableStateOf(true) }
    var thumbs by remember { mutableStateOf(emptyList<Bitmap>()) }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onVideoSizeChanged(s: VideoSize) {
                if (s.height > 0) ratio = s.width * s.pixelWidthHeightRatio / s.height
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener); player.release() }
    }
    LifecycleResumeEffect(player) { onPauseOrDispose { player.pause() } }
    LaunchedEffect(player) {
        while (true) {
            pos = player.currentPosition
            length = player.duration.coerceAtLeast(0)
            running = player.playWhenReady
            delay(100)
        }
    }
    LaunchedEffect(m.uri) {
        thumbs = withContext(Dispatchers.IO) {
            frames(context, m.uri) { r ->
                val d = r.extractMetadata(
                    MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toLong()
                (0 until 10).mapNotNull {
                    r.getScaledFrameAtTime(d * 100 * it,
                        MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 96, 160)
                }
            } ?: emptyList()
        }
    }

    Box(Modifier.fillMaxSize()) {
        if (ratio > 0f) AndroidView(
            factory = { TextureView(it).also { v -> player.setVideoTextureView(v) } },
            modifier = Modifier.align(Alignment.Center).aspectRatio(ratio))

        AnimatedVisibility(bars, Modifier.align(Alignment.BottomCenter),
            enter = fadeIn(), exit = fadeOut()) {
            Column(Modifier.navigationBarsPadding()
                .padding(start = 16.dp, end = 16.dp, bottom = 132.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically) {
                    Round(Icons.Default.CenterFocusStrong) {
                        val at = player.currentPosition
                        scope.launch {
                            val ok = withContext(Dispatchers.IO) {
                                val b = frames(context, m.uri) {
                                    it.getFrameAtTime(at * 1000,
                                        MediaMetadataRetriever.OPTION_CLOSEST)
                                }
                                b != null && savePhoto(context, b)
                            }
                            Toast.makeText(context,
                                if (ok) "Frame save ho gaya" else "Save fail hua",
                                Toast.LENGTH_SHORT).show()
                        }
                    }
                    Row(Modifier.clip(CircleShape).background(shade)
                        .clickable {
                            if (player.playWhenReady) player.pause() else player.play()
                        }.padding(16.dp, 8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Icon(if (running) Icons.Default.Pause else Icons.Default.PlayArrow,
                            "Play", Modifier.size(18.dp), tint = Color.White)
                        Text("  ${time(pos)} / ${time(length)}",
                            color = Color.White, fontSize = 13.sp)
                    }
                    Round(if (muted) Icons.AutoMirrored.Filled.VolumeOff
                          else Icons.AutoMirrored.Filled.VolumeUp) {
                        muted = !muted
                        player.volume = if (muted) 0f else 1f
                    }
                }
                Box(Modifier.fillMaxWidth().height(40.dp).clip(RoundedCornerShape(8.dp))
                    .background(shade)
                    .pointerInput(Unit) {
                        detectTapGestures {
                            player.seekTo((it.x / size.width * player.duration
                                .coerceAtLeast(0)).toLong())
                        }
                    }
                    .pointerInput(Unit) {
                        detectHorizontalDragGestures { change, _ ->
                            change.consume()
                            val f = (change.position.x / size.width).coerceIn(0f, 1f)
                            player.seekTo((f * player.duration.coerceAtLeast(0)).toLong())
                        }
                    }
                ) {
                    Row(Modifier.fillMaxSize()) {
                        thumbs.forEach {
                            Image(it.asImageBitmap(), null,
                                Modifier.weight(1f).fillMaxHeight(),
                                contentScale = ContentScale.Crop)
                        }
                    }
                    BoxWithConstraints(Modifier.fillMaxSize()) {
                        val f = if (length > 0) pos.toFloat() / length else 0f
                        Box(Modifier.offset(x = (maxWidth - 3.dp) * f.coerceIn(0f, 1f))
                            .width(3.dp).fillMaxHeight().background(Color.White))
                    }
                }
            }
        }
    }
}

@Composable
private fun Round(icon: ImageVector, onClick: () -> Unit) {
    IconButton(onClick, Modifier.clip(CircleShape).background(shade)) {
        Icon(icon, null, Modifier.size(20.dp), tint = Color.White)
    }
}

@Composable
fun VideoDialog(uri: Uri, close: () -> Unit) {
    Dialog(close, DialogProperties(usePlatformDefaultWidth = false)) {
        val context = LocalContext.current
        val player = remember {
            ExoPlayer.Builder(context).build().apply {
                setMediaItem(MediaItem.fromUri(uri)); prepare(); play()
            }
        }
        DisposableEffect(Unit) { onDispose { player.release() } }
        LifecycleResumeEffect(Unit) { onPauseOrDispose { player.pause() } }
        AndroidView(factory = { PlayerView(it).apply { this.player = player } },
            modifier = Modifier.fillMaxSize().background(Color.Black))
    }
}
