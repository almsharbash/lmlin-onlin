package com.lmline.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

@Composable
fun ContactsScreen(
    contactRepository: LocalContactRepository,
    conversationRepository: LocalConversationRepository,
    onOpenConversation: (String, String) -> Unit
) {
    val contacts by contactRepository.observeContacts().collectAsState(initial = emptyList())
    val scope = rememberCoroutineScope()
    var search by remember { mutableStateOf("") }
    var showEditor by remember { mutableStateOf(false) }
    var editingContact by remember { mutableStateOf<LocalContactEntity?>(null) }
    var deletingContact by remember { mutableStateOf<LocalContactEntity?>(null) }
    var showGroupCreator by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

    val filtered = remember(contacts, search) {
        if (search.isBlank()) contacts
        else contacts.filter {
            it.displayName.contains(search.trim(), ignoreCase = true) ||
                (it.phoneNumber?.contains(search.trim(), ignoreCase = true) == true)
        }
    }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text("جهات الاتصال", fontSize = 21.sp, fontWeight = FontWeight.Bold)
                Text("${contacts.size} جهة محفوظة على هذا الجهاز", color = LMLinePalette.textSecondary, fontSize = 12.sp)
            }
            TextButton(onClick = { showGroupCreator = true; error = null }) {
                Text("مجموعة")
            }
            FloatingActionButton(
                onClick = { editingContact = null; error = null; showEditor = true },
                containerColor = LMLinePalette.primary,
                contentColor = Color.White,
                modifier = Modifier.size(46.dp)
            ) { Icon(Icons.Default.Add, contentDescription = "إضافة جهة اتصال") }
        }
        OutlinedTextField(
            value = search,
            onValueChange = { search = it },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp),
            placeholder = { Text("ابحث بالاسم أو الرقم") },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = "بحث") },
            trailingIcon = {
                if (search.isNotEmpty()) IconButton(onClick = { search = "" }) {
                    Icon(Icons.Default.Close, contentDescription = "مسح")
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(26.dp)
        )
        if (filtered.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text(
                    if (search.isBlank()) "لا توجد جهات اتصال بعد. أضف جهة اتصال للبدء."
                    else "لا توجد نتائج مطابقة",
                    color = LMLinePalette.textSecondary
                )
            }
        } else {
            LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
                items(filtered, key = { it.id }) { contact ->
                    Row(
                        Modifier.fillMaxWidth().clickable {
                            scope.launch {
                                runCatching {
                                    conversationRepository.openDirectConversation(contact.id, contact.displayName)
                                }.onSuccess { id -> onOpenConversation(id, contact.displayName) }
                                  .onFailure { error = "تعذر فتح محادثة محلية." }
                            }
                        }.padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            Modifier.size(44.dp).background(LMLinePalette.surfaceVariant, CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(contact.displayName.take(1), color = LMLinePalette.primary, fontWeight = FontWeight.Bold)
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(contact.displayName, fontWeight = FontWeight.SemiBold)
                            contact.phoneNumber?.takeIf { it.isNotBlank() }?.let {
                                Text(it, color = LMLinePalette.textSecondary, fontSize = 12.sp)
                            }
                        }
                        TextButton(onClick = { editingContact = contact; error = null; showEditor = true }) {
                            Text("تعديل")
                        }
                        TextButton(onClick = { deletingContact = contact }) {
                            Text("حذف", color = MaterialTheme.colorScheme.error)
                        }
                    }
                    HorizontalDivider(color = LMLinePalette.surfaceVariant)
                }
            }
        }
        Text(
            "جهات الاتصال والمحادثات هنا محلية على الجهاز؛ لا يتم إرسال دعوات أو رسائل عبر الشبكة حالياً.",
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            color = LMLinePalette.textSecondary,
            fontSize = 11.sp
        )
    }

    if (showEditor) {
        ContactEditorDialog(
            initial = editingContact,
            error = error,
            busy = busy,
            onDismiss = { showEditor = false },
            onSave = { name, phone, note ->
                scope.launch {
                    busy = true
                    runCatching {
                        val current = editingContact
                        if (current == null) contactRepository.createContact(name, phone, note)
                        else contactRepository.updateContact(current.id, name, phone, note)
                    }.onSuccess {
                        showEditor = false
                        error = null
                    }.onFailure {
                        error = when {
                            name.isBlank() -> "أدخل اسم جهة الاتصال."
                            name.trim().length > 60 -> "الاسم يتجاوز 60 حرفاً."
                            phone.length > 30 -> "رقم الهاتف يتجاوز 30 حرفاً."
                            note.length > 200 -> "الملاحظة تتجاوز 200 حرف."
                            else -> "تعذر حفظ جهة الاتصال. تحقق من البيانات وحاول مجدداً."
                        }
                    }
                    busy = false
                }
            }
        )
    }

    deletingContact?.let { contact ->
        AlertDialog(
            onDismissRequest = { deletingContact = null },
            title = { Text("حذف جهة الاتصال؟") },
            text = { Text("سيتم حذف «${contact.displayName}» من هذا الجهاز وإزالته من عضويات المجموعات المحلية.") },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        runCatching { contactRepository.deleteContact(contact.id) }
                            .onSuccess { deletingContact = null }
                            .onFailure { error = "تعذر حذف جهة الاتصال." }
                    }
                }) { Text("حذف", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { deletingContact = null }) { Text("إلغاء") } }
        )
    }

    if (showGroupCreator) {
        GroupCreatorDialog(
            contacts = contacts,
            error = error,
            busy = busy,
            onDismiss = { showGroupCreator = false },
            onCreate = { title, selectedIds ->
                scope.launch {
                    busy = true
                    runCatching { conversationRepository.createGroup(title, selectedIds) }
                        .onSuccess { id ->
                            showGroupCreator = false
                            onOpenConversation(id, title.trim())
                        }
                        .onFailure {
                            error = when {
                                title.isBlank() -> "أدخل اسم المجموعة."
                                selectedIds.isEmpty() -> "اختر جهة اتصال واحدة على الأقل."
                                else -> "تعذر إنشاء المجموعة. ربما حُذفت جهة اتصال أثناء العملية."
                            }
                        }
                    busy = false
                }
            }
        )
    }
}

