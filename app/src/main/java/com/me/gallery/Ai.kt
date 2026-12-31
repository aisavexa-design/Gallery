package com.me.gallery

import android.content.ContentValues
import android.content.Context
import android.graphics.*
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color as C
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.*
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.*
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.*
import kotlinx.coroutines.*
import org.tensorflow.lite.Interpreter

private class Spot(val x: Float, val y: Float, val rx: Float, val ry: Float) {
    fun weight(px: Float, py: Float): Float {
        val u = (px - x) / rx; val v = (py - y) / ry
        return ((1.3f - sqrt(u * u + v * v)) / 0.5f).coerceIn(0f, 1f)
    }
}

private class Ai(
    val map: ByteArray, val w: Int, val h: Int,
    val faces: List<Spot>, val eyes: List<Spot>
)

private fun luma(p: Int) =
    (Color.red(p) * 3 + Color.green(p) * 6 + Color.blue(p)) / 10f

private fun direct(n: Int) = ByteBuffer.allocateDirect(n).order(ByteOrder.nativeOrder())

private fun analyseAi(c: Context, small: Bitmap): Ai {
    val w = small.width; val h = small.height
    val px = IntArray(w * h)
    small.getPixels(px, 0, w, 0, 0, w, h)
    val map = ByteArray(w * 2 * h * 2)
    val bytes = c.assets.open("sr.tflite").readBytes()
    val model = Interpreter(direct(bytes.size).apply { put(bytes); rewind() },
        Interpreter.Options().setNumThreads(4))
    val planar = model.getInputTensor(0).shape()[1] == 3
    val input = direct(128 * 128 * 3 * 4)
    val output = direct(512 * 512 * 3 * 4)
    val lum = FloatArray(512 * 512)
    for (ty in 0 until h step 112) for (tx in 0 until w step 112) {
        input.rewind()
        for (i in 0 until 128 * 128 * 3) {
            val pixel = if (planar) i % (128 * 128) else i / 3
            val channel = if (planar) i / (128 * 128) else i % 3
            val x = (tx - 8 + pixel % 128).coerceIn(0, w - 1)
            val y = (ty - 8 + pixel / 128).coerceIn(0, h - 1)
            input.putFloat((px[y * w + x] shr (16 - channel * 8) and 255) / 255f)
        }
        input.rewind(); output.rewind()
        model.run(input, output)
        output.rewind()
        val f = output.asFloatBuffer()
        val n = 512 * 512
        for (i in 0 until n) {
            val r = if (planar) f.get(i) else f.get(i * 3)
            val g = if (planar) f.get(n + i) else f.get(i * 3 + 1)
            val b = if (planar) f.get(2 * n + i) else f.get(i * 3 + 2)
            lum[i] = (r * 0.3f + g * 0.6f + b * 0.1f).coerceIn(0f, 1f) * 255
        }
        for (j in ty * 2 until min((ty + 112) * 2, h * 2))
            for (i in tx * 2 until min((tx + 112) * 2, w * 2)) {
                val a = ((j - ty * 2) * 2 + 32) * 512 + (i - tx * 2) * 2 + 32
                val high = lum[a] -
                    (lum[a - 3] + lum[a + 3] + lum[a - 1536] + lum[a + 1536]) / 4
                map[j * w * 2 + i] = high.coerceIn(-40f, 40f).toInt().toByte()
            }
    }
    model.close()

    val faces = ArrayList<Spot>(); val eyes = ArrayList<Spot>()
    runCatching {
        val detector = FaceDetection.getClient(FaceDetectorOptions.Builder()
            .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL).build())
        Tasks.await(detector.process(InputImage.fromBitmap(small, 0))).forEach { face ->
            val box = face.boundingBox
            faces += Spot(box.exactCenterX() / w, box.exactCenterY() / h,
                box.width() * 0.5f / w, box.height() * 0.55f / h)
            listOf(FaceLandmark.LEFT_EYE, FaceLandmark.RIGHT_EYE).forEach { type ->
                face.getLandmark(type)?.position?.let {
                    eyes += Spot(it.x / w, it.y / h,
                        box.width() * 0.11f / w, box.height() * 0.07f / h)
                }
            }
        }
        detector.close()
    }
    return Ai(map, w * 2, h * 2, faces, eyes)
}

