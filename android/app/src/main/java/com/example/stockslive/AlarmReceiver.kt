package com.example.stockslive

import android.app.ActivityManager
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.PowerManager

class AlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getStringExtra("id") ?: return
        val isTest = id.startsWith("test-")
        // 只有「App 真正在前台 + 屏幕亮着 + 未锁屏」才交给网页响；
        // 熄屏/锁屏/后台一律发通知（测试通知永远发）。
        if (!isTest && shouldSuppress(context)) return
        val title = intent.getStringExtra("title")?.ifEmpty { "到点提醒" } ?: "到点提醒"
        val body = intent.getStringExtra("body") ?: ""
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        ensureChannel(nm)

        // 后台只发一条普通通知；点它回到 App 对应提醒
        val open = Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            putExtra("alarm_id", id)
        }
        val pi = PendingIntent.getActivity(
            context, id.hashCode(), open,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val n = Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_alarm)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(Notification.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setContentIntent(pi)
            .setCategory(Notification.CATEGORY_REMINDER)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .build()
        nm.notify(id.hashCode(), n)
    }

    private fun ensureChannel(nm: NotificationManager) {
        if (nm.getNotificationChannel(CHANNEL_ID) != null) return
        val ch = NotificationChannel(CHANNEL_ID, "到点提醒", NotificationManager.IMPORTANCE_HIGH)
        ch.description = "日程 / 专注 / 值班到点提醒（后台仅通知）"
        ch.enableVibration(true)
        ch.vibrationPattern = longArrayOf(0, 400, 200, 400)
        ch.enableLights(true)
        ch.lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        nm.createNotificationChannel(ch)
    }

    private fun shouldSuppress(context: Context): Boolean {
        val pm = context.getSystemService(PowerManager::class.java)
        val km = context.getSystemService(KeyguardManager::class.java)
        val screenOn = pm?.isInteractive == true
        val locked = km?.isKeyguardLocked == true
        // 熄屏或锁屏：一定发通知（不再误判成前台）
        if (!screenOn || locked) return false
        return isAppForeground(context)
    }

    private fun isAppForeground(context: Context): Boolean {
        val am = context.getSystemService(ActivityManager::class.java) ?: return false
        val procs = am.runningAppProcesses ?: return false
        val pkg = context.packageName
        for (p in procs) {
            if (p.processName == pkg) {
                return p.importance == ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND
            }
        }
        return false
    }

    companion object {
        private const val CHANNEL_ID = "wk-reminder"
    }
}
