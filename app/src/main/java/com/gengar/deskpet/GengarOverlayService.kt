package com.gengar.deskpet

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.media.AudioAttributes
import android.media.SoundPool
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.NotificationCompat
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.random.Random

class GengarOverlayService : Service() {

    companion object {
        const val CHANNEL_ID = "gengar_overlay_channel"
        const val NOTIF_ID = 5001
        const val ACTION_START = "com.gengar.deskpet.START"
        const val ACTION_STOP = "com.gengar.deskpet.STOP"
        const val ACTION_RETURN_PC = "com.gengar.deskpet.RETURN_PC"
        const val ACTION_SUMMON_PHONE = "com.gengar.deskpet.SUMMON_PHONE"
        const val EXTRA_HOST = "host"
        const val EXTRA_PORT = "port"

        @Volatile
        var isRunning: Boolean = false
            private set

        @Volatile
        var isConnectedToPc: Boolean = false
            private set

        @Volatile
        var currentLocation: String = "pc"
            private set

        @Volatile
        var latestSnapshot: PetSnapshot = PetSnapshot()
            private set
    }

    private lateinit var wm: WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private var overlayView: GengarOverlayView? = null
    private var overlayParams: WindowManager.LayoutParams? = null
    private var menuView: View? = null

    private var pcHost: String = "192.168.1.100"
    private var pcPort: Int = 18765
    private val deviceName: String = Build.MODEL ?: "Android 手機"

    private var pollThread: Thread? = null
    @Volatile
    private var serviceAlive = false

    // 懸浮視窗座標與動畫狀態
    private var screenW = 1080
    private var screenH = 2200
    private var petSizePx = 340
    private var posX = 240f
    private var posY = 600f
    private var velX = 0f
    private var velY = 0f

    private var isOnPhone = false
    private var stateEndTick = 0
    private var badgeEndTick = 0
    private var megaEndTick = 0
    private var partnerEndTick = 0
    private var arrivedTick = 0
    private var lastInteractTick = 0
    private var isDragging = false

    private val pendingDeltas = StatDeltas()
    private val deltaLock = Any()

    // 音效池
    private var soundPool: SoundPool? = null
    private val soundIds = HashMap<String, Int>()

    private val animRunnable = object : Runnable {
        override fun run() {
            if (!serviceAlive) return
            stepAnimation()
            mainHandler.postDelayed(this, 33L)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        updateScreenMetrics()
        initSounds()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_RETURN_PC -> {
                if (isOnPhone) {
                    beginShadowReturnToPc()
                }
                return START_STICKY
            }
            ACTION_SUMMON_PHONE -> {
                Thread {
                    SyncClient.postSummonToPhone(pcHost, pcPort, deviceName)
                }.start()
                return START_STICKY
            }
        }

        val prefs = getSharedPreferences("gengar_v5", MODE_PRIVATE)
        pcHost = intent?.getStringExtra(EXTRA_HOST) ?: prefs.getString("pc_host", "192.168.1.100") ?: "192.168.1.100"
        pcPort = intent?.getIntExtra(EXTRA_PORT, 18765) ?: prefs.getInt("pc_port", 18765)

        startForeground(NOTIF_ID, buildNotification("等待與電腦 $pcHost:$pcPort 連線中..."))

        if (!serviceAlive) {
            serviceAlive = true
            isRunning = true
            startPollingThread()
            mainHandler.post(animRunnable)
        }
        return START_STICKY
    }

    override fun onDestroy() {
        serviceAlive = false
        isRunning = false
        isConnectedToPc = false
        mainHandler.removeCallbacksAndMessages(null)
        removeMenuView()
        removeOverlayView()
        soundPool?.release()
        soundPool = null
        super.onDestroy()
    }

    private fun updateScreenMetrics() {
        val dm = DisplayMetrics()
        @Suppress("DEPRECATION")
        wm.defaultDisplay.getRealMetrics(dm)
        screenW = dm.widthPixels.coerceAtLeast(720)
        screenH = dm.heightPixels.coerceAtLeast(1280)
        petSizePx = (dm.density * 136f).toInt().coerceIn(260, 460)
    }

