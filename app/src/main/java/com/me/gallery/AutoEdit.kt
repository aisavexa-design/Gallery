package com.me.gallery

import android.content.ContentValues
import android.content.Context
import android.graphics.*
import android.net.Uri
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color as C
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.*
import androidx.compose.ui.unit.*
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.subject.SubjectSegmentation
import com.google.mlkit.vision.segmentation.subject.SubjectSegmenterOptions
import kotlin.math.*
import kotlinx.coroutines.*

var editing by mutableStateOf<Media?>(null)

@Composable
fun AutoEditButton(m: Media) {
    if (!m.video) Button({ editing = m }) { Text("✨ Auto Edit") }
}

class Model(
    val preview: Bitmap, val w: Int, val h: Int,
    val a: FloatArray, val b: FloatArray, val raw: IntArray,
    val focus: Float, val lo: Float, val hi: Float
)

private fun lum(p: Int) =
    (Color.red(p) * 0.299f + Color.green(p) * 0.587f + Color.blue(p) * 0.114f) / 255f

private fun smooth(x: Float): Float {
    val t = x.coerceIn(0f, 1f)
    return t * t * (3 - 2 * t)
}

private fun box(src: FloatArray, w: Int, h: Int, r: Int): FloatArray {
    val tmp = FloatArray(w * h)
    val out = FloatArray(w * h)
    for (y in 0 until h) {
        var s = 0f
        for (i in -r..r) s += src[y * w + i.coerceIn(0, w - 1)]
        for (x in 0 until w) {
            tmp[y * w + x] = s / (2 * r + 1)
            s += src[y * w + min(x + r + 1, w - 1)] - src[y * w + max(x - r, 0)]
        }
    }
    for (x in 0 until w) {
        var s = 0f
        for (i in -r..r) s += tmp[i.coerceIn(0, h - 1) * w + x]
        for (y in 0 until h) {
            out[y * w + x] = s / (2 * r + 1)
            s += tmp[min(y + r + 1, h - 1) * w + x] - tmp[max(y - r, 0) * w + x]
        }
    }
    return out
}

private fun sample(v: FloatArray, w: Int, h: Int, x: Float, y: Float): Float {
    val fx = (x * (w - 1)).coerceIn(0f, w - 1f)
    val fy = (y * (h - 1)).coerceIn(0f, h - 1f)
    val x0 = fx.toInt(); val y0 = fy.toInt()
    val x1 = min(x0 + 1, w - 1); val y1 = min(y0 + 1, h - 1)
    val dx = fx - x0
    val top = v[y0 * w + x0] * (1 - dx) + v[y0 * w + x1] * dx
    val bot = v[y1 * w + x0] * (1 - dx) + v[y1 * w + x1] * dx
    return top + (bot - top) * (fy - y0)
}

fun decode(c: Context, uri: Uri, maxPixels: Int): Bitmap {
    val bmp = ImageDecoder.decodeBitmap(
        ImageDecoder.createSource(c.contentResolver, uri)
    ) { d, info, _ ->
        d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        d.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
        val n = info.size.width.toFloat() * info.size.height
        if (n > maxPixels) {
            val k = sqrt(maxPixels / n)
            d.setTargetSize((info.size.width * k).toInt(), (info.size.height * k).toInt())
        }
    }
    return if (bmp.config == Bitmap.Config.ARGB_8888) bmp
    else bmp.copy(Bitmap.Config.ARGB_8888, false)
}

fun analyse(c: Context, uri: Uri): Model {
    val pre = decode(c, uri, 2_000_000)
    val mask = runCatching {
        val client = SubjectSegmentation.getClient(
            SubjectSegmenterOptions.Builder().enableForegroundConfidenceMask().build())
        try {
            Tasks.await(client.process(InputImage.fromBitmap(pre, 0))).foregroundConfidenceMask
        } finally { client.close() }
    }.getOrNull()

    val k = 512f / max(pre.width, pre.height)
    val w = max(1, (pre.width * k).toInt()); val h = max(1, (pre.height * k).toInt())
    val raw = IntArray(w * h)
    Bitmap.createScaledBitmap(pre, w, h, true).getPixels(raw, 0, w, 0, 0, w, h)
    val guide = FloatArray(w * h) { lum(raw[it]) }
    val p = FloatArray(w * h) {
        if (mask == null) 1f else mask.get(
            (it / w) * pre.height / h * pre.width + (it % w) * pre.width / w)
    }
    val mi = box(guide, w, h, 6); val mp = box(p, w, h, 6)
    val ii = box(FloatArray(w * h) { guide[it] * guide[it] }, w, h, 6)
    val ip = box(FloatArray(w * h) { guide[it] * p[it] }, w, h, 6)
    val a = FloatArray(w * h) { (ip[it] - mi[it] * mp[it]) / (ii[it] - mi[it] * mi[it] + 0.0004f) }
    val b = FloatArray(w * h) { mp[it] - a[it] * mi[it] }

    var focus = -1f
    if (mask != null) for (y in h - 1 downTo 0) {
        if ((0 until w).count { p[y * w + it] > 0.6f } > w / 50) {
            focus = y.toFloat() / h
            break
        }
    }
    val sorted = guide.copyOf().also { it.sort() }
    val lo = min(sorted[sorted.size / 100] * 255, 30f)
    val hi = max(sorted[sorted.size * 99 / 100] * 255, 225f)
    return Model(pre, w, h, box(a, w, h, 6), box(b, w, h, 6), raw, focus, lo, hi)
}

