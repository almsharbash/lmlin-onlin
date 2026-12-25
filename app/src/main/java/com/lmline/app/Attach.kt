package com.lmline.app

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.location.Location
import android.location.LocationManager
import android.os.CancellationSignal
import android.provider.ContactsContract.CommonDataKinds.Phone
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat

private fun locate(context: Context, send: (String) -> Unit, fail: (String) -> Unit) {
    val manager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    if (!LocationManagerCompat.isLocationEnabled(manager)) {
        fail("شغّل خدمة الموقع ثم أعد المحاولة")
        context.startActivity(Intent(android.provider.Settings.ACTION_LOCATION_SOURCE_SETTINGS))
        return
    }
    fun deliver(l: Location) = send("📍 موقعي\nhttps://maps.google.com/?q=${l.latitude},${l.longitude}")
    runCatching {
        val enabled = manager.getProviders(true)
        val order = listOf("fused", "gps", "network").filter { it in enabled }
        fun attempt(i: Int) {
            if (i >= order.size) {
                val last = enabled.mapNotNull { runCatching { manager.getLastKnownLocation(it) }.getOrNull() }.maxByOrNull { it.time }
                if (last != null && System.currentTimeMillis() - last.time < 10 * 60_000) deliver(last)
                else fail("تعذر تحديد الموقع، جرّب قرب نافذة")
                return
            }
            LocationManagerCompat.getCurrentLocation(manager, order[i], null as CancellationSignal?,
                ContextCompat.getMainExecutor(context)) { l: Location? -> if (l != null) deliver(l) else attempt(i + 1) }
        }
        fail("جارٍ تحديد موقعك…")
        attempt(0)
    }.onFailure { fail("اسمح بالوصول الدقيق إلى الموقع") }
}

@Composable
fun AttachButton(file: () -> Unit, send: (String) -> Unit, fail: (String) -> Unit) {
    var menu by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        if (result.values.any { it }) locate(context, send, fail) else fail("اسمح بالوصول إلى الموقع")
    }
    val contact = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val uri = result.data?.data
        if (result.resultCode == Activity.RESULT_OK && uri != null) runCatching {
            context.contentResolver.query(uri, arrayOf(Phone.DISPLAY_NAME, Phone.NUMBER), null, null, null)?.use {
                if (it.moveToFirst()) send("👤 ${it.getString(0)}\n${it.getString(1)}")
            }
        }.onFailure { fail("تعذر قراءة جهة الاتصال") }
    }
    Box {
        Tool(Icons.Default.AttachFile, "إرفاق", Color.Gray) { menu = true }
        DropdownMenu(menu, { menu = false }) {
            DropdownMenuItem({ Text("📄 ملف أو صورة") }, { menu = false; file() })
            DropdownMenuItem({ Text("📍 موقعي الحالي") }, {
                menu = false
                permission.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
            })
            DropdownMenuItem({ Text("👤 جهة اتصال") }, {
                menu = false
                runCatching { contact.launch(Intent(Intent.ACTION_PICK, Phone.CONTENT_URI)) }.onFailure { fail("لا يوجد تطبيق جهات اتصال") }
            })
        }
    }
}
