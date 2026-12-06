package com.example.stockslive

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Build
import android.os.IBinder
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log

class AlarmService : Service() {

    private var player: MediaPlayer? = null
    private var curId = ""
    private var curTitle = "到点提醒"
    private var curBody = ""

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
        try {
            startForeground(FOREGROUND_ID, ongoing())
        } catch (e: Exception) {
            Log.e("StocksLive", "startForeground failed", e)
            stopSelf()
            return
        }
        startSound()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        intent?.getStringExtra("id")?.let {
            if (it.isNotEmpty() && it != curId) {
                getSystemService(NotificationManager::class.java)?.cancel(it.hashCode())
            }
            curId = it
        }
        intent?.getStringExtra("title")?.let { curTitle = it.ifEmpty { "到点提醒" } }
        intent?.getStringExtra("body")?.let { curBody = it }
        getSystemService(NotificationManager::class.java)?.notify(FOREGROUND_ID, ongoing())
        startSound()
        return START_STICKY
    }

    override fun onDestroy() {
        try {
            player?.stop()
        } catch (_: Exception) {
        }
        try {
            player?.release()
        } catch (_: Exception) {
        }
        player = null
        vibrator()?.cancel()
        super.onDestroy()
    }

    private fun startSound() {
        if (player?.isPlaying == true) return
        try {
            val afd = resources.openRawResourceFd(R.raw.alarm)
            player = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
                isLooping = true
                prepare()
                start()
            }
            afd.close()
        } catch (e: Exception) {
            Log.e("StocksLive", "service sound failed", e)
        }
        val v = vibrator() ?: return
        val pattern = longArrayOf(0, 500, 300, 500, 900)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            v.vibrate(VibrationEffect.createWaveform(pattern, 0))
        } else {
            @Suppress("DEPRECATION")
            v.vibrate(pattern, 0)
        }
    }

    private fun vibrator(): Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        getSystemService(VibratorManager::class.java)?.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        getSystemService(Vibrator::class.java)
    }

    private fun createChannel() {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        val ch = NotificationChannel(CHANNEL_ID, "闹钟响铃中", NotificationManager.IMPORTANCE_LOW)
        ch.setShowBadge(false)
        ch.setSound(null, null)
        nm.createNotificationChannel(ch)
    }

    private fun ongoing(): Notification {
        val open = Intent(this, AlarmActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            putExtra("id", curId)
            putExtra("title", curTitle)
            putExtra("body", curBody)
        }
        val pi = PendingIntent.getActivity(
            this, FOREGROUND_ID, open,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_alarm)
            .setContentTitle(curTitle)
            .setContentText(curBody.ifEmpty { "闹钟正在响，点此关闭" })
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(pi)
            .setCategory(Notification.CATEGORY_ALARM)
            .build()
    }

    companion object {
        const val ACTION_STOP = "com.example.stockslive.STOP_ALARM"
        private const val CHANNEL_ID = "wk-alarm-service"
        private const val FOREGROUND_ID = 99

        fun start(context: Context, id: String, title: String, body: String) {
            val i = Intent(context, AlarmService::class.java).apply {
                putExtra("id", id)
                putExtra("title", title)
                putExtra("body", body)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(i)
            } else {
                context.startService(i)
            }
        }

        fun stop(context: Context) {
            val i = Intent(context, AlarmService::class.java).apply { action = ACTION_STOP }
            try {
                context.startService(i)
            } catch (_: Exception) {
            }
        }
    }
}
