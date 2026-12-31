package com.me.gallery

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.nestedscroll.*
import androidx.compose.ui.unit.*
import dev.chrisbanes.haze.*

var pills by mutableStateOf(true)

fun Modifier.hidePillsOnScroll(): Modifier = composed {
    val connection = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (available.y < -6f) pills = false
                else if (available.y > 6f) pills = true
                return Offset.Zero
            }
        }
    }
    nestedScroll(connection)
}

@Suppress("UNUSED_PARAMETER")
fun Modifier.liquid(haze: HazeState, shape: Shape = CircleShape): Modifier = composed {
    val a by animateFloatAsState(if (pills) 1f else 0f, tween(220), label = "pill")
    graphicsLayer { alpha = a; translationY = (a - 1f) * 300f }
        .clip(shape)
        .background(Color(0xF21C1C1E))
        .border(1.dp, Color(0x2EFFFFFF), shape)
}

@OptIn(ExperimentalHazeApi::class)
@Composable
fun EdgeFade(haze: HazeState, top: Boolean, modifier: Modifier) {
    val base = paper
    val shade = remember(top, base) {
        val c = listOf(base.copy(alpha = 0.8f), base.copy(alpha = 0f))
        Brush.verticalGradient(if (top) c else c.reversed())
    }
    val fadeMask = remember(top) {
        val c = listOf(Color.Black, Color.Black, Color.Transparent)
        Brush.verticalGradient(if (top) c else c.reversed())
    }
    Box(modifier.fillMaxWidth().height(if (top) 90.dp else 96.dp)
        .hazeEffect(haze, HazeStyle(
            backgroundColor = base,
            tint = HazeTint(Color.Transparent),
            blurRadius = 12.dp,
            noiseFactor = 0f)) {
            inputScale = HazeInputScale.Fixed(0.33f)
            mask = fadeMask
        }
        .background(shade))
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun BottomBar(haze: HazeState, tab: Int, modifier: Modifier, onTab: (Int) -> Unit) {
    var vault by remember { mutableStateOf(false) }
    val items = listOf(
        Icons.Outlined.Image to "Pictures",
        Icons.Outlined.PhotoAlbum to "Albums",
        Icons.Outlined.CollectionsBookmark to "Collections",
        Icons.Filled.Menu to "Menu")
    val x by animateDpAsState((tab * 76).dp,
        spring(dampingRatio = 0.65f, stiffness = 300f), label = "tab")
    LaunchedEffect(tab) { pills = true }
    AnimatedVisibility(pills, modifier,
        enter = fadeIn() + slideInVertically { it * 2 },
        exit = fadeOut() + slideOutVertically { it * 2 }
    ) {
        Box(Modifier.clip(CircleShape).background(Color(0xF21C1C1E))
            .border(1.dp, Color(0x2EFFFFFF), CircleShape).padding(4.dp)) {
            Box(Modifier.offset(x = x).size(76.dp, 52.dp)
                .clip(CircleShape).background(Color(0x26FFFFFF)))
            Row {
                items.forEachIndexed { i, (icon, name) ->
                    val press = if (i == 3) Modifier.clip(CircleShape).combinedClickable(
                        onClick = { onTab(i) }, onLongClick = { vault = true })
                    else Modifier.bounce { onTab(i) }
                    Column(Modifier.size(76.dp, 52.dp).then(press),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center) {
                        Icon(icon, name, Modifier.size(22.dp), tint = Color.White)
                        Text(name, color = Color.White, fontSize = 11.sp,
                            lineHeight = 13.sp, maxLines = 1)
                    }
                }
            }
        }
    }
    if (vault) PrivateDialog { vault = false }
}
