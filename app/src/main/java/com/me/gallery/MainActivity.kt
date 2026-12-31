package com.me.gallery

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import androidx.activity.*
import androidx.activity.compose.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import coil.Coil
import coil.ImageLoader
import coil.decode.VideoFrameDecoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class Media(
    val id: Long, val uri: Uri, val video: Boolean, val date: Long,
    val name: String, val size: Long, val w: Int, val h: Int, val path: String
)

val perms = if (Build.VERSION.SDK_INT >= 33)
    arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO)
else arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)

fun allowed(c: Context) = perms.any {
    c.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED
}

fun load(c: Context): List<Media> {
    val out = ArrayList<Media>()
    val cols = arrayOf("_id", "media_type", "date_modified", "_display_name",
        "_size", "width", "height", "relative_path")
    c.contentResolver.query(
        MediaStore.Files.getContentUri("external"), cols,
        "media_type IN (1,3)", null, "date_modified DESC"
    )?.use {
        while (it.moveToNext()) {
            val id = it.getLong(0)
            val video = it.getInt(1) == 3
            val base = if (video) MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                       else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            out += Media(id, ContentUris.withAppendedId(base, id), video,
                it.getLong(2) * 1000, it.getString(3) ?: "", it.getLong(4),
                it.getInt(5), it.getInt(6), it.getString(7) ?: "")
        }
    }
    return out
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(SystemBarStyle.dark(0), SystemBarStyle.dark(0))
        Coil.setImageLoader(ImageLoader.Builder(this)
            .components { add(VideoFrameDecoder.Factory()) }
            .crossfade(true).build())
        setContent {
            MaterialTheme(darkColorScheme(),
                shapes = Shapes(extraSmall = Shapes().extraLarge)) { App() }
        }
    }
}

@Composable
fun App() {
    val context = LocalContext.current
    var granted by remember { mutableStateOf(allowed(context)) }
    var tick by remember { mutableIntStateOf(0) }
    var media by remember { mutableStateOf(emptyList<Media>()) }
    var show by remember { mutableStateOf(false) }
    var index by remember { mutableIntStateOf(0) }
    val ask = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { granted = allowed(context); tick++ }

    LaunchedEffect(Unit) { if (!granted) ask.launch(perms) }
    LifecycleResumeEffect(Unit) {
        granted = allowed(context); tick++
        onPauseOrDispose { }
    }
    LaunchedEffect(granted, tick) {
        if (granted) media = withContext(Dispatchers.IO) {
            runCatching { load(context) }.getOrDefault(media)
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (granted) Home(media) { index = it; show = true }
        else Button({ ask.launch(perms) }, Modifier.align(Alignment.Center)) {
            Text("Photos ki permission do")
        }
        AnimatedVisibility(show,
            enter = fadeIn() + scaleIn(initialScale = 0.8f),
            exit = fadeOut() + scaleOut(targetScale = 0.8f)
        ) {
            Viewer(media, index, onChanged = { tick++ }) { show = false }
        }
        BackHandler(show) { show = false }
        remastering?.let { item ->
            RemasterScreen(item) { saved -> remastering = null; if (saved) tick++ }
        }
        editing?.let { item ->
            EditScreen(item) { saved -> editing = null; if (saved) tick++ }
        }
    }
}
