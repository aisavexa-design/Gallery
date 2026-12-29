package com.me.gallery

import android.app.Activity
import android.content.ContentValues
import android.content.Context
import android.hardware.biometrics.BiometricManager.Authenticators
import android.hardware.biometrics.BiometricPrompt
import android.net.Uri
import android.os.CancellationSignal
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.*
import androidx.lifecycle.compose.LifecycleStartEffect
import coil.compose.AsyncImage
import java.io.File
import kotlinx.coroutines.*

private fun vaultDir(c: Context) = File(c.filesDir, "private").apply { mkdirs() }
private fun isVideo(f: File) =
    f.extension.lowercase() in listOf("mp4", "mkv", "3gp", "webm", "mov")

private fun askLock(c: Context, ok: () -> Unit) {
    BiometricPrompt.Builder(c)
        .setTitle("Private album")
        .setAllowedAuthenticators(
            Authenticators.BIOMETRIC_WEAK or Authenticators.DEVICE_CREDENTIAL)
        .build()
        .authenticate(CancellationSignal(), c.mainExecutor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(
                    r: BiometricPrompt.AuthenticationResult) = ok()
            })
}

private fun copyIn(c: Context, list: List<Media>): List<Pair<Uri, File>> =
    list.mapNotNull { m ->
        val f = File(vaultDir(c), "${System.currentTimeMillis()}_${m.id}_${m.name}")
        runCatching {
            c.contentResolver.openInputStream(m.uri)!!.use { input ->
                f.outputStream().use { input.copyTo(it) }
            }
            check(f.length() > 0)
            m.uri to f
        }.onFailure { f.delete() }.getOrNull()
    }

private fun restore(c: Context, f: File): Boolean {
    var uri: Uri? = null
    return runCatching {
        val video = isVideo(f)
        val values = ContentValues().apply {
            put("_display_name", f.name.substringAfter('_').substringAfter('_'))
            put("mime_type", MimeTypeMap.getSingleton()
                .getMimeTypeFromExtension(f.extension.lowercase())
                ?: if (video) "video/mp4" else "image/jpeg")
            put("relative_path", if (video) "Movies/Restored" else "Pictures/Restored")
        }
        uri = c.contentResolver.insert(
            if (video) MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            else MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)!!
        c.contentResolver.openOutputStream(uri!!)!!.use { out ->
            f.inputStream().use { it.copyTo(out) }
        }
        f.delete()
    }.onFailure { uri?.let { c.contentResolver.delete(it, null, null) } }.isSuccess
}

@Composable
fun PrivateDialog(close: () -> Unit) {
    Dialog(close, DialogProperties(usePlatformDefaultWidth = false,
        securePolicy = SecureFlagPolicy.SecureOn)) {
        Vault(close)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Vault(close: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var unlocked by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var tick by remember { mutableIntStateOf(0) }
    var all by remember { mutableStateOf(emptyList<Media>()) }
    var picked by remember { mutableStateOf(emptySet<Media>()) }
    var chosen by remember { mutableStateOf(emptySet<File>()) }
    var pending by remember { mutableStateOf(emptyList<Pair<Uri, File>>()) }
    var viewing by remember { mutableStateOf<File?>(null) }
    val files = remember(tick) { vaultDir(context).listFiles().orEmpty().sortedDescending() }

    val delete = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) {
        if (it.resultCode != Activity.RESULT_OK) pending.forEach { p -> p.second.delete() }
        pending = emptyList()
        adding = false
        tick++
    }

    fun hide() {
        busy = true
        scope.launch {
            val done = withContext(Dispatchers.IO) { copyIn(context, picked.toList()) }
            picked = emptySet()
            busy = false
            if (done.isEmpty()) {
                Toast.makeText(context, "Hide nahi ho paya", Toast.LENGTH_SHORT).show()
                return@launch
            }
            pending = done
            runCatching {
                val req = MediaStore.createDeleteRequest(
                    context.contentResolver, done.map { it.first })
                delete.launch(IntentSenderRequest.Builder(req.intentSender).build())
            }.onFailure { done.forEach { it.second.delete() } }
        }
    }

    LifecycleStartEffect(Unit) { onStopOrDispose { unlocked = false; viewing = null } }
    LaunchedEffect(Unit) { askLock(context) { unlocked = true } }
    LaunchedEffect(adding) {
        if (adding) all = withContext(Dispatchers.IO) { load(context) }
    }

    Column(Modifier.fillMaxSize().background(Color.Black).systemBarsPadding()) {
        if (!unlocked) Box(Modifier.fillMaxSize(), Alignment.Center) {
            Button({ askLock(context) { unlocked = true } }) { Text("Unlock") }
        } else {
            Row(Modifier.fillMaxWidth().padding(8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                TextButton({ if (adding) adding = false else close() }) { Text("Back") }
                Text(if (adding) "Photos chuno" else "Private album",
                    color = Color.White, modifier = Modifier.weight(1f))
                if (adding) TextButton({ hide() },
                    enabled = picked.isNotEmpty() && !busy) { Text("Hide") }
                else TextButton({ picked = emptySet(); adding = true }) { Text("+ Add") }
            }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            LazyVerticalGrid(GridCells.Fixed(4), Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)) {
                if (adding) items(all, key = { it.id }) { m ->
                    Box(Modifier.aspectRatio(1f).clickable {
                        picked = if (m in picked) picked - m else picked + m
                    }) {
                        Thumb(m, 256, Modifier.fillMaxSize())
                        if (m in picked) Text("✓", color = Color.White,
                            modifier = Modifier.background(Color(0xFF3B82F6)).padding(4.dp))
                    }
                } else items(files, key = { it.name }) { f ->
                    fun flip() { chosen = if (f in chosen) chosen - f else chosen + f }
                    Box(Modifier.aspectRatio(1f).combinedClickable(
                        onClick = { if (chosen.isEmpty()) viewing = f else flip() },
                        onLongClick = { flip() })) {
                        AsyncImage(f, null, Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop)
                        if (f in chosen) Text("✓", color = Color.White,
                            modifier = Modifier.background(Color(0xFF3B82F6)).padding(4.dp))
                    }
                }
            }
            if (!adding && chosen.isNotEmpty()) TextButton({
                busy = true
                scope.launch {
                    withContext(Dispatchers.IO) { chosen.forEach { restore(context, it) } }
                    chosen = emptySet()
                    busy = false
                    tick++
                }
            }, Modifier.align(Alignment.CenterHorizontally), enabled = !busy) {
                Text("Restore (${chosen.size})")
            }
        }
    }

    viewing?.let { f ->
        if (isVideo(f)) VideoDialog(Uri.fromFile(f)) { viewing = null }
        else Dialog({ viewing = null }, DialogProperties(usePlatformDefaultWidth = false,
            securePolicy = SecureFlagPolicy.SecureOn)) {
            AsyncImage(f, null, Modifier.fillMaxSize().background(Color.Black)
                .clickable { viewing = null })
        }
    }
}
