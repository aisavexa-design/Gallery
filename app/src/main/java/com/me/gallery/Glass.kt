package com.me.gallery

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
import androidx.compose.ui.graphics.*
import androidx.compose.ui.unit.*
import dev.chrisbanes.haze.*

fun Modifier.liquid(haze: HazeState, shape: Shape = CircleShape): Modifier =
    clip(shape)
        .hazeEffect(haze, HazeStyle(
            backgroundColor = Color.Black,
            tint = HazeTint(Color(0x33808088)),
            blurRadius = 24.dp,
            noiseFactor = 0.03f))
        .background(Brush.verticalGradient(
            listOf(Color(0x33FFFFFF), Color.Transparent, Color(0x14FFFFFF))))
        .border(1.dp, Brush.linearGradient(
            listOf(Color(0x99FFFFFF), Color(0x14FFFFFF), Color(0x55FFFFFF))), shape)

@Composable
fun EdgeFade(haze: HazeState, top: Boolean, modifier: Modifier) {
    val colors = listOf(Color(0xCC000000), Color.Transparent)
    Box(modifier.fillMaxWidth().height(if (top) 110.dp else 120.dp)
        .hazeEffect(haze, HazeStyle(
            backgroundColor = Color.Black,
            tint = HazeTint(Color.Transparent),
            blurRadius = 18.dp,
            noiseFactor = 0f)) {
            progressive = HazeProgressive.verticalGradient(
                startIntensity = if (top) 1f else 0f,
                endIntensity = if (top) 0f else 1f)
        }
        .background(Brush.verticalGradient(if (top) colors else colors.reversed())))
}

@Composable
fun BottomBar(haze: HazeState, tab: Int, modifier: Modifier, onTab: (Int) -> Unit) {
    val items = listOf(
        Icons.Outlined.Image to "Pictures",
        Icons.Outlined.PhotoAlbum to "Albums",
        Icons.Outlined.CollectionsBookmark to "Collections",
        Icons.Filled.Menu to "Menu")
    val x by animateDpAsState((tab * 76).dp,
        spring(dampingRatio = 0.65f, stiffness = 300f), label = "tab")
    Box(modifier.liquid(haze).padding(4.dp)) {
        Box(Modifier.offset(x = x).size(76.dp, 52.dp)
            .clip(CircleShape).background(Color(0x33FFFFFF)))
        Row {
            items.forEachIndexed { i, (icon, name) ->
                Column(Modifier.size(76.dp, 52.dp).bounce { onTab(i) },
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
