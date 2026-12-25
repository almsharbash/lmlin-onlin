package com.lmline.app

import android.content.SharedPreferences
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import org.json.JSONArray
import org.json.JSONObject

// Stored under the cache_ prefix so logout removes them with the account data.
fun stars(prefs: SharedPreferences): List<JSONObject> = cached(prefs, "stars")

fun toggleStar(prefs: SharedPreferences, chat: String, m: JSONObject): List<JSONObject> {
    val id = m.getString("id")
    val old = stars(prefs)
    val next = if (old.any { it.getString("id") == id }) old.filter { it.getString("id") != id }
        else old + JSONObject().put("id", id).put("chat", chat).put("body", m.getString("body")).put("created_at", m.getString("created_at"))
    saveCache(prefs, "stars", JSONObject().put("items", JSONArray(next)))
    return next
}

@Composable
fun StarredDialog(prefs: SharedPreferences, close: () -> Unit) {
    val list = remember { stars(prefs).reversed() }
    AlertDialog(
        onDismissRequest = close,
        title = { Text("الرسائل المميزة") },
        text = {
            LazyColumn {
                if (list.isEmpty()) item { Text("لا توجد رسائل مميزة") }
                items(list) {
                    ListItem(headlineContent = { Text(preview(it.getString("body")).trimEnd('\u2064')) },
                        supportingContent = { Text(it.getString("created_at").take(10) + " · " + clock(it.getString("created_at"))) })
                }
            }
        },
        confirmButton = { TextButton(close) { Text("إغلاق") } }
    )
}

@Composable
fun InfoDialog(members: List<JSONObject>, close: () -> Unit) {
    AlertDialog(
        onDismissRequest = close,
        title = { Text("معلومات الرسالة") },
        text = {
            Column {
                members.forEach {
                    val state = when (it.getInt("status")) { 2 -> "✓✓ قُرئت"; 1 -> "✓✓ وصلت"; else -> "✓ أُرسلت" }
                    Text("${it.getString("username")}: $state")
                }
            }
        },
        confirmButton = { TextButton(close) { Text("إغلاق") } }
    )
}
