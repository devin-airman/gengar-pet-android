package com.gengar.deskpet

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {

    private lateinit var ipInput: EditText
    private lateinit var portInput: EditText
    private lateinit var statusLabel: TextView
    private lateinit var permBtn: Button
    private lateinit var toggleServiceBtn: Button
    private lateinit var summonBtn: Button
    private lateinit var returnBtn: Button

    private val uiHandler = Handler(Looper.getMainLooper())
    private val statusRefresher = object : Runnable {
        override fun run() {
            refreshStatusUi()
            uiHandler.postDelayed(this, 600L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val prefs = getSharedPreferences("gengar_v5", MODE_PRIVATE)
        val savedIp = prefs.getString("pc_host", "192.168.1.100") ?: "192.168.1.100"
        val savedPort = prefs.getInt("pc_port", 18765)

        val root = ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#161126"))
        }

        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(52, 72, 52, 64)
        }
        root.addView(col)

        val title = TextView(this).apply {
            text = "👻 耿鬼跨裝置懸浮夥伴 v5"
            textSize = 23f
            setTextColor(Color.parseColor("#F5F3FF"))
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 12)
        }
        col.addView(title)

        val subtitle = TextView(this).apply {
            text = "與電腦端耿鬼透過同一 Wi-Fi 同步，支援潛影進出手機螢幕、懸浮在其他 App 上方自由活動！"
            textSize = 13f
            setTextColor(Color.parseColor("#C4B5FD"))
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 36)
        }
        col.addView(subtitle)

        statusLabel = TextView(this).apply {
            text = "⚪ 尚未啟動連線服務"
            textSize = 15f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(28, 28, 28, 28)
            background = cardBg("#211A38", "#A855F7")
        }
        col.addView(statusLabel, marginParams(0, 0, 0, 28))

        // IP 設定卡片
        val ipCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 28, 32, 28)
            background = cardBg("#211A38", "#4C1D95")
        }
        col.addView(ipCard, marginParams(0, 0, 0, 24))

        ipCard.addView(TextView(this).apply {
            text = "電腦端區網 IP（請查看電腦耿鬼互動面板底部顯示的 IP）"
            textSize = 12f
            setTextColor(Color.parseColor("#A78BFA"))
        })

        ipInput = EditText(this).apply {
            setText(savedIp)
            hint = "例如：192.168.1.105"
            setTextColor(Color.WHITE)
            setHintTextColor(Color.parseColor("#8B7FA8"))
            setPadding(24, 22, 24, 22)
            background = cardBg("#2D244B", "#6D28D9")
        }
        ipCard.addView(ipInput, marginParams(0, 12, 0, 18))

        ipCard.addView(TextView(this).apply {
            text = "連線埠號（預設 18765）"
            textSize = 12f
            setTextColor(Color.parseColor("#A78BFA"))
        })

        portInput = EditText(this).apply {
            setText(savedPort.toString())
            inputType = InputType.TYPE_CLASS_NUMBER
            setTextColor(Color.WHITE)
            setPadding(24, 22, 24, 22)
            background = cardBg("#2D244B", "#6D28D9")
        }
        ipCard.addView(portInput, marginParams(0, 12, 0, 0))

        permBtn = makeButton("🔓 1. 開啟「顯示在其他應用程式上層」權限", "#D97706") {
            requestOverlayPermission()
        }
        col.addView(permBtn, marginParams(0, 0, 0, 18))

        toggleServiceBtn = makeButton("🚀 2. 啟動跨裝置潛影同步服務", "#7C3AED") {
            if (GengarOverlayService.isRunning) {
                stopSyncService()
            } else {
                startSyncService()
            }
        }
        col.addView(toggleServiceBtn, marginParams(0, 0, 0, 18))

        summonBtn = makeButton("📱 立即召喚電腦耿鬼潛影來手機", "#0D9488") {
            if (!GengarOverlayService.isRunning) {
                Toast.makeText(this, "請先啟動跨裝置同步服務！", Toast.LENGTH_SHORT).show()
                return@makeButton
            }
            val i = Intent(this, GengarOverlayService::class.java).apply {
                action = GengarOverlayService.ACTION_SUMMON_PHONE
            }
            startService(i)
            Toast.makeText(this, "已發送潛影召喚訊號給電腦！", Toast.LENGTH_SHORT).show()
        }
        col.addView(summonBtn, marginParams(0, 0, 0, 18))

        returnBtn = makeButton("💻 讓耿鬼潛影返回電腦桌面", "#4F46E5") {
            val i = Intent(this, GengarOverlayService::class.java).apply {
                action = GengarOverlayService.ACTION_RETURN_PC
            }
            startService(i)
        }
        col.addView(returnBtn, marginParams(0, 0, 0, 24))

        val tips = TextView(this).apply {
            text = "💡 手機上互動小技巧：\n" +
                "• 輕點耿鬼：摸頭撒嬌，經驗與心情會同步回電腦！\n" +
                "• 按住拖曳：可把耿鬼移到任何 App 畫面的角落。\n" +
                "• 長按耿鬼：開啟快捷選單（餵食／暗影球／超進化／召鬼斯／回電腦）。\n" +
                "• 玩一陣子後，耿鬼也會自己施展潛影鑽回電腦桌面喔！"
            textSize = 12f
            setTextColor(Color.parseColor("#DDD6FE"))
            setPadding(28, 24, 28, 24)
            background = cardBg("#211A38", "#3B2F63")
        }
        col.addView(tips)

        setContentView(root)
        requestNotificationPermissionIfNeeded()
    }

    override fun onResume() {
        super.onResume()
        refreshStatusUi()
        uiHandler.post(statusRefresher)
    }

    override fun onPause() {
        super.onPause()
        uiHandler.removeCallbacks(statusRefresher)
    }

    private fun cardBg(fillHex: String, strokeHex: String): GradientDrawable =
        GradientDrawable().apply {
            setColor(Color.parseColor(fillHex))
            cornerRadius = 24f
            setStroke(3, Color.parseColor(strokeHex))
        }

    private fun makeButton(label: String, colorHex: String, onClick: () -> Unit): Button =
        Button(this).apply {
            text = label
            textSize = 14f
            isAllCaps = false
            setTextColor(Color.WHITE)
            setPadding(28, 26, 28, 26)
            background = cardBg(colorHex, colorHex)
            setOnClickListener { onClick() }
        }

    private fun marginParams(l: Int, t: Int, r: Int, b: Int): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { setMargins(l, t, r, b) }

    private fun requestOverlayPermission() {
        if (Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "懸浮視窗權限已開啟！", Toast.LENGTH_SHORT).show()
            return
        }
        val intent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:$packageName")
        )
        startActivity(intent)
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= 33) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                ActivityCompat.requestPermissions(
                    this,
                    arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                    100
                )
            }
        }
    }

    private fun startSyncService() {
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "請先開啟「顯示在其他應用程式上層」權限！", Toast.LENGTH_LONG).show()
            requestOverlayPermission()
            return
        }
        val host = ipInput.text.toString().trim()
        val port = portInput.text.toString().trim().toIntOrNull() ?: 18765
        if (host.isEmpty()) {
            Toast.makeText(this, "請輸入電腦區域網路 IP！", Toast.LENGTH_SHORT).show()
            return
        }
        getSharedPreferences("gengar_v5", MODE_PRIVATE).edit()
            .putString("pc_host", host)
            .putInt("pc_port", port)
            .apply()

        val intent = Intent(this, GengarOverlayService::class.java).apply {
            action = GengarOverlayService.ACTION_START
            putExtra(GengarOverlayService.EXTRA_HOST, host)
            putExtra(GengarOverlayService.EXTRA_PORT, port)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(intent)
        } else {
            startService(intent)
        }
        refreshStatusUi()
    }

    private fun stopSyncService() {
        val intent = Intent(this, GengarOverlayService::class.java).apply {
            action = GengarOverlayService.ACTION_STOP
        }
        startService(intent)
        refreshStatusUi()
    }

    private fun refreshStatusUi() {
        val hasOverlay = Settings.canDrawOverlays(this)
        permBtn.text = if (hasOverlay) "✅ 1. 懸浮視窗權限已開啟" else "🔓 1. 開啟「顯示在其他應用程式上層」權限"
        permBtn.background = cardBg(if (hasOverlay) "#059669" else "#D97706", if (hasOverlay) "#059669" else "#D97706")

        if (!GengarOverlayService.isRunning) {
            statusLabel.text = "⚪ 尚未啟動跨裝置同步服務"
            toggleServiceBtn.text = "🚀 2. 啟動跨裝置潛影同步服務"
            toggleServiceBtn.background = cardBg("#7C3AED", "#7C3AED")
        } else if (!GengarOverlayService.isConnectedToPc) {
            statusLabel.text = "🟡 正在尋找電腦端耿鬼...（請確認同一個 Wi-Fi）"
            toggleServiceBtn.text = "⏹ 停止跨裝置同步服務"
            toggleServiceBtn.background = cardBg("#991B1B", "#991B1B")
        } else {
            val snap = GengarOverlayService.latestSnapshot
            val locText = if (GengarOverlayService.currentLocation == "phone") {
                "📱 目前位置：正在你的手機螢幕上活動！"
            } else {
                "💻 目前位置：正在電腦桌面上活動"
            }
            statusLabel.text = "🟢 已連線電腦｜${snap.name} Lv.${snap.level}\n$locText"
            toggleServiceBtn.text = "⏹ 停止跨裝置同步服務"
            toggleServiceBtn.background = cardBg("#991B1B", "#991B1B")
        }
    }
}