private fun paint(src: Bitmap, ai: Ai, detail: Float, light: Float, warm: Float): Bitmap {
    val w = src.width; val h = src.height
    val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val rows = IntArray(w * 3)
    val line = IntArray(w)
    for (y in 0 until h) {
        for (k in 0..2) src.getPixels(rows, k * w, w, 0, (y + k - 1).coerceIn(0, h - 1), w, 1)
        val ny = y.toFloat() / h
        for (x in 0 until w) {
            val nx = x.toFloat() / w
            val p = rows[w + x]
            var face = 0f; var eye = 0f
            for (s in ai.faces) face = max(face, s.weight(nx, ny))
            for (s in ai.eyes) eye = max(eye, s.weight(nx, ny))
            val edge = luma(p) - (luma(rows[x]) + luma(rows[2 * w + x]) +
                luma(rows[w + max(x - 1, 0)]) + luma(rows[w + min(x + 1, w - 1)])) / 4
            val high = ai.map[(ny * ai.h).toInt() * ai.w + (nx * ai.w).toInt()]
            val add = (high * 0.9f + edge.coerceIn(-25f, 25f) * 0.7f) *
                detail * (1f + eye * 0.6f)
            val dim = 1f - luma(p) / 255f
            val lift = add + face * light * 70f * dim * dim
            var r = (Color.red(p) + lift - 6) * 1.045f
            var g = (Color.green(p) + lift - 6) * 1.045f
            var b = (Color.blue(p) + lift - 6) * 1.045f
            r *= 1f + warm * 0.05f - face * 0.025f
            b *= 1f - warm * 0.05f + face * 0.02f
            val gray = r * 0.3f + g * 0.6f + b * 0.1f
            val sat = 1.14f - face * 0.08f
            fun fix(v: Float) = (gray + (v - gray) * sat).toInt().coerceIn(0, 255)
            line[x] = Color.rgb(fix(r), fix(g), fix(b))
        }
        out.setPixels(line, 0, w, 0, y, w, 1)
    }
    return out
}

private fun sized(c: Context, m: Media, pixels: Int): Bitmap {
    val src = decode(c, m.uri, pixels)
    val k = min(2.5f, sqrt(pixels.toFloat() / (src.width * src.height)))
    return if (k <= 1.05f) src else Bitmap.createScaledBitmap(
        src, (src.width * k).toInt(), (src.height * k).toInt(), true)
}

