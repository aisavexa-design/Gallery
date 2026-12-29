package com.me.gallery

import android.content.ContentValues
import android.content.Context
import android.graphics.*
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color as C
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.subject.SubjectSegmentation
import com.google.mlkit.vision.segmentation.subject.SubjectSegmenterOptions
import java.nio.FloatBuffer
import kotlinx.coroutines.*
import kotlin.math.*

class Prep(val before: Bitmap, val after: Bitmap, val mask: FloatBuffer?)

@Composable
fun AutoEditButton(m: Media) {
    var open by remember { mutableStateOf(false) }
    if (!m.video) Button({ open = true }) { Text("✨ Auto Edit") }
    if (open) Dialog({ open = false },
        DialogProperties(usePlatformDefaultWidth = false)) {
        EditScreen(m) { open = false }
    }
}

@Composable
fun EditScreen(m: Media, close: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var prep by remember { mutableStateOf<Prep?>(null) }
    var result by remember { mutableStateOf<Bitmap?>(null) }
    var failed by remember { mutableStateOf(false) }
    var strength by remember { mutableFloatStateOf(0.5f) }
    var applied by remember { mutableFloatStateOf(0.5f) }
    var before by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }

    LaunchedEffect(m.uri) {
        prep = withContext(Dispatchers.Default) {
            runCatching { prepare(context, m.uri) }.getOrNull()
        }
        failed = prep == null
    }
    LaunchedEffect(prep, applied) {
        val p = prep ?: return@LaunchedEffect
        result = null
        result = withContext(Dispatchers.Default) { compose(p, applied) }
    }

    Column(Modifier.fillMaxSize().background(C.Black).systemBarsPadding().padding(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            val shown = if (before) prep?.before else result
            if (shown != null) Image(shown.asImageBitmap(), null, Modifier.fillMaxSize())
            else if (failed) Text("Photo edit nahi ho payi", color = C.White)
            else CircularProgressIndicator()
        }
        if (prep != null && prep?.mask == null) Text(
            "AI model abhi ready nahi, sirf light/colour adjust hua. " +
            "Internet on karke thodi der baad try karo.", color = C.Yellow)
        if (prep?.mask != null) {
            Text("Background blur", color = C.White)
            Slider(strength, { strength = it }, onValueChangeFinished = { applied = strength })
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(close) { Text("Cancel") }
            OutlinedButton({ before = !before }) { Text(if (before) "After" else "Before") }
            Button({
                val b = result ?: return@Button
                saving = true
                scope.launch {
                    val ok = withContext(Dispatchers.IO) { save(context, b) }
                    Toast.makeText(context,
                        if (ok) "Pictures/AutoEdit mein save hui" else "Save fail hua",
                        Toast.LENGTH_SHORT).show()
                    saving = false
                    if (ok) close()
                }
            }, enabled = result != null && !saving) { Text("Save copy") }
        }
    }
}

fun prepare(c: Context, uri: Uri): Prep {
    val raw = ImageDecoder.decodeBitmap(
        ImageDecoder.createSource(c.contentResolver, uri)
    ) { d, info, _ ->
        d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        val big = max(info.size.width, info.size.height)
        if (big > 2048) d.setTargetSize(
            info.size.width * 2048 / big, info.size.height * 2048 / big)
    }
    val src = raw.copy(Bitmap.Config.ARGB_8888, false)
    val mask = runCatching {
        val client = SubjectSegmentation.getClient(
            SubjectSegmenterOptions.Builder().enableForegroundConfidenceMask().build())
        try {
            Tasks.await(client.process(InputImage.fromBitmap(src, 0))).foregroundConfidenceMask
        } finally { client.close() }
    }.getOrNull()
    return Prep(src, enhance(src), mask)
}

fun enhance(src: Bitmap): Bitmap {
    val w = src.width; val h = src.height
    val px = IntArray(w * h)
    src.getPixels(px, 0, w, 0, 0, w, h)
    val hist = IntArray(256)
    var r = 0L; var g = 0L; var b = 0L
    for (p in px) {
        val cr = Color.red(p); val cg = Color.green(p); val cb = Color.blue(p)
        r += cr; g += cg; b += cb
        hist[(cr * 30 + cg * 59 + cb * 11) / 100]++
    }
    fun percentile(f: Float): Int {
        var sum = 0
        for (i in 0..255) { sum += hist[i]; if (sum >= px.size * f) return i }
        return 255
    }
    val lo = min(percentile(0.01f), 40)
    val hi = max(percentile(0.99f), 210)
    val n = px.size.toFloat()
    val avg = (r + g + b) / (3f * n)
    val gamma = if (percentile(0.5f) < 90) 0.85f else 1f
    fun lut(mean: Float): IntArray {
        val gain = (1f + (avg / max(mean, 1f) - 1f) * 0.4f).coerceIn(0.85f, 1.15f)
        return IntArray(256) {
            val v = ((it * gain - lo) / (hi - lo)).coerceIn(0f, 1f)
            (v.pow(gamma) * 255).toInt()
        }
    }
    val lr = lut(r / n); val lg = lut(g / n); val lb = lut(b / n)
    for (i in px.indices) {
        val p = px[i]
        val cr = lr[Color.red(p)]; val cg = lg[Color.green(p)]; val cb = lb[Color.blue(p)]
        val l = (cr * 30 + cg * 59 + cb * 11) / 100
        fun sat(v: Int) = (l + (v - l) * 1.1f).toInt().coerceIn(0, 255)
        px[i] = Color.rgb(sat(cr), sat(cg), sat(cb))
    }
    return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
}

fun blur(src: Bitmap, s: Float): Bitmap {
    val target = max(1, (src.width / (1 + s * 15)).toInt())
    var b = src
    while (b.width / 2 >= target)
        b = Bitmap.createScaledBitmap(b, b.width / 2, max(1, b.height / 2), true)
    b = Bitmap.createScaledBitmap(b, target, max(1, src.height * target / src.width), true)
    while (b.width * 2 < src.width)
        b = Bitmap.createScaledBitmap(b, b.width * 2, b.height * 2, true)
    return Bitmap.createScaledBitmap(b, src.width, src.height, true)
}

fun compose(p: Prep, s: Float): Bitmap {
    val mask = p.mask
    if (mask == null || s == 0f) return p.after
    val w = p.after.width; val h = p.after.height
    val a = IntArray(w * h); val bg = IntArray(w * h)
    p.after.getPixels(a, 0, w, 0, 0, w, h)
    blur(p.after, s).getPixels(bg, 0, w, 0, 0, w, h)
    for (i in a.indices) {
        val m = mask.get(i)
        fun mix(f: Int, k: Int) = (f * m + k * (1 - m)).toInt().coerceIn(0, 255)
        a[i] = Color.rgb(
            mix(Color.red(a[i]), Color.red(bg[i])),
            mix(Color.green(a[i]), Color.green(bg[i])),
            mix(Color.blue(a[i]), Color.blue(bg[i])))
    }
    return Bitmap.createBitmap(a, w, h, Bitmap.Config.ARGB_8888)
}

fun save(c: Context, b: Bitmap): Boolean = runCatching {
    val values = ContentValues().apply {
        put("_display_name", "AutoEdit_${System.currentTimeMillis()}.jpg")
        put("mime_type", "image/jpeg")
        put("relative_path", "Pictures/AutoEdit")
    }
    val uri = c.contentResolver.insert(
        android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)!!
    c.contentResolver.openOutputStream(uri)!!.use {
        check(b.compress(Bitmap.CompressFormat.JPEG, 95, it))
    }
}.isSuccess
