package com.example.stockslive

import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.animation.ValueAnimator
import android.app.Activity
import android.app.KeyguardManager
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.WindowManager
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class AlarmActivity : Activity() {

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var timeView: TextView
    private var alarmId = ""
    private var alarmTitle = "到点提醒"
    private var alarmBody = ""

    private val tick = object : Runnable {
        override fun run() {
            timeView.text = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
            handler.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setupWindow()
        setContentView(R.layout.activity_alarm)

        alarmId = intent?.getStringExtra("id") ?: ""
        alarmTitle = intent?.getStringExtra("title")?.ifEmpty { "到点提醒" } ?: "到点提醒"
        alarmBody = intent?.getStringExtra("body") ?: ""

        timeView = findViewById(R.id.alarm_time)
        val titleView = findViewById<TextView>(R.id.alarm_title)
        val metaView = findViewById<TextView>(R.id.alarm_meta)
        val bell = findViewById<ImageView>(R.id.alarm_bell)

        titleView.text = alarmTitle
        if (alarmBody.isBlank()) {
            metaView.visibility = View.GONE
        } else {
            metaView.text = alarmBody
        }

        val pulse = ObjectAnimator.ofPropertyValuesHolder(
            bell,
            PropertyValuesHolder.ofFloat(View.SCALE_X, 1f, 1.09f),
            PropertyValuesHolder.ofFloat(View.SCALE_Y, 1f, 1.09f)
        )
        pulse.duration = 900
        pulse.repeatMode = ValueAnimator.REVERSE
        pulse.repeatCount = ValueAnimator.INFINITE
        pulse.start()

        try {
            AlarmService.start(this, alarmId, alarmTitle, alarmBody)
        } catch (_: Exception) {
        }

        findViewById<TextView>(R.id.btn_dismiss).setOnClickListener { dismissAlarm() }
        findViewById<TextView>(R.id.btn_snooze).setOnClickListener { snoozeAlarm() }
    }

    private fun setupWindow() {
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val km = getSystemService(KeyguardManager::class.java)
            km?.requestDismissKeyguard(this, null)
        }
    }

    override fun onResume() {
        super.onResume()
        handler.removeCallbacks(tick)
        tick.run()
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(tick)
    }

    private fun dismissAlarm() {
        markHandled("dismiss")
        AlarmService.stop(this)
        getSystemService(NotificationManager::class.java)?.cancel(alarmId.hashCode())
        cancelStored()
        finish()
    }

    private fun snoozeAlarm() {
        markHandled("snooze")
        val whenMs = System.currentTimeMillis() + 10 * 60 * 1000
        AlarmScheduler.upsert(this, alarmId, alarmTitle, alarmBody, whenMs)
        AlarmService.stop(this)
        getSystemService(NotificationManager::class.java)?.cancel(alarmId.hashCode())
        Toast.makeText(this, "10 分钟后再提醒", Toast.LENGTH_SHORT).show()
        finish()
    }

    private fun markHandled(action: String) {
        getSharedPreferences("stockslive", MODE_PRIVATE).edit()
            .putString("handled_id", alarmId)
            .putString("handled_action", action)
            .putLong("handled_at", System.currentTimeMillis())
            .apply()
    }

    private fun cancelStored() {
        if (alarmId.isNotEmpty()) AlarmScheduler.remove(this, alarmId)
    }

    override fun onBackPressed() {
        dismissAlarm()
    }

    override fun onDestroy() {
        handler.removeCallbacks(tick)
        super.onDestroy()
    }
}
