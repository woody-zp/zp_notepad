package com.example.stockslive

import android.app.AlarmManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject

object AlarmScheduler {

    private const val PREFS = "stockslive"
    private const val KEY = "scheduled_json"

    fun schedule(context: Context, id: String, title: String, body: String, whenMs: Long) {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        val intent = Intent(context, AlarmReceiver::class.java).apply {
            putExtra("id", id)
            putExtra("title", title)
            putExtra("body", body)
        }
        val pi = PendingIntent.getBroadcast(
            context, id.hashCode(), intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !am.canScheduleExactAlarms()) {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, whenMs, pi)
            } else {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, whenMs, pi)
            }
        } catch (_: SecurityException) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, whenMs, pi)
        }
    }

    fun cancel(context: Context, id: String) {
        if (id.isEmpty()) return
        val am = context.getSystemService(AlarmManager::class.java)
        val intent = Intent(context, AlarmReceiver::class.java)
        val pi = PendingIntent.getBroadcast(
            context, id.hashCode(), intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        if (pi != null) {
            am?.cancel(pi)
            pi.cancel()
        }
        context.getSystemService(NotificationManager::class.java)?.cancel(id.hashCode())
    }

    fun remove(context: Context, id: String) {
        cancel(context, id)
        val arr = load(context)
        val out = JSONArray()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (o.optString("id") != id) out.put(o)
        }
        save(context, out)
    }

    fun upsert(context: Context, id: String, title: String, body: String, whenMs: Long) {
        val arr = load(context)
        val out = JSONArray()
        var found = false
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (o.optString("id") == id) {
                out.put(item(id, title, body, whenMs))
                found = true
            } else {
                out.put(o)
            }
        }
        if (!found) out.put(item(id, title, body, whenMs))
        save(context, out)
        schedule(context, id, title, body, whenMs)
    }

    fun saveList(context: Context, items: List<JSONObject>) {
        val arr = JSONArray()
        items.forEach { arr.put(it) }
        save(context, arr)
    }

    fun item(id: String, title: String, body: String, whenMs: Long): JSONObject =
        JSONObject()
            .put("id", id)
            .put("title", title)
            .put("body", body)
            .put("when", whenMs)

    fun rescheduleAll(context: Context) {
        val arr = load(context)
        val now = System.currentTimeMillis()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val whenMs = o.optLong("when")
            if (whenMs <= now) continue
            schedule(context, o.optString("id"), o.optString("title"), o.optString("body"), whenMs)
        }
    }

    private fun load(context: Context): JSONArray {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, "[]")
        return try {
            JSONArray(raw)
        } catch (_: Exception) {
            JSONArray()
        }
    }

    private fun save(context: Context, arr: JSONArray) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY, arr.toString()).apply()
    }
}
