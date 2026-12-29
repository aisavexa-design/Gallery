package com.me.gallery

import android.content.Context
import android.graphics.Bitmap
import android.util.LruCache
import android.util.Size
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.*

private val cache = object : LruCache<String, Bitmap>(
    (Runtime.getRuntime().maxMemory() / 6).toInt()
) {
    override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
}
private val gate = Semaphore(4)

@Composable
fun Thumb(m: Media, px: Int, modifier: Modifier) {
    val context = LocalContext.current
    val key = "${m.id}-${m.date}-$px"
    val bitmap by produceState(cache.get(key), key) {
        value = cache.get(key) ?: gate.withPermit {
            withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.loadThumbnail(m.uri, Size(px, px), null)
                        .also { it.prepareToDraw(); cache.put(key, it) }
                }.getOrNull()
            }
        }
    }
    Box(modifier.background(Color(0xFF1C1C1E))) {
        bitmap?.let {
            Image(it.asImageBitmap(), null, Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop)
        }
    }
}

object Favs {
    var ids by mutableStateOf(emptySet<String>())
    private fun prefs(c: Context) = c.getSharedPreferences("favs", 0)
    fun load(c: Context) {
        ids = prefs(c).getStringSet("ids", emptySet())!!.toSet()
    }
    fun toggle(c: Context, id: Long) {
        val s = id.toString()
        ids = if (s in ids) ids - s else ids + s
        prefs(c).edit().putStringSet("ids", ids).apply()
    }
}
