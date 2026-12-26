package com.lmline.app

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

const val SERVER = "https://lmline.non1975-com.workers.dev"
const val DOWNLOAD = "https://github.com/almsharbash/lmline-download/releases/latest/download/LMLine.apk"

suspend fun shareInvite(context: Context, prefs: SharedPreferences) {
    val code = call(prefs, "/api/v2/invite").optString("code")
    val text = "انضم إليّ في LM Line 💬\nنزّل التطبيق وثبّته:\n$DOWNLOAD\nثم اضغط «حساب جديد»." +
        if (code.isNotEmpty()) "\nرمز الدعوة: $code" else ""
    context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "دعوة"))
}

suspend fun shareApp(context: Context) {
    val apk = withContext(Dispatchers.IO) {
        File(context.applicationInfo.sourceDir).copyTo(File(context.cacheDir, "LMLine.apk"), overwrite = true)
    }
    val uri = FileProvider.getUriForFile(context, "com.lmline.app.files", apk)
    val send = Intent(Intent.ACTION_SEND).setType("application/vnd.android.package-archive")
        .putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    context.startActivity(Intent.createChooser(send, "مشاركة التطبيق"))
}
