package com.lmline.app

import android.content.SharedPreferences
import android.graphics.BitmapFactory
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.*
import org.json.JSONObject

@Composable
fun StatusTab(prefs: SharedPreferences) {
    var list by remember { mutableStateOf(emptyList<JSONObject>()) }
    var error by remember { mutableStateOf("") }
    var writing by remember { mutableStateOf(false) }
    var text by remember { mutableStateOf("") }
    var viewing by remember { mutableStateOf<JSONObject?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    LaunchedEffect(reload) {
        while (true) { attempt({ error = it }) { list = call(prefs, "/api/v2/status").items() }; delay(10000) }
    }
    fun post(body: () -> JSONObject) = scope.launch {
        attempt({ error = it }) { call(prefs, "/api/v2/status", withContext(Dispatchers.IO) { body() }); reload++ }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) post { JSONObject().put("image", Base64.encodeToString(readAttachment(context, uri).third, Base64.NO_WRAP)) }
    }
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Row(Modifier.padding(16.dp), Arrangement.spacedBy(12.dp)) {
                Button({ writing = true }) { Text("حالة نصية") }
                OutlinedButton({ picker.launch("image/*") }) { Text("حالة بصورة") }
            }
            if (error.isNotEmpty()) Text(error, Modifier.padding(16.dp), color = Color.Red)
            if (list.isEmpty()) Text("لا توجد حالات خلال آخر 24 ساعة", Modifier.padding(16.dp), color = Color.Gray)
        }
        items(list, key = { it.getString("id") }) { s ->
            val user = s.getString("username")
            ListItem(
                modifier = Modifier.clickable {
                    scope.launch { attempt({ error = it }) { viewing = call(prefs, "/api/v2/status/${s.getString("id")}") } }
                },
                leadingContent = { Box(Modifier.border(3.dp, Green, CircleShape).padding(5.dp)) { Avatar(user, 44) } },
                headlineContent = { Text(if (s.getBoolean("mine")) "حالتي" else user) },
                supportingContent = { Text(clock(s.getString("created_at"))) },
                trailingContent = {
                    if (s.getBoolean("mine")) TextButton({
                        scope.launch {
                            attempt({ error = it }) { call(prefs, "/api/v2/status/${s.getString("id")}/delete", JSONObject()); reload++ }
                        }
                    }) { Text("حذف", color = Color.Red) }
                }
            )
        }
    }
    if (writing) AlertDialog(
        onDismissRequest = { writing = false },
        title = { Text("حالة جديدة") },
        text = { OutlinedTextField(text, { text = it.take(500) }) },
        confirmButton = {
            TextButton({ val value = text; writing = false; text = ""; post { JSONObject().put("text", value) } },
                enabled = text.isNotBlank()) { Text("نشر") }
        }
    )
    viewing?.let { s ->
        var progress by remember(s) { mutableFloatStateOf(0f) }
        LaunchedEffect(s) { while (progress < 1f) { delay(60); progress += 0.01f }; viewing = null }
        val image = remember(s) {
            if (s.isNull("image")) null else Base64.decode(s.getString("image"), Base64.DEFAULT)
                .let { BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() }
        }
        Dialog({ viewing = null }, DialogProperties(usePlatformDefaultWidth = false)) {
            Box(Modifier.fillMaxSize().background(if (image == null) Green else Color.Black).clickable { viewing = null }) {
                if (image != null) Image(image, null, Modifier.fillMaxSize())
                else Text(s.getString("text"), Modifier.align(Alignment.Center).padding(24.dp),
                    color = Color.White, fontSize = 28.sp, textAlign = TextAlign.Center)
                LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth().padding(8.dp), color = Color.White)
            }
        }
    }
}
