package com.chess.overlayadvisor

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

class OverlayService : Service() {

    private lateinit var windowManager: WindowManager
    private var panel: LinearLayout? = null
    private var boardView: BoardGuideView? = null
    private var statusView: TextView? = null
    private var expanded = false
    private var panelParams: WindowManager.LayoutParams? = null

    private val blue = Color.rgb(48, 112, 196)
    private val dark = Color.rgb(25, 32, 45)

    override fun onCreate() {
        super.onCreate()
        startNotification()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (panel == null) {
            try {
                showPanel()
            } catch (e: Exception) {
                Toast.makeText(this, "Gagal menampilkan panel: ${e.message}", Toast.LENGTH_LONG).show()
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    private fun startNotification() {
        val channelId = "chess_overlay_channel"
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(channelId, "Chess Overlay", NotificationManager.IMPORTANCE_LOW)
        )

        val notification = Notification.Builder(this, channelId)
            .setContentTitle("ChessOverlayAdvisor aktif")
            .setContentText("Panel catur sedang berjalan")
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setOngoing(true)
            .build()

        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(1, notification)
        }
    }

    private fun showPanel() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(8), dp(10), dp(10))
            background = rounded(dark, dp(16), blue, dp(2))
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(3), dp(2), dp(5))
        }

        val title = TextView(this).apply {
            text = "♟ ChessOverlayAdvisor"
            textSize = 14f
            setTextColor(Color.WHITE)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(title, LinearLayout.LayoutParams(0, dp(42), 1f))

        val expandButton = makeButton("＋") { setExpanded(!expanded) }
        expandButton.contentDescription = "Perbesar atau perkecil panel"
        header.addView(expandButton, LinearLayout.LayoutParams(dp(48), dp(42)))

        val closeButton = makeButton("×") { stopSelf() }
        closeButton.contentDescription = "Tutup panel"
        header.addView(closeButton, LinearLayout.LayoutParams(dp(44), dp(42)))

        // Sentuh dan geser bagian judul untuk memindahkan panel.
        header.setOnTouchListener(object : View.OnTouchListener {
            private var startX = 0
            private var startY = 0
            private var touchX = 0f
            private var touchY = 0f

            override fun onTouch(v: View, event: MotionEvent): Boolean {
                val params = panelParams ?: return false
                when (event.action) {
                    MotionEvent.ACTION_DOWN -> {
                        startX = params.x
                        startY = params.y
                        touchX = event.rawX
                        touchY = event.rawY
                        return true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        params.x = startX + (event.rawX - touchX).toInt()
                        params.y = startY + (event.rawY - touchY).toInt()
                        try {
                            panel?.let { windowManager.updateViewLayout(it, params) }
                        } catch (_: Exception) { }
                        return true
                    }
                    MotionEvent.ACTION_UP -> return true
                }
                return false
            }
        })

        root.addView(header)

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }

        val board = BoardGuideView(this).apply {
            onPositionChanged = { message ->
                statusView?.text = message
            }
        }
        boardView = board
        content.addView(
            board,
            LinearLayout.LayoutParams(dp(280), dp(280))
        )

        val status = TextView(this).apply {
            text = "Posisi awal • ketuk bidak lalu kotak tujuan"
            textSize = 11f
            setTextColor(Color.LTGRAY)
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, dp(6))
        }
        statusView = status
        content.addView(status, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ))

        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        actions.addView(makeButton("RESET") {
            boardView?.resetBoard()
            statusView?.text = "Posisi awal diatur ulang"
        }, LinearLayout.LayoutParams(0, dp(42), 1f))
        actions.addView(makeButton("KECILKAN") {
            setExpanded(false)
        }, LinearLayout.LayoutParams(0, dp(42), 1f))
        content.addView(actions)

        root.addView(content)
        panel = root

        panelParams = WindowManager.LayoutParams(
            dp(72),
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(12)
            y = dp(120)
        }

        windowManager.addView(root, panelParams)
        setExpanded(false)
    }

    private fun setExpanded(value: Boolean) {
        expanded = value
        val root = panel ?: return
        val params = panelParams ?: return
        val content = if (root.childCount > 1) root.getChildAt(1) else return
        content.visibility = if (value) View.VISIBLE else View.GONE
        params.width = if (value) dp(312) else dp(190)
        try {
            windowManager.updateViewLayout(root, params)
        } catch (_: Exception) { }
    }

    private fun makeButton(label: String, action: () -> Unit): Button {
        return Button(this).apply {
            text = label
            textSize = 11f
            isAllCaps = false
            setTextColor(Color.WHITE)
            background = rounded(blue, dp(9))
            setPadding(dp(4), 0, dp(4), 0)
            setOnClickListener { action() }
        }
    }

    private fun rounded(
        color: Int,
        radius: Int,
        strokeColor: Int? = null,
        strokeWidth: Int = 0
    ) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = radius.toFloat()
        if (strokeColor != null && strokeWidth > 0) {
            setStroke(strokeWidth, strokeColor)
        }
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    override fun onDestroy() {
        panel?.let {
            try { windowManager.removeView(it) } catch (_: Exception) { }
        }
        panel = null
        boardView = null
        statusView = null
        panelParams = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
