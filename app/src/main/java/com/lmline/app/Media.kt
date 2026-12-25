package com.lmline.app

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import org.json.JSONObject

@Composable
fun ImageViewer(image: ImageBitmap, close: () -> Unit, openWith: () -> Unit) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    Dialog(close, DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black).pointerInput(Unit) {
            detectTransformGestures { _, pan, zoom, _ ->
                scale = (scale * zoom).coerceIn(1f, 6f)
                offset = if (scale == 1f) Offset.Zero else offset + pan
            }
        }) {
            Image(image, null, Modifier.fillMaxSize().graphicsLayer(
                scaleX = scale, scaleY = scale, translationX = offset.x, translationY = offset.y))
            Row(Modifier.align(Alignment.TopStart).padding(8.dp)) {
                Tool(Icons.Filled.Close, "إغلاق", onClick = close)
                Tool(Icons.Filled.Share, "فتح بتطبيق آخر", onClick = openWith)
                val context = androidx.compose.ui.platform.LocalContext.current
                if (android.os.Build.VERSION.SDK_INT >= 29) TextButton({
                    val saved = runCatching {
                        val values = android.content.ContentValues().apply {
                            put(android.provider.MediaStore.Images.Media.DISPLAY_NAME, "lmline_${System.currentTimeMillis()}.jpg")
                            put(android.provider.MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                            put(android.provider.MediaStore.Images.Media.RELATIVE_PATH, "Pictures/LMLine")
                        }
                        val resolver = context.contentResolver
                        val uri = resolver.insert(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)!!
                        resolver.openOutputStream(uri)!!.use { image.asAndroidBitmap().compress(android.graphics.Bitmap.CompressFormat.JPEG, 95, it) }
                    }.isSuccess
                    android.widget.Toast.makeText(context, if (saved) "حُفظت في المعرض" else "تعذر الحفظ", android.widget.Toast.LENGTH_SHORT).show()
                }) { Text("حفظ", color = Color.White) }
            }
        }
    }
}

@Composable
fun ForwardDialog(chats: List<JSONObject>, dismiss: () -> Unit, pick: (String) -> Unit) {
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text("تحويل إلى") },
        text = {
            LazyColumn {
                items(chats) { c ->
                    ListItem(modifier = Modifier.clickable { pick(c.getString("id")) },
                        leadingContent = { Avatar(c.getString("title"), 40) },
                        headlineContent = { Text(c.getString("title")) })
                }
            }
        },
        confirmButton = { TextButton(dismiss) { Text("إلغاء") } }
    )
}
