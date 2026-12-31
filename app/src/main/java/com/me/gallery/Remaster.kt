package com.me.gallery

import android.app.Activity
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color as A
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.*
import androidx.compose.ui.unit.*
import androidx.core.view.WindowCompat
import kotlin.math.abs
import kotlinx.coroutines.*

var dark by mutableStateOf(true)
val ink get() = if (dark) Color.White else Color.Black
val paper get() = if (dark) Color.Black else Color.White

@Composable
fun ThemeSync() {
    val context = LocalContext.current
    val view = LocalView.current
    LaunchedEffect(Unit) {
        dark = context.getSharedPreferences("ui", 0).getBoolean("dark", true)
    }
    val isDark = dark
    SideEffect {
        val c = WindowCompat.getInsetsController((view.context as Activity).window, view)
        c.isAppearanceLightStatusBars = !isDark
        c.isAppearanceLightNavigationBars = !isDark
    }
}

fun toggleDark(c: Context) {
    dark = !dark
    c.getSharedPreferences("ui", 0).edit().putBoolean("dark", dark).apply()
}

fun Modifier.immersive(bars: Boolean): Modifier = composed {
    val k by animateFloatAsState(if (bars) 1f else 0f, tween(280), label = "full")
    padding(top = (104 * k).dp, bottom = (140 * k).dp)
}

var remastering by mutableStateOf<Media?>(null)

@Composable
fun RemasterButton(m: Media) {
    if (!m.video) Button({ remastering = m }) { Text("✦ Remaster") }
}

private fun remaster(src: Bitmap): Bitmap {
    val w = src.width; val h = src.height
    val px = IntArray(w * h)
    src.getPixels(px, 0, w, 0, 0, w, h)
    val clean = IntArray(w * h)
    val hist = IntArray(256)
    for (y in 0 until h) for (x in 0 until w) {
        val p = px[y * w + x]
        var r = 0; var g = 0; var b = 0; var n = 0
        for (j in maxOf(y - 2, 0)..minOf(y + 2, h - 1))
            for (i in maxOf(x - 2, 0)..minOf(x + 2, w - 1)) {
                val q = px[j * w + i]
                if (abs(A.red(q) - A.red(p)) + abs(A.green(q) - A.green(p)) +
                    abs(A.blue(q) - A.blue(p)) < 48) {
                    r += A.red(q); g += A.green(q); b += A.blue(q); n++
                }
            }
        clean[y * w + x] = A.rgb(r / n, g / n, b / n)
        hist[(r * 3 + g * 6 + b) / (n * 10)]++
    }
    fun level(f: Float): Int {
        var s = 0
        for (i in 0..255) { s += hist[i]; if (s >= w * h * f) return i }
        return 255
    }
    val lo = minOf(level(0.005f), 30)
    val hi = maxOf(level(0.995f), 225)
    fun lum(p: Int) = (A.red(p) * 3 + A.green(p) * 6 + A.blue(p)) / 10
    for (y in 0 until h) for (x in 0 until w) {
        val i = y * w + x
        val p = clean[i]
        val around = (lum(clean[if (x > 0) i - 1 else i]) +
            lum(clean[if (x < w - 1) i + 1 else i]) +
            lum(clean[if (y > 0) i - w else i]) +
            lum(clean[if (y < h - 1) i + w else i])) / 4
        val edge = (lum(p) - around).coerceIn(-30, 30) * 0.9f
        fun tone(v: Int) = ((v + edge - lo) * 255 / (hi - lo)).coerceIn(0f, 255f)
        val r = tone(A.red(p)); val g = tone(A.green(p)); val b = tone(A.blue(p))
        val gray = r * 0.3f + g * 0.6f + b * 0.1f
        fun vivid(v: Float) = (gray + (v - gray) * 1.12f).toInt().coerceIn(0, 255)
        px[i] = A.rgb(vivid(r), vivid(g), vivid(b))
    }
    return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
}

@Composable
fun RemasterScreen(m: Media, close: (Boolean) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var images by remember { mutableStateOf<Pair<Bitmap, Bitmap>?>(null) }
    var split by remember { mutableFloatStateOf(0.5f) }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }

    BackHandler { if (!busy) close(false) }
    LaunchedEffect(m.uri) {
        images = withContext(Dispatchers.Default) {
            runCatching {
                val b = decode(context, m.uri, 2_000_000)
                b to remaster(b)
            }.getOrNull()
        }
        failed = images == null
    }
    Column(Modifier.fillMaxSize().background(Color.Black)
        .pointerInput(Unit) { detectTapGestures { } }
        .statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(8.dp),
            horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton({ close(false) }, enabled = !busy) { Text("‹ Back") }
            Button({
                busy = true
                scope.launch {
                    val ok = withContext(Dispatchers.Default) {
                        runCatching {
                            val out = remaster(decode(context, m.uri, 8_000_000))
                            val values = ContentValues().apply {
                                put("_display_name",
                                    "Remaster_${System.currentTimeMillis()}.jpg")
                                put("mime_type", "image/jpeg")
                                put("relative_path", "Pictures/Remaster")
                            }
                            val uri = context.contentResolver.insert(
                                MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)!!
                            context.contentResolver.openOutputStream(uri)!!.use {
                                check(out.compress(Bitmap.CompressFormat.JPEG, 97, it))
                            }
                        }.isSuccess
                    }
                    Toast.makeText(context, if (ok) "Save ho gayi" else "Save fail hua",
                        Toast.LENGTH_SHORT).show()
                    busy = false
                    if (ok) close(true)
                }
            }, enabled = images != null && !busy) { Text("Save") }
        }
        Box(Modifier.weight(1f).fillMaxWidth()
            .pointerInput(Unit) {
                detectHorizontalDragGestures { c, _ ->
                    c.consume()
                    split = (c.position.x / size.width).coerceIn(0f, 1f)
                }
            }, contentAlignment = Alignment.Center) {
            images?.let { (before, after) ->
                Image(before.asImageBitmap(), null, Modifier.fillMaxSize())
                Image(after.asImageBitmap(), null, Modifier.fillMaxSize()
                    .drawWithContent {
                        val x = size.width * split
                        clipRect(left = x) { this@drawWithContent.drawContent() }
                        drawLine(Color.White, Offset(x, 0f), Offset(x, size.height), 4f)
                    })
                Text("Before  |  After", color = Color.White,
                    modifier = Modifier.align(Alignment.TopCenter)
                        .background(Color(0x99000000)).padding(12.dp, 4.dp))
            }
            if (failed) Text("Remaster nahi ho paya", color = Color.White)
            if (busy || (images == null && !failed)) Column(
                horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator()
                Text("Remastering picture…", color = Color.White)
            }
        }
    }
}
