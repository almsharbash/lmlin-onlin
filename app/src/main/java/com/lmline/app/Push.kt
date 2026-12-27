package com.lmline.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import org.json.JSONObject
import kotlin.coroutines.resume

fun createChannels(context: Context) {
    if (Build.VERSION.SDK_INT < 26) return
    val manager = context.getSystemService(NotificationManager::class.java)
    manager.createNotificationChannel(NotificationChannel("sync", "الاتصال", NotificationManager.IMPORTANCE_MIN))
    manager.createNotificationChannel(NotificationChannel("messages", "الرسائل", NotificationManager.IMPORTANCE_HIGH))
    manager.createNotificationChannel(NotificationChannel("calls", "المكالمات", NotificationManager.IMPORTANCE_HIGH).apply {
        setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE),
            AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE).build())
        enableVibration(true)
    })
}

fun note(context: Context, channel: String, title: String, text: String): Notification =
    NotificationCompat.Builder(context, channel).setSmallIcon(android.R.drawable.stat_notify_chat)
        .setContentTitle(title).setContentText(text).setAutoCancel(true)
        .setContentIntent(PendingIntent.getActivity(context, 0, Intent(context, OnlineActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE)).build()

fun showIncoming(context: Context, chat: String, title: String, body: String) {
    val prefs = context.getSharedPreferences("session", Context.MODE_PRIVATE)
    val call = body.startsWith("📞|")
    if (!prefs.contains("token") || chat in prefs.getStringSet("muted", emptySet())!! || (appVisible && !call)) return
    createChannels(context)
    val manager = context.getSystemService(NotificationManager::class.java)
    if (!call) { manager.notify(chat.hashCode(), note(context, "messages", title, preview(body))); return }
    val parts = body.split("|")
    val link = "$SERVER/call/${parts.getOrNull(1)}?video=${parts.getOrNull(2)}"
    val answer = PendingIntent.getActivity(context, parts.getOrNull(1).hashCode(), Intent(Intent.ACTION_VIEW, Uri.parse(link)),
        PendingIntent.FLAG_IMMUTABLE)
    val ring = NotificationCompat.Builder(context, "calls").setSmallIcon(android.R.drawable.stat_sys_phone_call)
        .setContentTitle(title).setContentText(if (parts.getOrNull(2) == "1") "مكالمة فيديو واردة" else "مكالمة صوتية واردة")
        .setCategory(NotificationCompat.CATEGORY_CALL).setPriority(NotificationCompat.PRIORITY_MAX)
        .setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE))
        .setContentIntent(answer).addAction(android.R.drawable.stat_sys_phone_call, "رد", answer)
        .setAutoCancel(true).setTimeoutAfter(30_000).build()
    ring.flags = ring.flags or Notification.FLAG_INSISTENT
    manager.notify(chat.hashCode() + 1, ring)
}

/** Returns true when the server can send push messages, so polling is not needed. */
suspend fun registerPush(prefs: SharedPreferences): Boolean {
    val token = suspendCancellableCoroutine<String?> { next ->
        FirebaseMessaging.getInstance().token.addOnCompleteListener { next.resume(if (it.isSuccessful) it.result else null) }
    } ?: return false
    return call(prefs, "/api/v2/push", JSONObject().put("token", token)).optBoolean("enabled")
}

class PushService : FirebaseMessagingService() {
    override fun onMessageReceived(message: RemoteMessage) {
        val d = message.data
        showIncoming(this, d["chat"] ?: return, d["title"] ?: "LM Line", d["body"] ?: return)
    }

    override fun onNewToken(token: String) {
        val prefs = getSharedPreferences("session", MODE_PRIVATE)
        if (!prefs.contains("token")) return
        CoroutineScope(Dispatchers.IO).launch { runCatching { call(prefs, "/api/v2/push", JSONObject().put("token", token)) } }
    }
}
