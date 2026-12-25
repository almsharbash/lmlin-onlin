package com.lmline.app

import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import kotlin.math.*

private val tiles = OkHttpClient()

@Composable
fun LocationCard(body: String) {
    val match = Regex("""q=(-?[0-9.]+),(-?[0-9.]+)""").find(body)
    val lat = match?.groupValues?.get(1)?.toDoubleOrNull()
    val lon = match?.groupValues?.get(2)?.toDoubleOrNull()
    if (lat == null || lon == null) { Text(body); return }
    val context = LocalContext.current
    val zoom = 15
    val x = (lon + 180) / 360 * (1 shl zoom)
    val rad = Math.toRadians(lat.coerceIn(-85.0, 85.0))
    val y = (1 - ln(tan(rad) + 1 / cos(rad)) / PI) / 2 * (1 shl zoom)
    var map by remember(body) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(body) {
        map = withContext(Dispatchers.IO) {
            runCatching {
                val request = Request.Builder().url("https://tile.openstreetmap.org/$zoom/${x.toInt()}/${y.toInt()}.png")
                    .header("User-Agent", "LMLine/1.0 (com.lmline.app)").build()
                tiles.newCall(request).execute().use { r ->
                    if (!r.isSuccessful) null else r.body!!.bytes().let { BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() }
                }
            }.getOrNull()
        }
    }
    Column(Modifier.width(240.dp).clickable {
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("geo:$lat,$lon?q=$lat,$lon"))) }
    }) {
        Box(Modifier.size(240.dp).background(Color(0xFFDDE5EA))) {
            map?.let { Image(it, "الخريطة", Modifier.fillMaxSize()) }
            val px = ((x - floor(x)) * 240).dp
            val py = ((y - floor(y)) * 240).dp
            Text("📍", Modifier.align(AbsoluteAlignment.TopLeft).absoluteOffset(px - 14.dp, py - 30.dp), fontSize = 26.sp)
            Text("© OpenStreetMap", Modifier.align(AbsoluteAlignment.BottomRight).background(Color(0xCCFFFFFF)), fontSize = 9.sp, color = Color.Black)
        }
        Text("موقع · اضغط للفتح في الخرائط", fontSize = 13.sp)
    }
}