@Composable
fun AiRemaster(m: Media, close: (Boolean) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var data by remember { mutableStateOf<Pair<Bitmap, Ai>?>(null) }
    var result by remember { mutableStateOf<Bitmap?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var detail by remember { mutableFloatStateOf(0.6f) }
    var light by remember { mutableFloatStateOf(0.5f) }
    var warm by remember { mutableFloatStateOf(0.5f) }
    var values by remember { mutableStateOf(Triple(0.6f, 0.5f, 0.5f)) }
    var split by remember { mutableFloatStateOf(0.5f) }
    var scale by remember { mutableFloatStateOf(1f) }
    var move by remember { mutableStateOf(Offset.Zero) }

    BackHandler { if (!busy) close(false) }
    LaunchedEffect(m.uri) {
        withContext(Dispatchers.Default) {
            runCatching {
                val ai = analyseAi(context, decode(context, m.uri, 1_500_000))
                sized(context, m, 4_000_000) to ai
            }
        }.onSuccess { data = it }.onFailure { error = it.message ?: "Error" }
    }
    LaunchedEffect(data, values) {
        val d = data ?: return@LaunchedEffect
        result = withContext(Dispatchers.Default) {
            runCatching {
                paint(d.first, d.second, values.first, values.second, values.third - 0.5f)
            }.getOrNull()
        }
    }

    Column(Modifier.fillMaxSize().background(C.Black)
        .pointerInput(Unit) { detectTapGestures { } }
        .statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(8.dp),
            horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton({ close(false) }, enabled = !busy) { Text("‹ Back") }
            Button({
                val d = data ?: return@Button
                busy = true
                scope.launch {
                    val ok = withContext(Dispatchers.Default) {
                        runCatching {
                            val big = paint(sized(context, m, 12_000_000), d.second,
                                values.first, values.second, values.third - 0.5f)
                            val info = ContentValues().apply {
                                put("_display_name", "AI_${System.currentTimeMillis()}.jpg")
                                put("mime_type", "image/jpeg")
                                put("relative_path", "Pictures/Remaster")
                            }
                            val uri = context.contentResolver.insert(
                                MediaStore.Images.Media.EXTERNAL_CONTENT_URI, info)!!
                            context.contentResolver.openOutputStream(uri)!!.use {
                                check(big.compress(Bitmap.CompressFormat.JPEG, 100, it))
                            }
                        }.isSuccess
                    }
                    Toast.makeText(context, if (ok) "Save ho gayi" else "Save fail hua",
                        Toast.LENGTH_SHORT).show()
                    busy = false
                    if (ok) close(true)
                }
            }, enabled = result != null && !busy) { Text("Save") }
        }
        Box(Modifier.weight(1f).fillMaxWidth().clipToBounds()
            .pointerInput(Unit) {
                detectTapGestures(onDoubleTap = {
                    scale = if (scale > 1f) 1f else 3f
                    move = Offset.Zero
                })
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(false)
                    val mid = size.width / 2f
                    val line = (split * size.width - mid) * scale + mid + move.x
                    val onLine = abs(down.position.x - line) < 60f
                    do {
                        val e = awaitPointerEvent()
                        val pan = e.calculatePan()
                        if (e.changes.count { it.pressed } > 1 || pan.getDistance() > 2f) {
                            if (e.changes.count { it.pressed } == 1 && onLine) {
                                val x = e.changes.first().position.x
                                split = (((x - mid - move.x) / scale + mid) / size.width)
                                    .coerceIn(0f, 1f)
                            } else {
                                scale = (scale * e.calculateZoom()).coerceIn(1f, 8f)
                                val mx = size.width * (scale - 1) / 2
                                val my = size.height * (scale - 1) / 2
                                val n = move + pan
                                move = Offset(n.x.coerceIn(-mx, mx), n.y.coerceIn(-my, my))
                            }
                            e.changes.forEach { it.consume() }
                        }
                    } while (e.changes.any { it.pressed })
                }
            }, contentAlignment = Alignment.Center) {
            val before = data?.first
            val after = result
            if (before != null && after != null) Box(Modifier.fillMaxSize().graphicsLayer {
                scaleX = scale; scaleY = scale
                translationX = move.x; translationY = move.y
            }) {
                Image(before.asImageBitmap(), null, Modifier.fillMaxSize())
                Image(after.asImageBitmap(), null, Modifier.fillMaxSize().drawWithContent {
                    val x = size.width * split
                    clipRect(left = x) { this@drawWithContent.drawContent() }
                    drawLine(C.White, Offset(x, 0f), Offset(x, size.height), 4f / scale)
                })
            }
            if (error != null) Text("Remaster fail: $error", color = C.White)
            else if (after == null || busy) Column(
                horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator()
                Text("Remastering picture…", color = C.White)
            }
        }
        Column(Modifier.padding(horizontal = 20.dp)) {
            val apply = { values = Triple(detail, light, warm) }
            Text("Detail", color = C.White, fontSize = 12.sp)
            Slider(detail, { detail = it }, onValueChangeFinished = apply)
            Text("Face light", color = C.White, fontSize = 12.sp)
            Slider(light, { light = it }, onValueChangeFinished = apply)
            Text("Warmth", color = C.White, fontSize = 12.sp)
            Slider(warm, { warm = it }, onValueChangeFinished = apply)
        }
    }
}
