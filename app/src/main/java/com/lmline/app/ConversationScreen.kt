package com.lmline.app

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Photo
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.VideoCall
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.launch

internal data class ConversationTarget(val id: String, val name: String)

/**
 * Conversation UI backed by local persistence only.
 * Network delivery and end-to-end encryption are not implied by this screen.
 */
@Composable
internal fun ConversationScreen(
    chatId: String,
    name: String,
    availableChats: List<ConversationTarget>,
    repository: LocalMessageRepository,
    isGroup: Boolean,
    conversationRepository: LocalConversationRepository,
    contactRepository: LocalContactRepository,
    onBack: () -> Unit
) {
    var backgroundUri by remember { mutableStateOf<Uri?>(null) }
    var message by remember { mutableStateOf("") }
    var replyTarget by remember { mutableStateOf<LocalMessageEntity?>(null) }
    var editingMessage by remember { mutableStateOf<LocalMessageEntity?>(null) }
    var editDraft by remember { mutableStateOf("") }
    var deletingMessage by remember { mutableStateOf<LocalMessageEntity?>(null) }
    var forwardingMessage by remember { mutableStateOf<LocalMessageEntity?>(null) }
    var selectedForwardChat by remember { mutableStateOf<String?>(null) }
    var showGroupDetails by remember { mutableStateOf(false) }
    var groupActionError by remember { mutableStateOf<String?>(null) }
    val groupMembers by conversationRepository.observeGroupContacts(chatId).collectAsState(initial = emptyList())
    val localContacts by contactRepository.observeContacts().collectAsState(initial = emptyList())
    val scope = rememberCoroutineScope()
    val context = androidx.compose.ui.platform.LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val messages by repository.observeMessages(chatId).collectAsState(initial = emptyList())

    fun reportFailure(messageText: String) {
        scope.launch { snackbarHostState.showSnackbar(messageText) }
    }

    val backgroundPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) backgroundUri = uri
    }
    val attachmentPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val permissionGranted = runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }.isSuccess

            if (permissionGranted) {
                scope.launch {
                    runCatching { repository.saveAttachment(chatId, uri.toString()) }
                        .onFailure { reportFailure("تعذر حفظ المرفق محلياً. حاول مرة أخرى.") }
                }
            } else {
                reportFailure("تعذر الاحتفاظ بصلاحية الوصول إلى الملف؛ لم يُحفظ المرفق.")
            }
        }
    }

    Column(Modifier.fillMaxSize().background(LMLinePalette.canvas)) {
        Row(
            Modifier.fillMaxWidth().background(LMLinePalette.primary).padding(horizontal = 4.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.Default.ArrowBack, "رجوع", tint = Color.White)
            }
            Box(
                Modifier.size(38.dp).clip(CircleShape).background(Color.White.copy(alpha = .2f)),
                contentAlignment = Alignment.Center
            ) {
                Text(name.take(1), color = Color.White, fontWeight = FontWeight.Bold)
            }
            Column(
                Modifier.weight(1f).padding(start = 10.dp)
                    .then(if (isGroup) Modifier.clickable { groupActionError = null; showGroupDetails = true } else Modifier)
            ) {
                Text(name, color = Color.White, fontWeight = FontWeight.SemiBold)
                Text(
                    if (isGroup) "${groupMembers.size} أعضاء · إدارة المجموعة" else "Lmline",
                    color = Color.White.copy(alpha = .75f),
                    fontSize = 11.sp
                )
            }
            // Call controls stay disabled until real-time call infrastructure exists.
            IconButton(onClick = { }, enabled = false) {
                Icon(Icons.Default.VideoCall, "مكالمات الفيديو غير مفعلة بعد", tint = Color.White)
            }
            IconButton(onClick = { }, enabled = false) {
                Icon(Icons.Default.Call, "المكالمات الصوتية غير مفعلة بعد", tint = Color.White)
            }
            IconButton(onClick = { backgroundPicker.launch("image/*") }) {
                Icon(Icons.Default.Photo, "تغيير خلفية المحادثة", tint = Color.White)
            }
        }

        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (backgroundUri == null) {
                Image(
                    painter = painterResource(R.drawable.chat_bg),
                    contentDescription = "الخلفية الافتراضية للمحادثة",
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
            } else {
                AsyncImage(
                    model = backgroundUri,
                    contentDescription = "خلفية المحادثة المختارة",
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
            }
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(horizontal = 10.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.Bottom
            ) {
                item {
                    Text(
                        "المحادثات محفوظة على هذا الجهاز حالياً؛ الإرسال الشبكي والتشفير قيد التنفيذ",
                        Modifier.fillMaxWidth().padding(bottom = 12.dp),
                        color = LMLinePalette.textPrimary,
                        fontSize = 11.sp
                    )
                }
                items(messages, key = { it.id }) { item ->
                    val replyText = item.replyToMessageId?.let { replyId ->
                        messages.firstOrNull { it.id == replyId }?.text
                    }
                    MessageBubble(
                        message = item,
                        replyText = replyText,
                        onReply = { replyTarget = item },
                        onTogglePin = {
                            scope.launch {
                                runCatching { repository.setPinned(item.id, !item.isPinned) }
                                    .onFailure { reportFailure("تعذر تغيير حالة تثبيت الرسالة.") }
                            }
                        },
                        onForward = {
                            forwardingMessage = item
                            selectedForwardChat = availableChats.firstOrNull { it.id != chatId }?.id
                        },
                        onEdit = {
                            editingMessage = item
                            editDraft = item.text
                        },
                        onDelete = { deletingMessage = item }
                    )
                }
            }
        }

        if (replyTarget != null) {
            Row(
                Modifier.fillMaxWidth().background(LMLinePalette.outgoingBubble).padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text("رد على رسالة", color = LMLinePalette.primary, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                    Text(
                        replyTarget?.text?.ifBlank { "مرفق" } ?: "",
                        color = LMLinePalette.textPrimary,
                        maxLines = 1,
                        fontSize = 12.sp
                    )
                }
                TextButton(onClick = { replyTarget = null }) { Text("إلغاء") }
            }
        }

        Row(
            Modifier.fillMaxWidth().background(LMLinePalette.canvas).padding(7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = {
                attachmentPicker.launch(
                    arrayOf("image/*", "video/*", "audio/*", "application/pdf", "text/plain")
                )
            }) {
                Icon(Icons.Default.AttachFile, "إرفاق صورة أو فيديو أو صوت أو مستند", tint = LMLinePalette.primary)
            }
            OutlinedTextField(
                value = message,
                onValueChange = { message = it },
                modifier = Modifier.weight(1f),
                placeholder = { Text("اكتب رسالة") },
                shape = RoundedCornerShape(24.dp),
                singleLine = true
            )
            IconButton(
                onClick = {
                    if (message.isNotBlank()) {
                        val textToSave = message.trim()
                        val replyId = replyTarget?.id
                        scope.launch {
                            runCatching { repository.saveText(chatId, textToSave, replyId) }
                                .onSuccess {
                                    message = ""
                                    replyTarget = null
                                }
                                .onFailure {
                                    reportFailure("تعذر حفظ الرسالة محلياً. لم تُحذف من مربع الكتابة.")
                                }
                        }
                    }
                },
                enabled = message.isNotBlank()
            ) {
                Icon(
                    Icons.Default.Send,
                    "حفظ الرسالة محلياً (غير مرسلة عبر الشبكة)",
                    tint = LMLinePalette.primary
                )
            }
        }
        SnackbarHost(hostState = snackbarHostState)
    }


    if (showGroupDetails && isGroup) {
        AlertDialog(
            onDismissRequest = { showGroupDetails = false },
            title = { Text("أعضاء المجموعة") },
            text = {
                Column(Modifier.heightIn(max = 360.dp)) {
                    Text("الأعضاء الحاليون", fontWeight = FontWeight.SemiBold)
                    if (groupMembers.isEmpty()) {
                        Text("لا يوجد أعضاء حالياً.", color = LMLinePalette.textSecondary, fontSize = 12.sp)
                    }
                    groupMembers.forEach { member ->
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(member.displayName, modifier = Modifier.weight(1f))
                            TextButton(onClick = {
                                scope.launch {
                                    runCatching { conversationRepository.removeGroupMember(chatId, member.id) }
                                        .onFailure { groupActionError = "تعذرت إزالة العضو." }
                                }
                            }) { Text("إزالة", color = MaterialTheme.colorScheme.error) }
                        }
                    }
                    HorizontalDivider()
                    Spacer(Modifier.height(6.dp))
                    Text("إضافة عضو", fontWeight = FontWeight.SemiBold)
                    val addableContacts = localContacts.filter { candidate ->
                        groupMembers.none { it.id == candidate.id }
                    }
                    if (addableContacts.isEmpty()) {
                        Text("لا توجد جهات اتصال أخرى للإضافة.", color = LMLinePalette.textSecondary, fontSize = 12.sp)
                    }
                    addableContacts.forEach { contact ->
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(contact.displayName, modifier = Modifier.weight(1f))
                            TextButton(onClick = {
                                scope.launch {
                                    runCatching { conversationRepository.addGroupMember(chatId, contact.id) }
                                        .onFailure { groupActionError = "تعذرت إضافة العضو؛ ربما تغيرت بياناته." }
                                }
                            }) { Text("إضافة") }
                        }
                    }
                    groupActionError?.let {
                        Text(it, color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showGroupDetails = false }) { Text("تم") }
            }
        )
    }

    editingMessage?.let { target ->
        AlertDialog(
            onDismissRequest = { editingMessage = null },
            title = { Text("تعديل الرسالة") },
            text = {
                OutlinedTextField(
                    value = editDraft,
                    onValueChange = { editDraft = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("نص الرسالة") }
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        scope.launch {
                            runCatching { repository.editText(target.id, editDraft) }
                                .onSuccess { editingMessage = null }
                                .onFailure { reportFailure("تعذر تعديل الرسالة.") }
                        }
                    },
                    enabled = editDraft.isNotBlank()
                ) { Text("حفظ") }
            },
            dismissButton = {
                TextButton(onClick = { editingMessage = null }) { Text("إلغاء") }
            }
        )
    }

    deletingMessage?.let { target ->
        AlertDialog(
            onDismissRequest = { deletingMessage = null },
            title = { Text("حذف الرسالة؟") },
            text = { Text("سيتم حذف هذه الرسالة من هذا الجهاز فقط.") },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        runCatching { repository.deleteMessage(target.id) }
                            .onSuccess { deletingMessage = null }
                            .onFailure { reportFailure("تعذر حذف الرسالة.") }
                    }
                }) { Text("حذف") }
            },
            dismissButton = {
                TextButton(onClick = { deletingMessage = null }) { Text("إلغاء") }
            }
        )
    }

    forwardingMessage?.let { target ->
        AlertDialog(
            onDismissRequest = { forwardingMessage = null },
            title = { Text("إعادة توجيه الرسالة") },
            text = {
                if (availableChats.none { it.id != chatId }) {
                    Text("لا توجد محادثات أخرى متاحة لإعادة التوجيه.")
                } else {
                    Column {
                        Text("اختر محادثة من القائمة:")
                        Spacer(Modifier.height(8.dp))
                        availableChats.filter { it.id != chatId }.forEach { destination ->
                            Row(
                                Modifier.fillMaxWidth()
                                    .clickable { selectedForwardChat = destination.id }
                                    .padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(
                                    selected = selectedForwardChat == destination.id,
                                    onClick = { selectedForwardChat = destination.id }
                                )
                                Text(destination.name, modifier = Modifier.padding(start = 8.dp))
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val destination = selectedForwardChat ?: return@TextButton
                        scope.launch {
                            runCatching { repository.forwardMessage(target.id, destination) }
                                .onSuccess { forwardingMessage = null }
                                .onFailure { reportFailure("تعذرت إعادة التوجيه إلى المحادثة المختارة.") }
                        }
                    },
                    enabled = selectedForwardChat != null && selectedForwardChat != chatId
                ) { Text("توجيه محلي") }
            },
            dismissButton = {
                TextButton(onClick = { forwardingMessage = null }) { Text("إلغاء") }
            }
        )
    }
}

@Composable
private fun MessageBubble(
    message: LocalMessageEntity,
    replyText: String?,
    onReply: () -> Unit,
    onTogglePin: () -> Unit,
    onForward: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    var menuExpanded by remember(message.id) { mutableStateOf(false) }

    Column(
        Modifier.fillMaxWidth().padding(vertical = 4.dp),
        horizontalAlignment = Alignment.End
    ) {
        Row(
            modifier = Modifier.widthIn(max = 300.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.End
        ) {
            Column(
                Modifier.weight(1f, fill = false).clip(RoundedCornerShape(12.dp))
                    .background(LMLinePalette.outgoingBubble).padding(9.dp)
            ) {
                if (message.isPinned) {
                    Text("رسالة مثبتة", color = LMLinePalette.primary, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                }
                if (message.forwardedFromMessageId != null) {
                    Text("رسالة معاد توجيهها", color = LMLinePalette.textSecondary, fontSize = 10.sp)
                }
                if (message.replyToMessageId != null) {
                    Text(
                        replyText?.let { "رد: $it" } ?: "رد على رسالة سابقة",
                        color = LMLinePalette.textSecondary,
                        fontSize = 11.sp,
                        maxLines = 2
                    )
                }
                message.attachmentUri?.let { AttachmentPreview(uri = Uri.parse(it)) }
                if (message.text.isNotBlank()) {
                    Text(message.text, color = LMLinePalette.textPrimary)
                }
                if (message.editedAt != null) {
                    Text("تم التعديل", color = LMLinePalette.textSecondary, fontSize = 9.sp)
                }
            }
            Box {
                TextButton(onClick = { menuExpanded = true }, contentPadding = PaddingValues(horizontal = 5.dp)) {
                    Text("⋮", color = LMLinePalette.primary, fontSize = 20.sp)
                }
                DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                    DropdownMenuItem(
                        text = { Text("رد") },
                        onClick = { menuExpanded = false; onReply() }
                    )
                    DropdownMenuItem(
                        text = { Text(if (message.isPinned) "إلغاء التثبيت" else "تثبيت") },
                        onClick = { menuExpanded = false; onTogglePin() }
                    )
                    DropdownMenuItem(
                        text = { Text("إعادة توجيه") },
                        onClick = { menuExpanded = false; onForward() }
                    )
                    if (message.attachmentUri == null) {
                        DropdownMenuItem(
                            text = { Text("تعديل") },
                            onClick = { menuExpanded = false; onEdit() }
                        )
                    }
                    DropdownMenuItem(
                        text = { Text("حذف") },
                        onClick = { menuExpanded = false; onDelete() }
                    )
                }
            }
        }
    }
}

@Composable
private fun AttachmentPreview(uri: Uri) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val mimeType = remember(uri) { context.contentResolver.getType(uri).orEmpty() }
    val displayName = remember(uri) {
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else null
                }
        }.getOrNull() ?: uri.lastPathSegment ?: "مرفق"
    }

    if (mimeType.startsWith("image/")) {
        AsyncImage(
            model = uri,
            contentDescription = "صورة مرفقة: $displayName",
            modifier = Modifier.fillMaxWidth().heightIn(max = 220.dp).clip(RoundedCornerShape(8.dp)),
            contentScale = ContentScale.Fit
        )
    } else {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                .background(Color.White.copy(alpha = .65f)).padding(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Default.AttachFile, contentDescription = null, tint = LMLinePalette.primary)
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text(displayName, color = LMLinePalette.textPrimary, fontWeight = FontWeight.Medium, maxLines = 2)
                Text(
                    when {
                        mimeType.startsWith("video/") -> "فيديو"
                        mimeType.startsWith("audio/") -> "ملف صوتي"
                        mimeType == "application/pdf" -> "مستند PDF"
                        mimeType.startsWith("text/") -> "ملف نصي"
                        else -> "ملف مرفق"
                    },
                    color = LMLinePalette.textSecondary,
                    fontSize = 11.sp
                )
            }
        }
    }
}
