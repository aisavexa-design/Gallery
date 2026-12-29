package com.me.gallery

import android.app.Activity
import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.*
import java.text.SimpleDateFormat
import java.util.*
import kotlinx.coroutines.*

fun Modifier.bounce(onClick: () -> Unit): Modifier = composed {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val s by animateFloatAsState(if (pressed) 0.9f else 1f,
        spring(dampingRatio = 0.4f, stiffness = 500f), label = "bounce")
    graphicsLayer { scaleX = s; scaleY = s }
        .clickable(source, null, onClick = onClick)
}

@Composable
fun Collections(media: List<Media>, open: (Media) -> Unit) {
    val months = remember(media) {
        val f = SimpleDateFormat("MMMM yyyy", Locale.getDefault())
        media.filter { !it.video }.groupBy { f.format(Date(it.date)) }.toList().take(8)
    }
    val groups = remember(media) {
        listOf("Screenshots", "Camera", "Download").map { name ->
            name to media.filter { it.path.contains(name, ignoreCase = true) }
        }.filter { it.second.isNotEmpty() }
    }
    LazyColumn(contentPadding = PaddingValues(16.dp, 60.dp, 16.dp, 120.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item { Text("Stories", color = Color.White, fontSize = 22.sp) }
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                items(months) { (month, list) ->
                    Box(Modifier.size(260.dp, 320.dp).bounce { open(list.first()) }
                        .clip(RoundedCornerShape(28.dp))) {
                        Thumb(list.first(), 640, Modifier.fillMaxSize())
                        Text("$month\n${list.size} photos", color = Color.White,
                            fontSize = 20.sp, modifier = Modifier
                                .align(Alignment.BottomStart).fillMaxWidth()
                                .background(Brush.verticalGradient(
                                    listOf(Color.Transparent, Color.Black)))
                                .padding(16.dp))
                    }
                }
            }
        }
        items(groups) { (name, list) ->
            Text("$name (${list.size})", color = Color.White, fontSize = 22.sp)
            Spacer(Modifier.height(10.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(list.take(15), key = { it.id }) { m ->
                    Thumb(m, 256, Modifier.size(110.dp)
                        .bounce { open(m) }.clip(RoundedCornerShape(16.dp)))
                }
            }
        }
    }
}

fun loadTrash(c: Context): List<Media> {
    val out = ArrayList<Media>()
    val args = Bundle().apply {
        putString(ContentResolver.QUERY_ARG_SQL_SELECTION, "media_type IN (1,3)")
        putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_ONLY)
    }
    c.contentResolver.query(MediaStore.Files.getContentUri("external"),
        arrayOf("_id", "media_type", "date_modified"), args, null)?.use {
        while (it.moveToNext()) {
            val id = it.getLong(0)
            val video = it.getInt(1) == 3
            val base = if (video) MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                       else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            out += Media(id, ContentUris.withAppendedId(base, id), video,
                it.getLong(2) * 1000, "", 0, 0, 0, "")
        }
    }
    return out
}

@Composable
fun RecycleBin(close: () -> Unit) {
    val context = LocalContext.current
    var items by remember { mutableStateOf(emptyList<Media>()) }
    var selected by remember { mutableStateOf(emptySet<Uri>()) }
    var tick by remember { mutableIntStateOf(0) }
    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { if (it.resultCode == Activity.RESULT_OK) { selected = emptySet(); tick++ } }

    LaunchedEffect(tick) {
        items = withContext(Dispatchers.IO) {
            runCatching { loadTrash(context) }.getOrDefault(emptyList())
        }
    }
    BackHandler(onBack = close)

    fun act(delete: Boolean) {
        runCatching {
            val r = context.contentResolver
            val list = selected.toList()
            val req = if (delete) MediaStore.createDeleteRequest(r, list)
                      else MediaStore.createTrashRequest(r, list, false)
            launcher.launch(IntentSenderRequest.Builder(req.intentSender).build())
        }
    }

    Column(Modifier.fillMaxSize().background(Color.Black)
        .pointerInput(Unit) { detectTapGestures { } }) {
        Row(Modifier.fillMaxWidth().padding(8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            TextButton(close) { Text("Back") }
            Text("Recycle bin (${items.size})", color = Color.White,
                modifier = Modifier.weight(1f))
            TextButton({ selected = items.map { it.uri }.toSet() }) { Text("All") }
        }
        LazyVerticalGrid(GridCells.Fixed(4), Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)) {
            items(items, key = { it.id }) { m ->
                Box(Modifier.aspectRatio(1f).clickable {
                    selected = if (m.uri in selected) selected - m.uri
                               else selected + m.uri
                }) {
                    Thumb(m, 256, Modifier.fillMaxSize())
                    if (m.uri in selected) Text("✓", color = Color.White,
                        modifier = Modifier.background(Color(0xFF3B82F6)).padding(4.dp))
                }
            }
        }
        if (selected.isNotEmpty()) Row(
            Modifier.fillMaxWidth().navigationBarsPadding(),
            horizontalArrangement = Arrangement.SpaceEvenly) {
            TextButton({ act(false) }) { Text("Restore") }
            TextButton({ act(true) }) { Text("Hamesha ke liye delete") }
        }
    }
}