private fun background(m: Model, strength: Float): Array<FloatArray> {
    val n = m.w * m.h
    var weight = FloatArray(n) {
        val fg = (m.a[it] * lum(m.raw[it]) + m.b[it]).coerceIn(0f, 1f)
        (1 - fg) * (1 - fg) + 0.001f
    }
    var r = FloatArray(n) { Color.red(m.raw[it]) * weight[it] }
    var g = FloatArray(n) { Color.green(m.raw[it]) * weight[it] }
    var b = FloatArray(n) { Color.blue(m.raw[it]) * weight[it] }
    val radius = 1 + (strength * 7).toInt()
    repeat(3) {
        r = box(r, m.w, m.h, radius); g = box(g, m.w, m.h, radius)
        b = box(b, m.w, m.h, radius); weight = box(weight, m.w, m.h, radius)
    }
    for (i in 0 until n) { r[i] /= weight[i]; g[i] /= weight[i]; b[i] /= weight[i] }
    return arrayOf(r, g, b)
}

fun render(src: Bitmap, m: Model, strength: Float, glow: Float): Bitmap {
    val w = src.width; val h = src.height
    val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val bg = if (strength > 0 && m.focus >= 0) background(m, strength) else null
    val curve = FloatArray(256) {
        val x = ((it - m.lo) / (m.hi - m.lo)).coerceIn(0f, 1f)
        (x + 0.22f * (smooth(x) - x)) * 255
    }
    var top = 0
    while (top < h) {
        val rows = min(128, h - top)
        val from = max(top - 1, 0); val to = min(top + rows + 1, h)
        val input = IntArray(w * (to - from))
        src.getPixels(input, 0, w, 0, from, w, to - from)
        val result = IntArray(w * rows)
        for (j in 0 until rows) {
            val y = top + j
            val ny = y.toFloat() / h
            val d = ny - m.focus
            val depth = if (d < 0) smooth(-d / 0.3f) else smooth(d / 0.3f) * 0.6f
            val row = (y - from) * w
            for (x in 0 until w) {
                val i = row + x
                val p = input[i]
                val nx = x.toFloat() / w
                val fg = smooth((sample(m.a, m.w, m.h, nx, ny) * lum(p) +
                    sample(m.b, m.w, m.h, nx, ny) - 0.2f) / 0.6f)

                val l = input[max(i - 1, row)]
                val rt = input[min(i + 1, row + w - 1)]
                val up = input[if (i >= w) i - w else i]
                val dn = input[if (i + w < input.size) i + w else i]
                val edge = lum(p) - (lum(l) + lum(rt) + lum(up) + lum(dn)) / 4
                val sharp = if (abs(edge) > 0.012f) edge * 255 * (0.25f + 0.55f * fg) else 0f

                var r = curve[(Color.red(p) + sharp).toInt().coerceIn(0, 255)] * 0.982f
                var g = curve[(Color.green(p) + sharp).toInt().coerceIn(0, 255)]
                var b = curve[(Color.blue(p) + sharp).toInt().coerceIn(0, 255)] * 1.018f

                val cb = 128 - 0.169f * Color.red(p) - 0.331f * Color.green(p) + 0.5f * Color.blue(p)
                val cr = 128 + 0.5f * Color.red(p) - 0.419f * Color.green(p) - 0.081f * Color.blue(p)
                val skin = fg * smooth((15 - abs(cb - 105)) / 10f) *
                    smooth((22 - abs(cr - 152)) / 10f)
                val lift = skin * glow * 0.22f
                r += (255 - r) * lift; g += (255 - g) * lift; b += (255 - b) * lift * 1.15f

                val gray = r * 0.299f + g * 0.587f + b * 0.114f
                val sat = 1.1f - skin * (0.14f + glow * 0.1f)
                r = gray + (r - gray) * sat
                g = gray + (g - gray) * sat
                b = gray + (b - gray) * sat

                if (bg != null) {
                    val mix = (1 - fg) * depth
                    if (mix > 0.01f) {
                        fun far(c: Int) = curve[sample(bg[c], m.w, m.h, nx, ny)
                            .toInt().coerceIn(0, 255)]
                        r += (far(0) * 0.982f - r) * mix
                        g += (far(1) - g) * mix
                        b += (far(2) * 1.018f - b) * mix
                    }
                }
                result[j * w + x] = Color.rgb(r.toInt().coerceIn(0, 255),
                    g.toInt().coerceIn(0, 255), b.toInt().coerceIn(0, 255))
            }
        }
        out.setPixels(result, 0, w, 0, top, w, rows)
        top += rows
    }
    return out
}

