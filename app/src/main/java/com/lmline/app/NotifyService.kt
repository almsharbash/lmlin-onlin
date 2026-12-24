package com.lmline.app

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.net.Uri
import android.app.Notification
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.*

var appVisible = false

class NotifyService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var job: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    private fun note(channel: String, title: String, text: String) = NotificationCompat.Builder(this, channel)
        .setSmallIcon(android.R.drawable.stat_notify_chat).setContentTitle(title).setContentText(text).setAutoCancel(true)
        .setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, OnlineActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE)).build()

    private fun ring(server: String, caller: String, body: String): Notification {
        val parts = body.split("|")
        val link = server.trim().trimEnd('/') + "/call/${parts.getOrNull(1)}?video=${parts.getOrNull(2)}"
        val answer = PendingIntent.getActivity(this, parts.getOrNull(1).hashCode(), Intent(Intent.ACTION_VIEW, Uri.parse(link)),
            PendingIntent.FLAG_IMMUTABLE)
        val notification = NotificationCompat.Builder(this, "calls").setSmallIcon(android.R.drawable.stat_sys_phone_call)
            .setContentTitle(caller).setContentText(if (parts.getOrNull(2) == "1") "مكالمة فيديو واردة" else "مكالمة صوتية واردة")
            .setCategory(NotificationCompat.CATEGORY_CALL).setPriority(NotificationCompat.PRIORITY_MAX)
            .setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE))
            .setContentIntent(answer).addAction(android.R.drawable.stat_sys_phone_call, "رد", answer)
            .setAutoCancel(true).setTimeoutAfter(30_000).build()
        notification.flags = notification.flags or Notification.FLAG_INSISTENT
        return notification
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(NotificationChannel("sync", "الاتصال", NotificationManager.IMPORTANCE_MIN))
            manager.createNotificationChannel(NotificationChannel("calls", "المكالمات", NotificationManager.IMPORTANCE_HIGH).apply {
                setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE),
                    AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE).build())
                enableVibration(true)
            })
            manager.createNotificationChannel(NotificationChannel("messages", "الرسائل", NotificationManager.IMPORTANCE_HIGH))
        }
        val status = note("sync", "LM Line", "بانتظار الرسائل")
        if (Build.VERSION.SDK_INT >= 29) startForeground(1, status, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        else startForeground(1, status)
        if (job == null) job = scope.launch {
            val prefs = getSharedPreferences("session", MODE_PRIVATE)
            var seen: Map<String, Int>? = null
            while (prefs.contains("token")) {
                try {
                    val items = call(prefs, "/api/v2/chats").items()
                    val old = seen
                    if (old != null && !appVisible) items.forEach {
                        val id = it.getString("id")
                        if (it.getInt("unread") > (old[id] ?: 0) && id !in prefs.getStringSet("muted", emptySet())!!)
                            if (it.getString("preview").startsWith("📞|"))
                                manager.notify(id.hashCode() + 1, ring(prefs.getString("url", "")!!, it.getString("title"), it.getString("preview")))
                            else manager.notify(id.hashCode(), note("messages", it.getString("title"), preview(it.getString("preview"))))
                    }
                    seen = items.associate { it.getString("id") to it.getInt("unread") }
                } catch (e: CancellationException) { throw e } catch (e: Exception) { }
                delay(15000)
            }
            stopSelf()
        }
        return START_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) { stopSelf() }
    override fun onDestroy() { scope.cancel() }
}