    private fun initSounds() {
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_GAME)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        val sp = SoundPool.Builder()
            .setMaxStreams(4)
            .setAudioAttributes(attrs)
            .build()
        soundPool = sp
        for (name in listOf("shadow_sneak", "shadow_ball", "happy_pet", "eat_crunch", "gengar_cry")) {
            try {
                val afd = assets.openFd("sfx/$name.wav")
                soundIds[name] = sp.load(afd, 1)
                afd.close()
            } catch (_: Exception) {
            }
        }
    }

    private fun playSfx(name: String) {
        if (!latestSnapshot.soundEnabled) return
        val id = soundIds[name] ?: return
        soundPool?.play(id, 0.85f, 0.85f, 1, 0, 1.0f)
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(
                CHANNEL_ID,
                "耿鬼跨裝置同步服務",
                NotificationManager.IMPORTANCE_LOW
            )
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(ch)
        }
    }

    private fun buildNotification(content: String): Notification {
        val openIntent = Intent(this, MainActivity::class.java)
        val pi = PendingIntent.getActivity(
            this, 0, openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = Intent(this, GengarOverlayService::class.java).apply { action = ACTION_STOP }
        val stopPi = PendingIntent.getService(
            this, 1, stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_gengar_notif)
            .setContentTitle("耿鬼桌面夥伴 v5")
            .setContentText(content)
            .setOngoing(true)
            .setContentIntent(pi)
            .addAction(0, "停止連線", stopPi)
            .build()
    }

    private fun updateNotification(content: String) {
        val nm = getSystemService(NotificationManager::class.java)
        nm.notify(NOTIF_ID, buildNotification(content))
    }

    private fun startPollingThread() {
        pollThread = Thread {
            var lastSyncMs = 0L
            while (serviceAlive) {
                val resp = SyncClient.poll(pcHost, pcPort, deviceName)
                if (resp != null && resp.ok) {
                    val wasConnected = isConnectedToPc
                    isConnectedToPc = true
                    currentLocation = resp.location
                    latestSnapshot = resp.pet

                    if (!wasConnected) {
                        mainHandler.post { updateNotification("已連線電腦（${resp.pet.name} Lv.${resp.pet.level}）") }
                    }

                    // 電腦把耿鬼潛影送到手機了！
                    if (resp.location == "phone" && !isOnPhone) {
                        SyncClient.postArrivedPhone(pcHost, pcPort, deviceName)
                        mainHandler.post { emergeOnPhone(resp.pet) }
                    }
                    // 電腦按下「召回電腦」！
                    else if (resp.location == "transferring_to_pc" && isOnPhone) {
                        mainHandler.post { beginShadowReturnToPc() }
                    }

                    // 每 5 秒將手機互動數值增量同步回電腦存檔
                    val now = System.currentTimeMillis()
                    if (isOnPhone && now - lastSyncMs >= 5000L) {
                        val copy = synchronized(deltaLock) {
                            if (pendingDeltas.hasChanges()) {
                                val c = pendingDeltas.copy()
                                pendingDeltas.reset()
                                c
                            } else null
                        }
                        if (copy != null) {
                            SyncClient.postSyncStats(pcHost, pcPort, deviceName, copy)
                            lastSyncMs = now
                        }
                    }
                } else {
                    if (isConnectedToPc) {
                        isConnectedToPc = false
                        mainHandler.post { updateNotification("尋找電腦 $pcHost:$pcPort 中...") }
                    }
                }

                try {
                    Thread.sleep(450L)
                } catch (_: InterruptedException) {
                    break
                }
            }
        }.apply {
            isDaemon = true
            start()
        }
    }

    private fun emergeOnPhone(snap: PetSnapshot) {
        if (!Settings.canDrawOverlays(this)) return
        isOnPhone = true
        updateScreenMetrics()

        val view = overlayView ?: createOverlayView()
        view.skin = snap.skin
        view.auraKey = snap.equippedAura
        view.megaMode = snap.megaActive
        view.petState = "shadow_in"
        view.stateTick = 0
        view.badgeText = "📱✨"
        arrivedTick = view.tick
        lastInteractTick = view.tick
        stateEndTick = view.tick + 24
        badgeEndTick = view.tick + 65
        megaEndTick = if (snap.megaActive) view.tick + 900 else 0
        partnerEndTick = 0
        view.partnerVisible = false

        // 隨機在螢幕中上部或側邊開啟黑影傳送門鑽出
        posX = Random.nextInt(40, (screenW - petSizePx - 40).coerceAtLeast(41)).toFloat()
        posY = Random.nextInt(180, (screenH - petSizePx - 260).coerceAtLeast(181)).toFloat()
        applyWindowPosition()
        view.visibility = View.VISIBLE
        playSfx("shadow_sneak")
        updateNotification("👻 耿鬼正在手機螢幕上玩耍！")
    }

    private fun beginShadowReturnToPc() {
        val view = overlayView ?: return
        if (view.petState == "shadow_out") return
        removeMenuView()
        view.petState = "shadow_out"
        view.stateTick = 0
        view.badgeText = "💻"
        stateEndTick = view.tick + 22
        badgeEndTick = view.tick + 22
        playSfx("shadow_sneak")
    }

    private fun finishReturnToPc() {
        isOnPhone = false
        currentLocation = "pc"
        removeMenuView()
        overlayView?.visibility = View.GONE
        updateNotification("💻 耿鬼已潛影返回電腦桌面")

        val deltasToSend = synchronized(deltaLock) {
            val c = pendingDeltas.copy()
            pendingDeltas.reset()
            c
        }
        Thread {
            SyncClient.postReturnToPc(pcHost, pcPort, deviceName, deltasToSend)
        }.start()
    }

    private fun createOverlayView(): GengarOverlayView {
        val view = GengarOverlayView(this)
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }
        val params = WindowManager.LayoutParams(
            petSizePx,
            petSizePx,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = posX.toInt()
            y = posY.toInt()
        }

        setupTouchInteractions(view)
        wm.addView(view, params)
        overlayView = view
        overlayParams = params
        return view
    }

    private fun setupTouchInteractions(view: GengarOverlayView) {
        var downRawX = 0f
        var downRawY = 0f
        var startPosX = 0f
        var startPosY = 0f
        var moved = false
        var longPressTriggered = false

        val longPressRunnable = Runnable {
            if (!moved && isOnPhone && view.petState != "shadow_out") {
                longPressTriggered = true
                showQuickMenu()
            }
        }

        view.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    removeMenuView()
                    downRawX = event.rawX
                    downRawY = event.rawY
                    startPosX = posX
                    startPosY = posY
                    moved = false
                    longPressTriggered = false
                    lastInteractTick = view.tick
                    mainHandler.postDelayed(longPressRunnable, 420L)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downRawX
                    val dy = event.rawY - downRawY
                    if (!moved && hypot(dx.toDouble(), dy.toDouble()) > 16.0) {
                        moved = true
                        mainHandler.removeCallbacks(longPressRunnable)
                        isDragging = true
                        view.petState = "drag"
                        view.stateTick = 0
                    }
                    if (moved) {
                        posX = (startPosX + dx).coerceIn(0f, (screenW - petSizePx).toFloat())
                        posY = (startPosY + dy).coerceIn(60f, (screenH - petSizePx - 60).toFloat())
                        if (abs(dx) > 4f) view.facing = if (dx >= 0f) 1 else -1
                        applyWindowPosition()
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    mainHandler.removeCallbacks(longPressRunnable)
                    if (isDragging) {
                        isDragging = false
                        view.petState = "idle"
                        view.stateTick = 0
                    } else if (!moved && !longPressTriggered && view.petState != "shadow_out") {
                        // 輕點一下：摸頭撒嬌！
                        onPetTapped(view)
                    }
                    true
                }
                else -> false
            }
        }
    }

    private fun onPetTapped(view: GengarOverlayView) {
        lastInteractTick = view.tick
        view.petState = "happy"
        view.stateTick = 0
        stateEndTick = view.tick + 48
        view.badgeText = "♥"
        badgeEndTick = view.tick + 54
        playSfx("happy_pet")
        synchronized(deltaLock) {
            pendingDeltas.moodDelta += 5
            pendingDeltas.expDelta += 4
            pendingDeltas.petDelta += 1
        }
    }

    private fun showQuickMenu() {
        removeMenuView()
        val view = overlayView ?: return
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(18, 12, 18, 12)
            background = GradientDrawable().apply {
                setColor(Color.argb(238, 22, 17, 38))
                cornerRadius = 36f
                setStroke(3, Color.parseColor("#A855F7"))
            }
        }

        val actions = listOf(
            "🍇 餵食" to {
                view.petState = "eat"
                view.stateTick = 0
                stateEndTick = view.tick + 56
                view.badgeText = "🍇"
                badgeEndTick = view.tick + 60
                lastInteractTick = view.tick
                playSfx("eat_crunch")
                synchronized(deltaLock) {
                    pendingDeltas.hungerDelta += 15
                    pendingDeltas.moodDelta += 6
                    pendingDeltas.expDelta += 6
                    pendingDeltas.feedDelta += 1
                }
            },
            "🔮 技能" to {
                view.petState = "skill"
                view.stateTick = 0
                stateEndTick = view.tick + 30
                view.badgeText = "🔮"
                badgeEndTick = view.tick + 45
                lastInteractTick = view.tick
                playSfx("shadow_ball")
                synchronized(deltaLock) {
                    pendingDeltas.expDelta += 5
                    pendingDeltas.skillDelta += 1
                }
            },
            "🔥 超進化" to {
                view.megaMode = true
                megaEndTick = view.tick + 1050 // 35 秒
                view.badgeText = "🔥"
                badgeEndTick = view.tick + 65
                lastInteractTick = view.tick
                playSfx("gengar_cry")
            },
            "👻 召鬼斯" to {
                view.partnerVisible = true
                partnerEndTick = view.tick + 750 // 25 秒
                view.badgeText = "👻"
                badgeEndTick = view.tick + 55
                lastInteractTick = view.tick
                playSfx("shadow_sneak")
            },
            "💻 回電腦" to {
                beginShadowReturnToPc()
            }
        )

        for ((label, action) in actions) {
            val btn = TextView(this).apply {
                text = label
                textSize = 12f
                setTextColor(Color.WHITE)
                setPadding(18, 12, 18, 12)
                setOnClickListener {
                    removeMenuView()
                    action()
                }
            }
            container.addView(btn)
        }

        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = (posX - 60f).toInt().coerceIn(16, (screenW - 560).coerceAtLeast(16))
            y = (posY - 125f).toInt().coerceAtLeast(80)
        }

        wm.addView(container, params)
        menuView = container
    }

    private fun removeMenuView() {
        val mv = menuView ?: return
        try {
            wm.removeView(mv)
        } catch (_: Exception) {
        }
        menuView = null
    }

    private fun removeOverlayView() {
        val ov = overlayView ?: return
        try {
            wm.removeView(ov)
        } catch (_: Exception) {
        }
        overlayView = null
        overlayParams = null
    }

    private fun applyWindowPosition() {
        val ov = overlayView ?: return
        val lp = overlayParams ?: return
        lp.x = posX.toInt()
        lp.y = posY.toInt()
        try {
            wm.updateViewLayout(ov, lp)
        } catch (_: Exception) {
        }
    }

    private fun stepAnimation() {
        val view = overlayView ?: return
        if (!isOnPhone || view.visibility != View.VISIBLE) return

        view.tick += 1
        view.stateTick += 1
        view.skin = latestSnapshot.skin
        view.auraKey = latestSnapshot.equippedAura

        if (badgeEndTick > 0 && view.tick >= badgeEndTick) {
            badgeEndTick = 0
            view.badgeText = null
        }
        if (megaEndTick > 0 && view.tick >= megaEndTick) {
            megaEndTick = 0
            view.megaMode = false
        }
        if (partnerEndTick > 0 && view.tick >= partnerEndTick) {
            partnerEndTick = 0
            view.partnerVisible = false
        }

        // 潛影離開完成 → 通知電腦讓耿鬼現身回電腦桌面！
        if (view.petState == "shadow_out" && view.stateTick >= 21) {
            finishReturnToPc()
            return
        }

        if (stateEndTick > 0 && view.tick >= stateEndTick && !isDragging) {
            stateEndTick = 0
            view.petState = "idle"
            view.stateTick = 0
        }

        // 手機螢幕自主散步、施放技能與自動潛影回電腦
        if (!isDragging && view.petState != "shadow_in" && view.petState != "shadow_out") {
            val stayTicks = (latestSnapshot.autoReturnSec.coerceIn(30, 300)) * 30
            if (view.tick - lastInteractTick >= stayTicks && view.tick - arrivedTick >= stayTicks) {
                beginShadowReturnToPc()
                view.invalidate()
                return
            }

            if (view.petState == "walk") {
                posX += velX
                posY += velY
                val maxX = (screenW - petSizePx).toFloat()
                val maxY = (screenH - petSizePx - 90).toFloat()
                if (posX <= 8f) {
                    posX = 8f
                    velX = abs(velX)
                    view.facing = 1
                } else if (posX >= maxX) {
                    posX = maxX
                    velX = -abs(velX)
                    view.facing = -1
                }
                if (posY <= 90f) {
                    posY = 90f
                    velY = abs(velY)
                } else if (posY >= maxY) {
                    posY = maxY
                    velY = -abs(velY)
                }
                applyWindowPosition()
            } else if (view.petState == "idle" && view.stateTick > 45 && Random.nextFloat() < 0.018f) {
                val roll = Random.nextFloat()
                when {
                    roll < 0.62f -> {
                        val angle = Random.nextDouble(0.0, Math.PI * 2.0)
                        val spd = Random.nextDouble(3.2, 5.4)
                        velX = (kotlin.math.cos(angle) * spd).toFloat()
                        velY = (kotlin.math.sin(angle) * spd).toFloat()
                        view.facing = if (velX >= 0f) 1 else -1
                        view.petState = "walk"
                        view.stateTick = 0
                        stateEndTick = view.tick + Random.nextInt(70, 145)
                    }
                    roll < 0.84f -> {
                        view.petState = "skill"
                        view.stateTick = 0
                        stateEndTick = view.tick + 28
                        playSfx("shadow_ball")
                    }
                    else -> {
                        view.petState = "happy"
                        view.stateTick = 0
                        stateEndTick = view.tick + 45
                    }
                }
            }
        }

        view.invalidate()
    }
}