private fun saveFull(c: Context, uri: Uri, m: Model, blur: Float, glow: Float): Boolean {
    var target: Uri? = null
    return runCatching {
        val done = render(decode(c, uri, 16_000_000), m, blur, glow)
        val values = ContentValues().apply {
            put("_display_name", "AutoEdit_${System.currentTimeMillis()}.jpg")
            put("mime_type", "image/jpeg")
            put("relative_path", "Pictures/AutoEdit")
        }
        target = c.contentResolver.insert(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)!!
        c.contentResolver.openOutputStream(target!!)!!.use {
            check(done.compress(Bitmap.CompressFormat.JPEG, 97, it))
        }
    }.onFailure { target?.let { c.contentResolver.delete(it, null, null) } }.isSuccess
}

@Composable
fun EditScreen(item: Media, close: (Boolean) -> Unit) {
    val d = LocalDensity.current
    CompositionLocalProvider(
        LocalDensity provides Density(d.density, minOf(d.fontScale, 1f))
    ) { EditContent(item, close) }
}

@Composable
private fun EditContent(item: Media, close: (Boolean) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var model by remember { mutableStateOf<Model?>(null) }
    var result by remember { mutableStateOf<Bitmap?>(null) }
    var failed by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var hold by remember { mutableStateOf(false) }
    var blur by remember { mutableFloatStateOf(0.5f) }
    var glow by remember { mutableFloatStateOf(0.4f) }
    var values by remember { mutableStateOf(0.5f to 0.4f) }

    BackHandler { if (!busy) close(false) }
    LaunchedEffect(item.uri) {
        model = withContext(Dispatchers.Default) {
            runCatching { analyse(context, item.uri) }.getOrNull()
        }
        failed = model == null
    }
    LaunchedEffect(model, values) {
        val m = model ?: return@LaunchedEffect
        result = withContext(Dispatchers.Default) {
            runCatching { render(m.preview, m, values.first, values.second) }.getOrNull()
        }
    }

    Column(Modifier.fillMaxSize().background(C.Black)
        .pointerInput(Unit) { detectTapGestures { } }
        .statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton({ close(false) }, enabled = !busy) { Text("Cancel", color = C.White) }
            Text("✨ Auto Edit", color = C.White, fontSize = 16.sp)
            Button({
                val m = model ?: return@Button
                busy = true
                scope.launch {
                    val ok = withContext(Dispatchers.Default) {
                        saveFull(context, item.uri, m, values.first, values.second)
                    }
                    Toast.makeText(context, if (ok) "Save ho gayi" else "Save fail hua",
                        Toast.LENGTH_SHORT).show()
                    busy = false
                    if (ok) close(true)
                }
            }, enabled = result != null && !busy) { Text("Save") }
        }
        Box(Modifier.weight(1f).fillMaxWidth().pointerInput(Unit) {
            detectTapGestures(onPress = { hold = true; tryAwaitRelease(); hold = false })
        }, contentAlignment = Alignment.Center) {
            val shown = if (hold) model?.preview else result
            if (shown != null) Image(shown.asImageBitmap(), null, Modifier.fillMaxSize())
            else if (failed) Text("Edit nahi ho paya", color = C.White)
            if (busy || (shown == null && !failed)) CircularProgressIndicator()
        }
        Column(Modifier.padding(12.dp).clip(RoundedCornerShape(28.dp))
            .background(C(0xFF1C1C1E)).padding(horizontal = 20.dp, vertical = 10.dp)) {
            Text("Original dekhne ke liye photo dabakar rakho",
                color = C.Gray, fontSize = 11.sp)
            if (model != null && model!!.focus < 0) Text(
                "Subject nahi mila, blur band hai", color = C.Yellow, fontSize = 12.sp)
            Text("Background blur", color = C.White, fontSize = 13.sp)
            Slider(blur, { blur = it }, enabled = !busy,
                onValueChangeFinished = { values = blur to glow })
            Text("Skin glow", color = C.White, fontSize = 13.sp)
            Slider(glow, { glow = it }, enabled = !busy,
                onValueChangeFinished = { values = blur to glow })
        }
    }
}
