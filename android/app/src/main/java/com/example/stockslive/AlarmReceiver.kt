package com.example.stockslive

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.net.Uri
import android.util.Log

class AlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (MainActivity.active) {
            Log.d("StocksLive", "app foreground, web handles the ring")
            return
        }
        val id = intent.getStringExtra("id") ?: return
        val title = intent.getStringExtra("title")?.ifEmpty { "到点提醒" } ?: "到点提醒"
        val body = intent.getStringExtra("body") ?: ""
        val nm = context.getSystemService(NotificationManager::class.java) ?: return

        val channel = NotificationChannel(CHANNEL_ID, "到点提醒", NotificationManager.IMPORTANCE_HIGH)
        channel.description = "日程 / 专注 / 值班到点提醒"
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        channel.setSound(Uri.parse("android.resource://" + context.packageName + "/" + R.raw.alarm), attrs)
        channel.enableVibration(true)
        channel.vibrationPattern = longArrayOf(0, 400, 200, 400)
        nm.createNotificationChannel(channel)

        val full = Intent(context, AlarmActivity::class.java).apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP
            )
            putExtra("id", id)
            putExtra("title", title)
            putExtra("body", body)
        }
        val pi = PendingIntent.getActivity(
            context, id.hashCode(), full,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val n = Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_alarm)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(Notification.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setContentIntent(pi)
            .setFullScreenIntent(pi, true)
            .setCategory(Notification.CATEGORY_ALARM)
            .build()

        nm.notify(id.hashCode(), n)

        try {
            AlarmService.start(context, id, title, body)
        } catch (e: Exception) {
            Log.w("StocksLive", "无法启动响铃服务，退回一次性通知", e)
        }
    }

    companion object {
        private const val CHANNEL_ID = "wk-alarm"
    }
}
