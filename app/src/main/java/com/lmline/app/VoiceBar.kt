package com.lmline.app

import android.media.MediaPlayer
import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import java.io.File
import java.util.Locale
import kotlin.random.Random

private val Blue = Color(0xFF1565C0)

fun formatDuration(ms: Int): String = String.format(Locale.US, "%d:%02d", ms / 60000, ms / 1000 % 60)

@Composable
fun VoiceBar(fileId: String, load: suspend () -> File) {
    var player by remember(fileId) { mutableStateOf<MediaPlayer?>(null) }
    var playing by remember(fileId) { mutableStateOf(false) }
    var position by remember(fileId) { mutableIntStateOf(0) }
    var duration by remember(fileId) { mutableIntStateOf(0) }
    var speed by remember(fileId) { mutableFloatStateOf(1f) }
    var failed by remember(fileId) { mutableStateOf(false) }
    var retry by remember(fileId) { mutableIntStateOf(0) }
    val bars = remember(fileId) { Random(fileId.hashCode()).let { r -> List(32) { 0.2f + r.nextFloat() * 0.8f } } }

    LaunchedEffect(fileId, retry) {
        if (player != null) return@LaunchedEffect
        try {
            val file = load()
            val p = MediaPlayer()
            p.setDataSource(file.absolutePath)
            p.prepare()
            p.setOnCompletionListener { playing = false; position = 0; it.seekTo(0) }
            duration = p.duration
            player = p
            failed = false
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { failed = true }
    }
    DisposableEffect(fileId) { onDispose { player?.release(); player = null } }
    LaunchedEffect(playing) {
        while (playing) { position = player?.currentPosition ?: 0; delay(50) }
    }
    fun applySpeed(p: MediaPlayer) {
        if (Build.VERSION.SDK_INT >= 23) p.playbackParams = p.playbackParams.setSpeed(speed)
    }
    fun toggle() {
        val p = player ?: run { retry++; return }
        if (playing) p.pause() else { p.start(); applySpeed(p) }
        playing = !playing
    }

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Row(Modifier.width(260.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton({ toggle() }) {
                Icon(if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, "تشغيل", Modifier.size(34.dp), tint = Color.DarkGray)
            }
            Column(Modifier.weight(1f)) {
                Canvas(Modifier.fillMaxWidth().height(30.dp).pointerInput(fileId) {
                    detectTapGestures { tap ->
                        player?.let {
                            val target = (tap.x / size.width * duration).toInt().coerceIn(0, duration)
                            it.seekTo(target)
                            position = target
                        }
                    }
                }) {
                    val step = size.width / bars.size
                    val progress = if (duration > 0) position.toFloat() / duration else 0f
                    bars.forEachIndexed { i, h ->
                        val height = size.height * h
                        drawRoundRect(
                            if ((i + 0.5f) / bars.size <= progress) Blue else Color(0xFF9AA5B1),
                            Offset(i * step, (size.height - height) / 2), Size(step * 0.55f, height), CornerRadius(step))
                    }
                }
                Text(if (failed) "تعذر التحميل، اضغط للإعادة" else formatDuration(if (position > 0) position else duration),
                    fontSize = 11.sp, color = Color.Gray)
            }
            Text("${if (speed == 1.5f) "1.5" else speed.toInt().toString()}×",
                Modifier.padding(start = 8.dp).background(Color(0x22000000), RoundedCornerShape(12.dp)).clickable {
                    speed = when (speed) { 1f -> 1.5f; 1.5f -> 2f; else -> 1f }
                    if (playing) player?.let { applySpeed(it) }
                }.padding(horizontal = 8.dp, vertical = 3.dp), fontSize = 12.sp)
        }
    }
}
