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
        val id = intent.getStringExtra("id") ?: return
        // 测试通知（id 以 test- 开头）：即使 App 在前台也真弹一条系统通知，方便验证声音；
        // 真实提醒在前台仍交给网页自己响，避免双响。
        val isTest = id.startsWith("test-")
        if (MainActivity.active && !isTest) {
            Log.d("StocksLive", "app foreground, web handles the ring")
            return
        }
        val title = intent.getStringExtra("title")?.ifEmpty { "到点提醒" } ?: "到点提醒"
        val body = intent.getStringExtra("body") ?: ""
        val nm = context.getSystemService(NotificationManager::class.java) ?: return

        ensureChannel(nm, context)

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
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .build()

        nm.notify(id.hashCode(), n)

        try {
            AlarmService.start(context, id, title, body)
        } catch (e: Exception) {
            Log.w("StocksLive", "无法启动响铃服务，退回一次性通知", e)
        }
    }

    private fun ensureChannel(nm: NotificationManager, context: Context) {
        val existing = nm.getNotificationChannel(CHANNEL_ID)
        // 通知渠道一旦创建，声音不会自动更新；若历史渠道是静音/无声音，删掉重建一次。
        if (existing != null && existing.sound != null) return
        if (existing != null) nm.deleteNotificationChannel(CHANNEL_ID)
        val channel = NotificationChannel(CHANNEL_ID, "到点提醒", NotificationManager.IMPORTANCE_HIGH)
        channel.description = "日程 / 专注 / 值班到点提醒"
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        channel.setSound(Uri.parse("android.resource://" + context.packageName + "/" + R.raw.alarm), attrs)
        channel.enableVibration(true)
        channel.vibrationPattern = longArrayOf(0, 400, 200, 400)
        channel.enableLights(true)
        channel.lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        nm.createNotificationChannel(channel)
    }

    companion object {
        private const val CHANNEL_ID = "wk-alarm"
    }
}
