package com.lmline.app

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONObject

const val REPLY_MARK = '\u2063'

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MessageBubble(
    m: JSONObject, group: Boolean, time: String,
    selected: Boolean?, onSelect: () -> Unit, starred: Boolean, extra: List<Pair<String, () -> Unit>>, onReply: (String) -> Unit, onEdit: (String) -> Unit, onForward: () -> Unit, onReact: (String) -> Unit, onDelete: () -> Unit, attachment: @Composable (String) -> Unit
) {
    val mine = m.getBoolean("mine")
    val raw = m.getString("body")
    val isReply = raw.startsWith("↩") && raw.contains(REPLY_MARK)
    val quote = if (isReply) raw.substring(1).substringBefore(REPLY_MARK) else null
    val content = if (isReply) raw.substringAfter(REPLY_MARK).trimStart() else raw
    val edited = content.endsWith('\u2064')
    val body = content.trimEnd('\u2064')
    var menu by remember { mutableStateOf(false) }
    var translation by remember(m.getString("id"), m.getString("body")) { mutableStateOf<String?>(null) }
    var confirm by remember { mutableStateOf(false) }
    val clipboard = LocalClipboardManager.current
    Box(Modifier.fillMaxWidth().background(if (selected == true) Color(0x441565C0) else Color.Transparent)
        .combinedClickable(enabled = selected != null, onClick = onSelect).padding(vertical = 2.dp), if (mine) Alignment.CenterEnd else Alignment.CenterStart) {
        Box {
            Column(Modifier.widthIn(max = 300.dp)
                .background(if (mine) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface, RoundedCornerShape(10.dp))
                .combinedClickable(onClick = { if (selected != null) onSelect() }, onLongClick = { if (selected == null) menu = true else onSelect() })
                .padding(10.dp, 5.dp), horizontalAlignment = Alignment.End) {
                if (group && !mine) Text(m.optString("sender"), color = Color(0xFF1565C0), fontSize = 13.sp)
                if (quote != null) Text(quote, Modifier.background(Color(0x141565C0), RoundedCornerShape(6.dp)).padding(8.dp),
                    color = Color.DarkGray, fontSize = 13.sp, maxLines = 2)
                if (body.startsWith("📍")) LocationCard(body) else if (body.startsWith("📎|") || body.startsWith("📞|")) attachment(body) else {
                    val big = body.length <= 8 && body.any { Character.isSurrogate(it) || it == '❤' } && body.none { it.isLetterOrDigit() }
                    Text(body, fontSize = if (big) 40.sp else 16.sp)
                    val link = Regex("""https?://\S+""").find(body)?.value
                    if (link != null) {
                        val opener = androidx.compose.ui.platform.LocalUriHandler.current
                        TextButton({ runCatching { opener.openUri(link) } }) { Text("فتح الرابط") }
                    }
                }
                translation?.let { Text(it, Modifier.background(Color(0x141565C0), RoundedCornerShape(6.dp)).padding(8.dp), fontSize = 15.sp) }
                if (!m.isNull("reactions")) Text(m.optString("reactions"), Modifier.background(MaterialTheme.colorScheme.surface, RoundedCornerShape(10.dp)).padding(horizontal = 6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text((if (starred) "★ " else "") + (if (edited) "معدّلة · $time" else time), color = Color.Gray, fontSize = 11.sp)
                    if (mine) Icon(if (m.getInt("status") == 0) Icons.Filled.Done else Icons.Filled.DoneAll, null,
                        Modifier.padding(start = 3.dp).size(16.dp),
                        tint = if (m.getInt("status") == 2) Color(0xFF34B7F1) else Color.Gray)
                }
            }
            DropdownMenu(menu, { menu = false }) {
                Row { listOf("👍", "❤️", "😂", "😮", "😢", "🙏").forEach { e ->
                    TextButton({ menu = false; onReact(e) }, Modifier.width(44.dp), contentPadding = PaddingValues(0.dp)) { Text(e, fontSize = 22.sp) }
                } }
                val plain = if (body.startsWith("📎|")) "📎 مرفق" else if (body.startsWith("📞|")) "📞 مكالمة" else body
                DropdownMenuItem({ Text(if (translation == null) "ترجمة" else "إخفاء الترجمة") }, {
                    menu = false
                    if (translation == null) translateText(plain) { translation = it } else translation = null
                })
                DropdownMenuItem({ Text("رد") }, { menu = false; onReply(plain.replace('\n', ' ').take(100)) })
                DropdownMenuItem({ Text("نسخ") }, { menu = false; clipboard.setText(AnnotatedString(plain)) })
                if (mine && !body.startsWith("📎|") && !body.startsWith("📞|") && !body.startsWith("🚫"))
                    DropdownMenuItem({ Text("تعديل") }, { menu = false; onEdit(body) })
                extra.forEach { (label, run) -> DropdownMenuItem({ Text(label) }, { menu = false; run() }) }
                DropdownMenuItem({ Text("تحويل") }, { menu = false; onForward() })
                if (mine) DropdownMenuItem({ Text("حذف للجميع") }, { menu = false; confirm = true })
            }
        }
    }
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text("حذف الرسالة للجميع؟") },
        confirmButton = { TextButton({ confirm = false; onDelete() }) { Text("حذف") } },
        dismissButton = { TextButton({ confirm = false }) { Text("إلغاء") } }
    )
}

@Composable
fun GroupDialog(dismiss: () -> Unit, create: (String, List<String>) -> Unit) {
    var title by remember { mutableStateOf("") }
    var members by remember { mutableStateOf("") }
    val list = members.split(" ", ",", "،", "\n").map { it.trim().lowercase() }.filter { it.isNotEmpty() }
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text("مجموعة جديدة") },
        text = {
            Column {
                OutlinedTextField(title, { title = it.take(60) }, label = { Text("اسم المجموعة") }, singleLine = true)
                OutlinedTextField(members, { members = it }, label = { Text("أسماء الأعضاء، بينها مسافة") })
            }
        },
        confirmButton = {
            TextButton({ create(title.trim(), list) }, enabled = title.isNotBlank() && list.isNotEmpty()) { Text("إنشاء") }
        }
    )
}
