package com.lmline.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

private val BrandBlue = LMLinePalette.primary
private data class Chat(
    val id: String,
    val name: String,
    val preview: String = "لا توجد رسائل بعد",
    val time: String = "",
    val unread: Int = 0
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            LMLineTheme {
                val database = remember { LMLineDatabase.getInstance(this@MainActivity) }
                val dataScopeProvider = remember { DeviceLocalDataScopeProvider }
                val messageRepository = remember { RoomLocalMessageRepository(database.messageDao(), dataScopeProvider) }
                val conversationRepository = remember {
                    RoomLocalConversationRepository(database.conversationDao(), dataScopeProvider)
                }
                val contactRepository = remember { RoomLocalContactRepository(database.contactDao(), dataScopeProvider) }
                LmlineApp(messageRepository, conversationRepository, contactRepository)
            }
        }
    }
}

@Composable
private fun LmlineApp(
    repository: LocalMessageRepository,
    conversationRepository: LocalConversationRepository,
    contactRepository: LocalContactRepository
) {
    var selected by remember { mutableStateOf<Chat?>(null) }
    var tab by remember { mutableIntStateOf(0) }
    var searchQuery by remember { mutableStateOf("") }
    var showNewConversation by remember { mutableStateOf(false) }
    var newConversationTitle by remember { mutableStateOf("") }
    var creationError by remember { mutableStateOf<String?>(null) }
    var managedChat by remember { mutableStateOf<Chat?>(null) }
    var showRenameDialog by remember { mutableStateOf(false) }
    var showDeleteDialog by remember { mutableStateOf(false) }
    var renameTitle by remember { mutableStateOf("") }
    var managementError by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val storedConversations by conversationRepository.observeConversations()
        .collectAsState(initial = emptyList())
    val chats = remember(storedConversations) {
        storedConversations.map { Chat(id = it.id, name = it.title) }
    }
    val filteredChats = remember(chats, searchQuery) {
        if (searchQuery.isBlank()) chats
        else chats.filter { it.name.contains(searchQuery.trim(), ignoreCase = true) }
    }

    if (selected != null) {
        ConversationScreen(
            chatId = selected!!.id,
            name = selected!!.name,
            availableChats = chats.map { ConversationTarget(it.id, it.name) },
            repository = repository,
            isGroup = storedConversations.firstOrNull { it.id == selected!!.id }?.type == "GROUP",
            conversationRepository = conversationRepository,
            contactRepository = contactRepository,
            onBack = { selected = null }
        )
    } else {
        Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
            Row(
                Modifier.fillMaxWidth().background(BrandBlue).padding(horizontal = 16.dp, vertical = 13.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Lmline", color = Color.White, fontSize = 25.sp, fontWeight = FontWeight.Bold)
                    Text("تواصل أقرب، أينما كنت", color = Color.White.copy(alpha = .82f), fontSize = 12.sp)
                }
                IconButton(onClick = { tab = 4 }) {
                    Icon(Icons.Default.Settings, "الإعدادات", tint = Color.White)
                }
                IconButton(onClick = { }) {
                    Icon(Icons.Default.MoreVert, "المزيد", tint = Color.White)
                }
            }
            Row(Modifier.fillMaxWidth().background(BrandBlue)) {
                listOf("المحادثات", "الحالة", "المكالمات", "جهات الاتصال").forEachIndexed { index, label ->
                    Column(
                        Modifier.weight(1f).clickable {
                            tab = index
                            searchQuery = ""
                        }.padding(vertical = 11.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            label,
                            color = Color.White,
                            fontWeight = if (tab == index) FontWeight.Bold else FontWeight.Normal
                        )
                        Spacer(Modifier.height(4.dp))
                        Box(
                            Modifier.width(42.dp).height(3.dp)
                                .background(if (tab == index) Color.White else Color.Transparent)
                        )
                    }
                }
            }
            when (tab) {
                0 -> {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                        placeholder = { Text("ابحث عن محادثة") },
                        leadingIcon = { Icon(Icons.Default.Search, contentDescription = "بحث") },
                        trailingIcon = {
                            if (searchQuery.isNotEmpty()) {
                                IconButton(onClick = { searchQuery = "" }) {
                                    Icon(Icons.Default.Close, contentDescription = "مسح البحث")
                                }
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(28.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            unfocusedContainerColor = LMLinePalette.surfaceVariant,
                            focusedContainerColor = LMLinePalette.surface
                        )
                    )
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        if (filteredChats.isEmpty()) {
                            Column(
                                Modifier.align(Alignment.Center).padding(28.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(
                                    if (searchQuery.isBlank()) "لا توجد محادثات حتى الآن"
                                    else "لا توجد محادثات مطابقة",
                                    color = LMLinePalette.textSecondary,
                                    fontWeight = FontWeight.SemiBold
                                )
                                if (searchQuery.isBlank()) {
                                    Spacer(Modifier.height(6.dp))
                                    Text(
                                        "أنشئ محادثة محلية للبدء. لن تُرسل رسائل إلى أشخاص آخرين قبل تفعيل الاتصال.",
                                        color = LMLinePalette.textSecondary,
                                        fontSize = 12.sp
                                    )
                                }
                            }
                        } else {
                            LazyColumn(Modifier.fillMaxSize()) {
                                items(filteredChats, key = { it.id }) { chat ->
                                    ConversationListItem(
                                        name = chat.name,
                                        preview = chat.preview,
                                        time = chat.time,
                                        unread = chat.unread,
                                        onClick = { selected = chat },
                                        onManageClick = {
                                            managedChat = chat
                                            renameTitle = chat.name
                                            managementError = null
                                        }
                                    )
                                }
                            }
                        }
                        FloatingActionButton(
                            onClick = {
                                newConversationTitle = ""
                                creationError = null
                                showNewConversation = true
                            },
                            modifier = Modifier.align(Alignment.BottomEnd).padding(18.dp),
                            containerColor = LMLinePalette.primary,
                            contentColor = Color.White
                        ) {
                            Icon(Icons.Default.Add, contentDescription = "إنشاء محادثة جديدة")
                        }
                    }
                }
                1 -> CenterLabel("الحالة — لم تُفعّل بعد")
                2 -> CenterLabel("المكالمات — لم تُفعّل بعد")
                3 -> ContactsScreen(
                    contactRepository = contactRepository,
                    conversationRepository = conversationRepository,
                    onOpenConversation = { id, name -> selected = Chat(id, name) }
                )
                else -> CenterLabel("إعدادات Lmline — قيد التنفيذ")
            }
            SnackbarHost(hostState = snackbarHostState)
        }
    }

    if (showNewConversation) {
        AlertDialog(
            onDismissRequest = { showNewConversation = false },
            title = { Text("محادثة جديدة") },
            text = {
                Column {
                    Text(
                        "أنشئ مساحة محادثة محلية على هذا الجهاز. إضافة جهات الاتصال والإرسال الشبكي ستأتي في مراحل لاحقة.",
                        color = LMLinePalette.textSecondary,
                        fontSize = 13.sp
                    )
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = newConversationTitle,
                        onValueChange = {
                            newConversationTitle = it
                            creationError = null
                        },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        label = { Text("اسم المحادثة") },
                        isError = creationError != null
                    )
                    creationError?.let {
                        Text(it, color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        scope.launch {
                            runCatching {
                                conversationRepository.createConversation(newConversationTitle)
                            }.onSuccess { id ->
                                showNewConversation = false
                                selected = Chat(id, newConversationTitle.trim())
                            }.onFailure { error ->
                                creationError = when {
                                    newConversationTitle.isBlank() -> "أدخل اسم المحادثة أولاً."
                                    newConversationTitle.trim().length > 60 -> "الاسم طويل؛ الحد الأقصى 60 حرفاً."
                                    else -> "تعذر إنشاء المحادثة. حاول مرة أخرى."
                                }
                            }
                        }
                    },
                    enabled = newConversationTitle.isNotBlank()
                ) { Text("إنشاء") }
            },
            dismissButton = {
                TextButton(onClick = { showNewConversation = false }) { Text("إلغاء") }
            }
        )
    }

    if (managedChat != null && !showRenameDialog && !showDeleteDialog) {
        AlertDialog(
            onDismissRequest = { managedChat = null },
            title = { Text(managedChat!!.name) },
            text = { Text("إدارة هذه المحادثة المحلية") },
            confirmButton = {
                TextButton(onClick = {
                    renameTitle = managedChat!!.name
                    managementError = null
                    showRenameDialog = true
                }) { Text("إعادة التسمية") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = {
                        managementError = null
                        showDeleteDialog = true
                    }) { Text("حذف", color = MaterialTheme.colorScheme.error) }
                    TextButton(onClick = { managedChat = null }) { Text("إلغاء") }
                }
            }
        )
    }

    if (showRenameDialog && managedChat != null) {
        AlertDialog(
            onDismissRequest = { showRenameDialog = false; managedChat = null },
            title = { Text("إعادة تسمية المحادثة") },
            text = {
                Column {
                    OutlinedTextField(
                        value = renameTitle,
                        onValueChange = { renameTitle = it; managementError = null },
                        singleLine = true,
                        label = { Text("الاسم الجديد") },
                        isError = managementError != null
                    )
                    managementError?.let { Text(it, color = MaterialTheme.colorScheme.error, fontSize = 12.sp) }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = renameTitle.isNotBlank(),
                    onClick = {
                        val target = managedChat ?: return@TextButton
                        scope.launch {
                            runCatching { conversationRepository.renameConversation(target.id, renameTitle) }
                                .onSuccess {
                                    selected = null
                                    showRenameDialog = false
                                    managedChat = null
                                }
                                .onFailure {
                                    managementError = when {
                                        renameTitle.isBlank() -> "أدخل اسماً صالحاً."
                                        renameTitle.trim().length > 60 -> "الحد الأقصى 60 حرفاً."
                                        else -> "تعذرت إعادة التسمية. حاول مجدداً."
                                    }
                                }
                        }
                    }
                ) { Text("حفظ") }
            },
            dismissButton = {
                TextButton(onClick = { showRenameDialog = false; managedChat = null }) { Text("إلغاء") }
            }
        )
    }

    if (showDeleteDialog && managedChat != null) {
        AlertDialog(
            onDismissRequest = { showDeleteDialog = false; managedChat = null },
            title = { Text("حذف المحادثة؟") },
            text = {
                Text("سيتم حذف «${managedChat!!.name}» ورسائلها المحفوظة على هذا الجهاز. لا يمكن التراجع عن هذا الإجراء.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val target = managedChat ?: return@TextButton
                        scope.launch {
                            runCatching { conversationRepository.deleteConversation(target.id) }
                                .onSuccess {
                                    if (selected?.id == target.id) selected = null
                                    showDeleteDialog = false
                                    managedChat = null
                                    snackbarHostState.showSnackbar("تم حذف المحادثة من هذا الجهاز")
                                }
                                .onFailure {
                                    managementError = "تعذر حذف المحادثة. حاول مجدداً."
                                }
                        }
                    }
                ) { Text("حذف نهائياً", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteDialog = false; managedChat = null }) { Text("إلغاء") }
            }
        )
    }

}

@Composable
private fun CenterLabel(value: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(value, color = LMLinePalette.textSecondary)
    }
}