@Composable
private fun ContactEditorDialog(
    initial: LocalContactEntity?,
    error: String?,
    busy: Boolean,
    onDismiss: () -> Unit,
    onSave: (String, String, String) -> Unit
) {
    var name by remember(initial?.id) { mutableStateOf(initial?.displayName.orEmpty()) }
    var phone by remember(initial?.id) { mutableStateOf(initial?.phoneNumber.orEmpty()) }
    var note by remember(initial?.id) { mutableStateOf(initial?.note.orEmpty()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "جهة اتصال جديدة" else "تعديل جهة الاتصال") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("الاسم") }, singleLine = true, enabled = !busy)
                OutlinedTextField(phone, { phone = it }, label = { Text("رقم الهاتف (اختياري)") }, singleLine = true, enabled = !busy)
                OutlinedTextField(note, { note = it }, label = { Text("ملاحظة (اختيارية)") }, enabled = !busy)
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, fontSize = 12.sp) }
            }
        },
        confirmButton = {
            TextButton(enabled = !busy && name.isNotBlank(), onClick = { onSave(name, phone, note) }) { Text(if (busy) "جارٍ الحفظ..." else "حفظ") }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !busy) { Text("إلغاء") } }
    )
}

@Composable
private fun GroupCreatorDialog(
    contacts: List<LocalContactEntity>,
    error: String?,
    busy: Boolean,
    onDismiss: () -> Unit,
    onCreate: (String, List<String>) -> Unit
) {
    var title by remember { mutableStateOf("") }
    val selectedIds = remember { mutableStateListOf<String>() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("إنشاء مجموعة محلية") },
        text = {
            Column {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("اسم المجموعة") },
                    singleLine = true,
                    enabled = !busy
                )
                Spacer(Modifier.height(8.dp))
                Text("اختر أعضاء المجموعة", fontWeight = FontWeight.SemiBold)
                if (contacts.isEmpty()) {
                    Text("أضف جهات اتصال أولاً.", color = LMLinePalette.textSecondary, fontSize = 12.sp)
                } else {
                    LazyColumn(Modifier.heightIn(max = 220.dp)) {
                        items(contacts, key = { it.id }) { contact ->
                            val checked = selectedIds.contains(contact.id)
                            Row(
                                Modifier.fillMaxWidth().clickable {
                                    if (checked) selectedIds.remove(contact.id) else selectedIds.add(contact.id)
                                }.padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = checked,
                                    onCheckedChange = { value ->
                                        if (value) selectedIds.add(contact.id) else selectedIds.remove(contact.id)
                                    },
                                    enabled = !busy
                                )
                                Text(contact.displayName)
                            }
                        }
                    }
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, fontSize = 12.sp) }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !busy && title.isNotBlank() && selectedIds.isNotEmpty(),
                onClick = { onCreate(title, selectedIds.toList()) }
            ) { Text(if (busy) "جارٍ الإنشاء..." else "إنشاء المجموعة") }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !busy) { Text("إلغاء") } }
    )
}
