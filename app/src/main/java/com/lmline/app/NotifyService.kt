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

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val manager = getSystemService(NotificationManager::class.java)
        createChannels(this)
        val status = note(this, "sync", "LM Line", "بانتظار الرسائل")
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
                        if (it.getInt("unread") > (old[id] ?: 0))
                            showIncoming(this@NotifyService, id, it.getString("title"), it.getString("preview"))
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
