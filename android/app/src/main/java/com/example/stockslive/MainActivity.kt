package com.example.stockslive

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlarmManager
import android.app.AlertDialog
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.Ringtone
import android.media.RingtoneManager
import android.media.ToneGenerator
import android.net.Uri
import android.provider.Settings
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import android.view.KeyEvent
import android.view.Menu
import android.view.MenuItem
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : Activity() {

    private lateinit var web: WebView
    private lateinit var prefs: SharedPreferences
    private val mainHandler = Handler(Looper.getMainLooper())
    private val scheduledIds = mutableSetOf<String>()
    private var ringPlayer: MediaPlayer? = null
    private var ringtone: Ringtone? = null
    private var pageReady = false
    private var resumed = false
    private var pendingAlarmId: String? = null

    private val vibrator: Vibrator?
        get() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            getSystemService(VibratorManager::class.java)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            getSystemService(Vibrator::class.java)
        }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = getSharedPreferences("stockslive", MODE_PRIVATE)

        web = WebView(this)
        web.setBackgroundColor(Color.WHITE)
        web.addJavascriptInterface(Bridge(), "AndroidNative")

        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true)

        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            loadsImagesAutomatically = true
            useWideViewPort = true
            loadWithOverviewMode = true
            javaScriptCanOpenWindowsAutomatically = true
            mediaPlaybackRequiresUserGesture = false
            mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
            cacheMode = WebSettings.LOAD_DEFAULT
        }

        web.webViewClient = object : WebViewClient() {
            override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                pageReady = false
                active = false
                injectBridge()
            }

            override fun onPageCommitVisible(view: WebView, url: String?) {
                injectBridge()
            }

            override fun onPageFinished(view: WebView, url: String?) {
                pageReady = true
                active = resumed
                injectBridge()
                reportState()
                mainHandler.postDelayed({ injectBridge(); reportState() }, 600)
                mainHandler.postDelayed({ injectBridge(); reportState() }, 1800)
                mainHandler.postDelayed({ deliverPendingAlarm() }, 1500)
                mainHandler.postDelayed({ consumeHandledAlarm() }, 2000)
            }

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val uri = request.url
                val scheme = uri.scheme ?: ""
                if (scheme == "http" || scheme == "https") {
                    val host = currentHost()
                    if (host != null && uri.host == host) return false
                    openExternal(uri)
                    return true
                }
                openExternal(uri)
                return true
            }

            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (request.isForMainFrame) runOnUiThread { showLoadError() }
            }
        }
        web.webChromeClient = WebChromeClient()

        setContentView(web)

        pendingAlarmId = intent?.getStringExtra("alarm_id")
        requestNotificationPermission()
        ensureBatteryExemption(false)

        if (Build.VERSION.SDK_INT >= 34) {
            val nm = getSystemService(NotificationManager::class.java)
            if (nm?.canUseFullScreenIntent() == false) {
                Toast.makeText(this, "提示：到点全屏闹钟需在系统设置里允许「全屏通知」", Toast.LENGTH_LONG).show()
            }
        }

        val saved = prefs.getString("url", null)
        if (saved.isNullOrBlank()) editUrl() else load(saved)

        if (BuildConfig.DEBUG) WebView.setWebContentsDebuggingEnabled(true)
    }

    override fun onStart() {
        super.onStart()
        consumeHandledAlarm()
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        active = pageReady
        consumeHandledAlarm()
    }

    override fun onPause() {
        resumed = false
        active = false
        super.onPause()
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        setIntent(intent)
        val id = intent?.getStringExtra("alarm_id") ?: return
        pendingAlarmId = id
        if (pageReady) deliverPendingAlarm()
    }

    private fun normalize(raw: String): String {
        var u = raw.trim()
        if (!u.startsWith("http://") && !u.startsWith("https://")) u = "http://$u"
        return u
    }

    private fun currentHost(): String? = try {
        Uri.parse(normalize(prefs.getString("url", null) ?: BuildConfig.DEFAULT_URL)).host
    } catch (_: Exception) {
        null
    }

    private fun load(raw: String) {
        web.loadUrl(normalize(raw))
    }

    private fun openExternal(uri: Uri) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, uri))
        } catch (_: Exception) {
        }
    }

    private fun injectBridge() {
        web.evaluateJavascript(BRIDGE_JS, null)
    }

    private fun reportState() {
        web.post {
            val nm = getSystemService(NotificationManager::class.java)
            val enabled = nm?.areNotificationsEnabled() ?: false
            val perm = Build.VERSION.SDK_INT < 33 ||
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            val auth = if (enabled && perm) "yes" else "no"
            val js = "window.wkNativeState && window.wkNativeState(true,true,false,{auth:'" +
                auth + "',pending:" + scheduledIds.size + ",err:''})"
            web.evaluateJavascript(js, null)
        }
    }

    private fun deliverPendingAlarm() {
        if (!pageReady) return
        val id = pendingAlarmId ?: return
        pendingAlarmId = null
        val js = "window.wkNativeAlarm && window.wkNativeAlarm(" + JSONObject.quote(id) + ")"
        web.evaluateJavascript(js, null)
    }

    private fun consumeHandledAlarm() {
        if (!pageReady) return
        val id = prefs.getString("handled_id", null) ?: return
        val act = prefs.getString("handled_action", "dismiss") ?: "dismiss"
        prefs.edit().remove("handled_id").remove("handled_action").remove("handled_at").apply()
        val js = "(function(){try{" +
            "var id=" + JSONObject.quote(id) + ",act=" + JSONObject.quote(act) + ";" +
            "if(id.charAt(0)!=='t')return;" +
            "var n=id.slice(1);" +
            "if(typeof state==='undefined'||!state.work)return;" +
            "var t=(state.work.tasks||[]).find(function(x){return String(x.id)===String(n)});" +
            "if(!t)return;" +
            "function bj(ms){var d=new Date(ms+8*3600000);function p(x){return(x<10?'0':'')+x}" +
            "return d.getUTCFullYear()+'-'+p(d.getUTCMonth()+1)+'-'+p(d.getUTCDate())+' '+p(d.getUTCHours())+':'+p(d.getUTCMinutes())}" +
            "if(act==='snooze'){var s=bj(Date.now()+600000);t.snooze_at=s;" +
            "api('work/tasks/'+n,{method:'PATCH',body:{snooze_at:s}}).catch(function(){});}" +
            "else{var now=(typeof wkNow==='function')?wkNow():bj(Date.now());t.notified_at=now;" +
            "api('work/tasks/'+n,{method:'PATCH',body:{notified_at:now}}).catch(function(){});}" +
            "}catch(e){}})();"
        web.evaluateJavascript(js, null)
    }

    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 10)
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 10) reportState()
    }

    private fun optOn(j: JSONObject): Boolean = when (val v = j.opt("on")) {
        is Boolean -> v
        is Number -> v.toInt() != 0
        else -> false
    }

    private fun handleCommand(raw: String) {
        Log.d("StocksLive", "bridge: " + raw.take(300))
        val j = try {
            JSONObject(raw)
        } catch (_: Exception) {
            return
        }
        when (j.optString("cmd")) {
            "tone" -> if (j.optBoolean("loop")) startRing() else shortBeep()
            "ring" -> startRing()
            "ringStop" -> stopRing()
            "vibe" -> if (j.optBoolean("stop")) vibrator?.cancel() else vibrateOnce()
            "stop" -> cancelAlarm(j.optString("id"))
            "sync" -> syncAlarms(j.optJSONArray("tasks"))
            "test" -> AlarmScheduler.schedule(
                this,
                "test-" + System.currentTimeMillis(),
                "测试提醒",
                "这是 App 排进系统的通知，锁屏能看到它说明到点提醒走得通",
                System.currentTimeMillis() + 8000
            )
            "openSettings" -> openNotificationSettings()
            "open" -> j.optString("url").takeIf { it.isNotEmpty() }?.let { openExternal(Uri.parse(it)) }
            "awake" -> if (optOn(j)) {
                window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            } else {
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
            "orient" -> requestedOrientation = if (optOn(j)) {
                ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            } else {
                ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
        }
    }

    private fun startRing() {
        if (ringPlayer?.isPlaying == true || ringtone?.isPlaying == true) return
        try {
            val afd = resources.openRawResourceFd(R.raw.alarm)
            ringPlayer = MediaPlayer().apply {
                setAudioAttributes(
                    android.media.AudioAttributes.Builder()
                        .setUsage(android.media.AudioAttributes.USAGE_ALARM)
                        .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
                isLooping = true
                prepare()
                start()
            }
            afd.close()
            Log.d("StocksLive", "ring start ok")
        } catch (e: Exception) {
            Log.e("StocksLive", "ring start failed, fallback", e)
            ringPlayer = null
            startFallbackRingtone()
        }
        startVibration()
    }

    private fun startFallbackRingtone() {
        try {
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            ringtone = RingtoneManager.getRingtone(applicationContext, uri)?.apply {
                audioAttributes = android.media.AudioAttributes.Builder()
                    .setUsage(android.media.AudioAttributes.USAGE_ALARM)
                    .build()
                play()
            }
            Log.d("StocksLive", "ring fallback ok")
        } catch (e: Exception) {
            Log.e("StocksLive", "ring fallback failed", e)
        }
    }

    private fun stopRing() {
        try {
            ringPlayer?.stop()
        } catch (_: Exception) {
        }
        try {
            ringPlayer?.release()
        } catch (_: Exception) {
        }
        ringPlayer = null
        try {
            ringtone?.stop()
        } catch (_: Exception) {
        }
        ringtone = null
        vibrator?.cancel()
    }

    private fun shortBeep() {
        try {
            val tg = ToneGenerator(AudioManager.STREAM_ALARM, 90)
            tg.startTone(ToneGenerator.TONE_PROP_BEEP2, 700)
            mainHandler.postDelayed({ tg.release() }, 900)
        } catch (_: Exception) {
        }
        vibrateOnce()
    }

    private fun vibrateOnce() {
        val v = vibrator ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            v.vibrate(VibrationEffect.createOneShot(320, VibrationEffect.DEFAULT_AMPLITUDE))
        } else {
            @Suppress("DEPRECATION")
            v.vibrate(320)
        }
    }

    private fun startVibration() {
        val v = vibrator ?: return
        val pattern = longArrayOf(0, 400, 200, 400, 800)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            v.vibrate(VibrationEffect.createWaveform(pattern, 0))
        } else {
            @Suppress("DEPRECATION")
            v.vibrate(pattern, 0)
        }
    }

    private fun parseWhen(s: String): Long? = try {
        // 网页传过来的是「北京时间的墙钟字符串」，这里固定按 Asia/Shanghai 解析，
        // 避免手机时区不是 +8 时排到错误的时刻。
        SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).apply {
            isLenient = false
            timeZone = java.util.TimeZone.getTimeZone("Asia/Shanghai")
        }.parse(s.take(16))?.time
    } catch (_: Exception) {
        null
    }

    private fun syncAlarms(tasks: JSONArray?) {
        if (tasks == null) return
        val fresh = mutableSetOf<String>()
        val store = mutableListOf<JSONObject>()
        val now = System.currentTimeMillis()
        for (i in 0 until tasks.length()) {
            val o = tasks.optJSONObject(i) ?: continue
            val id = o.optString("id")
            if (id.isEmpty()) continue
            val whenMs = parseWhen(o.optString("when")) ?: continue
            if (whenMs < now - 60000) continue
            val title = o.optString("title").ifEmpty { "到点提醒" }
            val body = o.optString("meta").ifEmpty { o.optString("note") }
            AlarmScheduler.schedule(this, id, title, body, whenMs)
            store.add(AlarmScheduler.item(id, title, body, whenMs))
            fresh.add(id)
        }
        for (old in scheduledIds - fresh) AlarmScheduler.cancel(this, old)
        scheduledIds.clear()
        scheduledIds.addAll(fresh)
        AlarmScheduler.saveList(this, store)
        reportState()
    }

    private fun cancelAlarm(id: String) {
        if (id.isEmpty()) return
        AlarmScheduler.remove(this, id)
        scheduledIds.remove(id)
    }

    private fun openNotificationSettings() {
        val intent = Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
            putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, packageName)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            startActivity(intent)
        } catch (_: Exception) {
            try {
                startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = Uri.fromParts("package", packageName, null)
                })
            } catch (_: Exception) {
            }
        }
    }

    private fun editUrl() {
        val input = EditText(this).apply {
            setText(prefs.getString("url", null) ?: BuildConfig.DEFAULT_URL)
            setSingleLine()
            hint = "http://192.168.x.x:8099/"
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.server_title)
            .setMessage(R.string.server_hint)
            .setView(input)
            .setPositiveButton(R.string.server_save) { _, _ ->
                val u = input.text.toString().trim()
                if (u.isNotEmpty()) {
                    prefs.edit().putString("url", u).apply()
                    load(u)
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun showLoadError() {
        AlertDialog.Builder(this)
            .setTitle(R.string.load_failed)
            .setMessage(R.string.load_failed_hint)
            .setPositiveButton(R.string.server_title) { _, _ -> editUrl() }
            .setNegativeButton(R.string.retry) { _, _ -> web.reload() }
            .show()
    }

    private fun testRing() {
        startRing()
        Toast.makeText(this, "试听中，3 秒后停", Toast.LENGTH_SHORT).show()
        mainHandler.postDelayed({ stopRing() }, 3000)
    }

    private fun ensureNotifChannel(nm: NotificationManager) {
        if (nm.getNotificationChannel("wk-reminder") != null) return
        val ch = NotificationChannel("wk-reminder", "到点提醒", NotificationManager.IMPORTANCE_HIGH)
        ch.description = "日程 / 专注 / 值班到点提醒（后台仅通知）"
        ch.enableVibration(true)
        ch.vibrationPattern = longArrayOf(0, 400, 200, 400)
        ch.enableLights(true)
        ch.lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        nm.createNotificationChannel(ch)
    }

    private fun testNativeNotification() {
        val nm = getSystemService(NotificationManager::class.java)
        if (nm == null) {
            Toast.makeText(this, "无法获取通知服务", Toast.LENGTH_LONG).show()
            return
        }
        val enabled = nm.areNotificationsEnabled() && (
            Build.VERSION.SDK_INT < 33 ||
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            )
        if (!enabled) {
            Toast.makeText(this, "通知被关闭，请开启通知权限后再试", Toast.LENGTH_LONG).show()
            openNotificationSettings()
            return
        }
        ensureNotifChannel(nm)
        val pi = PendingIntent.getActivity(this, 90001, Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(this, "wk-reminder")
            .setSmallIcon(R.drawable.ic_stat_alarm)
            .setContentTitle("测试通知")
            .setContentText("看到这条，说明通知通道正常")
            .setAutoCancel(true)
            .setContentIntent(pi)
            .setCategory(Notification.CATEGORY_REMINDER)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .build()
        nm.notify(90001, n)
        Toast.makeText(this, "已发送一条测试通知（看通知栏）", Toast.LENGTH_LONG).show()
    }

    private fun scheduleNativeAlarm() {
        AlarmScheduler.schedule(this, "test-native-" + System.currentTimeMillis(),
            "测试闹钟", "8 秒后触发的本地通知", System.currentTimeMillis() + 8000)
        Toast.makeText(this, "8 秒后触发，可锁屏等待", Toast.LENGTH_LONG).show()
    }

    private fun showScheduledAlarms() {
        val raw = prefs.getString("scheduled_json", "[]") ?: "[]"
        val arr = try { JSONArray(raw) } catch (_: Exception) { JSONArray() }
        val df = SimpleDateFormat("MM-dd HH:mm", Locale.getDefault())
        val sb = StringBuilder()
        sb.append("当前：").append(df.format(Date())).append("  ·  共 ").append(arr.length()).append(" 条\n")
        val am = getSystemService(AlarmManager::class.java)
        val next = try { am?.nextAlarmClock } catch (_: Exception) { null }
        sb.append("系统下一个闹钟：")
            .append(next?.triggerTime?.let { df.format(Date(it)) } ?: "无").append("\n\n")
        if (arr.length() == 0) sb.append("（系统里没有已排的提醒）\n")
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            sb.append("• ").append(o.optString("title")).append("\n   ")
                .append(df.format(Date(o.optLong("when"))))
                .append("   id=").append(o.optString("id")).append("\n")
        }
        val tv = TextView(this).apply {
            text = sb.toString()
            setPadding(48, 32, 48, 32)
            textSize = 14f
        }
        val sv = ScrollView(this).apply { addView(tv) }
        AlertDialog.Builder(this)
            .setTitle("已排闹钟清单")
            .setView(sv)
            .setPositiveButton("好", null)
            .show()
    }

    private fun showFireLog() {
        val raw = prefs.getString("fire_log", "") ?: ""
        val text = if (raw.isBlank()) "（还没有触发记录：说明闹钟到点没被系统触发）" else raw
        val tv = TextView(this).apply {
            this.text = text
            setPadding(48, 32, 48, 32)
            textSize = 13f
        }
        val sv = ScrollView(this).apply { addView(tv) }
        AlertDialog.Builder(this)
            .setTitle("闹钟触发记录")
            .setView(sv)
            .setPositiveButton("好", null)
            .show()
    }

    private fun ensureBatteryExemption(force: Boolean) {
        val pm = getSystemService(PowerManager::class.java) ?: return
        if (pm.isIgnoringBatteryOptimizations(packageName)) return
        if (!force && prefs.getBoolean("asked_battery", false)) return
        prefs.edit().putBoolean("asked_battery", true).apply()
        try {
            startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                Uri.parse("package:$packageName")))
        } catch (_: Exception) {
            try {
                startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            } catch (_: Exception) {
            }
        }
    }

    private fun openAppDetails() {
        try {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:$packageName")))
        } catch (_: Exception) {
        }
    }

    private fun showBgGuide() {
        val items = arrayOf(
            "忽略电池优化（省电白名单，重要）",
            "打开通知设置（允许通知/横幅/锁屏）",
            "打开应用详情（自启动/权限）"
        )
        AlertDialog.Builder(this)
            .setTitle("后台提醒权限引导")
            .setItems(items) { _, i ->
                when (i) {
                    0 -> ensureBatteryExemption(true)
                    1 -> openNotificationSettings()
                    2 -> openAppDetails()
                }
            }
            .setNegativeButton("关闭", null)
            .show()
    }

    private fun showBridgeStatus() {
        val js = "(function(){try{return JSON.stringify({" +
            "android: typeof window.AndroidNative," +
            "wk: !!(window.webkit && window.webkit.messageHandlers && window.webkit.messageHandlers.wkNative)," +
            "handler: typeof window.wkNativeHandler," +
            "cap: window.wkNativeCap || null," +
            "native: (typeof state !== 'undefined' && state && state.wkNative) || false," +
            "work: !!(typeof state !== 'undefined' && state && state.work)" +
            "});}catch(e){return 'ERR ' + e;}})()"
        web.evaluateJavascript(js) { r ->
            runOnUiThread {
                val text = try {
                    (JSONTokener(r).nextValue() as? String) ?: r
                } catch (_: Exception) {
                    r
                }
                AlertDialog.Builder(this)
                    .setTitle(R.string.bridge_status)
                    .setMessage(text)
                    .setPositiveButton("好", null)
                    .show()
            }
        }
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menu.add(0, 1, 0, R.string.server_title)
        menu.add(0, 2, 1, R.string.reload)
        menu.add(0, 3, 2, R.string.test_ring)
        menu.add(0, 4, 3, R.string.bridge_status)
        menu.add(0, 5, 4, "发送测试通知")
        menu.add(0, 6, 5, "8秒测试闹钟")
        menu.add(0, 7, 6, "已排闹钟清单")
        menu.add(0, 8, 7, "触发记录")
        menu.add(0, 9, 8, "后台权限引导")
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        when (item.itemId) {
            1 -> editUrl()
            2 -> web.reload()
            3 -> testRing()
            4 -> showBridgeStatus()
            5 -> testNativeNotification()
            6 -> scheduleNativeAlarm()
            7 -> showScheduledAlarms()
            8 -> showFireLog()
            9 -> showBgGuide()
            else -> return super.onOptionsItemSelected(item)
        }
        return true
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK && web.canGoBack()) {
            web.goBack()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onDestroy() {
        stopRing()
        if (::web.isInitialized) {
            web.loadUrl("about:blank")
            web.destroy()
        }
        super.onDestroy()
    }

    inner class Bridge {
        @JavascriptInterface
        fun postMessage(json: String) {
            runOnUiThread { handleCommand(json) }
        }
    }

    companion object {
        @Volatile
        var active = false

        private const val BRIDGE_JS = """
(function(){
  if(!window.AndroidNative) return;
  var h = {
    postMessage: function(m){ try{ window.AndroidNative.postMessage(JSON.stringify(m)); }catch(e){} }
  };
  try {
    window.webkit = window.webkit || {};
    window.webkit.messageHandlers = window.webkit.messageHandlers || {};
    window.webkit.messageHandlers.wkNative = h;
  } catch(e) {}
  try { window.wkNativeHandler = function(){ return h; }; } catch(e) {}
  window.wkNativeCap = Object.assign({}, window.wkNativeCap || {}, {ring:true, tone:true, vibe:true});
})();
"""
    }
}
