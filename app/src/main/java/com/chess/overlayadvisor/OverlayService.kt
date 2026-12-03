package com.chess.overlayadvisor

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.ColorStateList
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
    private var guide: BoardGuideView? = null
    private var practice: LinearLayout? = null
    private var practiceParams: WindowManager.LayoutParams? = null
    private var practiceBoard: PracticeBoardView? = null
    private var practiceStatus: TextView? = null

    private val loop = android.os.Handler(android.os.Looper.getMainLooper())
    private var seenGuess = SharedState.guessId
    private val guessWatcher = object : Runnable {
        override fun run() {
            if (SharedState.guessFen != null && SharedState.guessId != seenGuess) {
                seenGuess = SharedState.guessId
                if (practice == null) {
                    try { togglePractice() } catch (_: Exception) { }
                }
            }
            loop.postDelayed(this, 700)
        }
    }

    override fun onCreate() {
        super.onCreate()
        loop.postDelayed(guessWatcher, 700)
        startNotification()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (panel == null) {
            try {
                showOverlay()
            } catch (e: Exception) {
                Toast.makeText(
                    this,
                    "Gagal menampilkan panel: ${e.message}",
                    Toast.LENGTH_LONG
                ).show()
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    private fun startNotification() {
        val channelId = "chess_overlay_channel"

        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(
                channelId,
                "Chess Overlay",
                NotificationManager.IMPORTANCE_LOW
            )
        )

        val notification = Notification.Builder(this, channelId)
            .setContentTitle("Chess Overlay aktif")
            .setContentText("Panel melayang sedang berjalan")
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setOngoing(true)
            .build()

        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(
                1,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(1, notification)
        }
    }

    private fun showOverlay() {
        val metrics = resources.displayMetrics
        val density = metrics.density

        // Grid 8x8: persegi selebar layar (papan di aplikasi catur umumnya penuh lebar),
        // di tengah vertikal. Posisi dan ukuran bisa disesuaikan dengan tombol.
        val boardSize = metrics.widthPixels.toFloat()
        val left = 0f
        val top = (metrics.heightPixels - boardSize) / 2f

        val guideView = BoardGuideView(this).apply {
            boardRect.set(left, top, left + boardSize, top + boardSize)
            visibility = View.GONE
        }
        guide = guideView

        // Lapisan grid tidak bisa disentuh, jadi tap tetap sampai ke aplikasi catur.
        val guideParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
        }
        windowManager.addView(guideView, guideParams)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(12, 12, 12, 12)
            background = GradientDrawable().apply {
                setColor(Color.rgb(25, 32, 45))
                cornerRadius = 20f
                setStroke(2, Color.rgb(80, 150, 255))
            }
        }

        val header = TextView(this).apply {
            text = "♟ CHESS OVERLAY"
            textSize = 16f
            setTextColor(Color.WHITE)
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding(8, 8, 8, 12)
        }

        val sizeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        val moveRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }

        val resizeStep = 12f * density
        val moveStep = 10f * density

        sizeRow.addView(makeButton("GRID") {
            guideView.visibility =
                if (guideView.visibility == View.VISIBLE) View.GONE
                else View.VISIBLE
        })
        sizeRow.addView(makeButton("+") { resizeGuide(resizeStep) })
        sizeRow.addView(makeButton("-") { resizeGuide(-resizeStep) })
        sizeRow.addView(makeButton("PAPAN") { togglePractice() })
        sizeRow.addView(makeButton("AUTO") {
            guideView.visibility = View.GONE
            val i = Intent(this, ProjectionActivity::class.java)
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(i)
        })
        sizeRow.addView(makeButton("X") { stopSelf() })

        moveRow.addView(makeButton("←") { moveGuide(-moveStep, 0f) })
        moveRow.addView(makeButton("↑") { moveGuide(0f, -moveStep) })
        moveRow.addView(makeButton("↓") { moveGuide(0f, moveStep) })
        moveRow.addView(makeButton("→") { moveGuide(moveStep, 0f) })

        root.addView(header)
        root.addView(sizeRow)
        val extraRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        extraRow.addView(makeButton("AKSESIBILITAS") {
            val i = Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS)
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(i)
            Toast.makeText(this, "Aktifkan 'Pengamat aplikasi catur' secara manual", Toast.LENGTH_LONG).show()
        })
        root.addView(moveRow)
        root.addView(extraRow)
        panel = root

        val panelParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            x = 20
            y = 180
        }
        windowManager.addView(root, panelParams)

        // Geser panel dengan menyeret judul (gravity END: arah x dibalik).
        header.text = "♟ CHESS OVERLAY ↔"
        header.setOnTouchListener(object : View.OnTouchListener {
            var sx = 0; var sy = 0; var tx = 0f; var ty = 0f
            override fun onTouch(v: View, e: MotionEvent): Boolean {
                when (e.action) {
                    MotionEvent.ACTION_DOWN -> { sx = panelParams.x; sy = panelParams.y; tx = e.rawX; ty = e.rawY }
                    MotionEvent.ACTION_MOVE -> {
                        panelParams.x = sx - (e.rawX - tx).toInt()
                        panelParams.y = sy + (e.rawY - ty).toInt()
                        try { windowManager.updateViewLayout(root, panelParams) } catch (_: Exception) { }
                    }
                }
                return true
            }
        })
    }

    /** Papan latihan manual 8x8 (jendela terpisah, bisa digeser dan ditutup). */
    private fun togglePractice() {
        if (practice != null) {
            hidePractice()
            return
        }
        val density = resources.displayMetrics.density
        fun dp(v: Int) = (v * density).toInt()

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(8), dp(10), dp(10))
            background = GradientDrawable().apply {
                setColor(Color.rgb(25, 32, 45))
                cornerRadius = dp(16).toFloat()
                setStroke(dp(2), Color.rgb(48, 112, 196))
            }
        }
        val title = TextView(this).apply {
            text = "♟ Papan ↔ geser"
            textSize = 13f
            setTextColor(Color.WHITE)
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(4), dp(4), dp(8))
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(12)
            y = dp(120)
        }
        title.setOnTouchListener(object : View.OnTouchListener {
            var sx = 0; var sy = 0; var tx = 0f; var ty = 0f
            override fun onTouch(v: View, e: MotionEvent): Boolean {
                when (e.action) {
                    MotionEvent.ACTION_DOWN -> {
                        sx = params.x; sy = params.y; tx = e.rawX; ty = e.rawY
                    }
                    MotionEvent.ACTION_MOVE -> {
                        params.x = sx + (e.rawX - tx).toInt()
                        params.y = sy + (e.rawY - ty).toInt()
                        try { windowManager.updateViewLayout(box, params) } catch (_: Exception) { }
                    }
                }
                return true
            }
        })
        val status = TextView(this).apply {
            text = "Ketuk bidak lalu kotak tujuan"
            textSize = 11f
            setTextColor(Color.LTGRAY)
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, dp(6))
        }
        val board = PracticeBoardView(this).apply {
            onPositionChanged = { status.text = it }
        }
        // Papan latihan selalu mandiri saat dibuka. Sinkronisasi layar hanya aktif
        // setelah pengguna menekan SAMAKAN atau sumber layar benar-benar tersedia.
        var follow = false
        // 0=ikuti orientasi layar, 1=lihat dari putih, 2=lihat dari hitam.
        var orientationMode = 0
        fun applyBoardOrientation(sourceFlipped: Boolean) {
            board.flipped = when (orientationMode) {
                1 -> false
                2 -> true
                else -> sourceFlipped
            }
        }
        val syncNote = TextView(this).apply {
            textSize = 11f
            setTextColor(Color.rgb(150, 220, 160))
            gravity = Gravity.CENTER
            text = "Mode latihan mandiri · papan siap digunakan"
        }
        // Mode cermin: gerakan pada papan analisis tidak mematikan sinkronisasi.
        // Posisi layar tetap menjadi sumber utama dan akan diperbarui otomatis.
        var loadedGuessId = -1
        val actions3 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            visibility = View.GONE
        }
        val palette = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            visibility = View.GONE
        }
        listOf("♟", "♞", "♝", "♜", "♛", "♚").forEachIndexed { i, sym ->
            palette.addView(makeButton(sym) { board.setEditType(i + 1) }, LinearLayout.LayoutParams(0, dp(40), 1f))
        }
        fun syncCheck() {
            val gf = SharedState.guessFen
            if (gf != null) {
                if (SharedState.guessId != loadedGuessId) {
                    loadedGuessId = SharedState.guessId
                    follow = false
                    applyBoardOrientation(SharedState.guessFlipped)
                    board.setPosition(gf)
                    board.editMode = true
                    actions3.visibility = View.VISIBLE
                    palette.visibility = View.VISIBLE
                }
                syncNote.setTextColor(Color.rgb(255, 190, 90))
                syncNote.text = "✎ Ketuk bidak, pilih jenisnya (♟♞♝♜♛♚), atur GILIRAN, lalu TERAPKAN"
                return
            } else if (board.editMode) {
                board.editMode = false
                actions3.visibility = View.GONE
                palette.visibility = View.GONE
            }
            val src = SharedState.sourceFen
            if (src == null) {
                syncNote.setTextColor(Color.LTGRAY)
                syncNote.text = if (follow)
                    "Menunggu sumber layar… papan latihan tetap bisa digunakan"
                else
                    "Mode latihan mandiri · belum terhubung ke layar"
                return
            }
            if (follow) {
                val sp = try { com.catur.overlay.chess.Position.fromFen(src) } catch (e: Exception) { null }
                if (sp != null && (board.diffCount(sp) != 0 || board.pos.side != sp.side)) {
                    applyBoardOrientation(SharedState.sourceFlipped)
                    board.setPosition(src)
                }
                syncNote.setTextColor(Color.rgb(150, 220, 160))
                syncNote.text = "✓ Mengikuti papan di layar"
            } else {
                val sp = try { com.catur.overlay.chess.Position.fromFen(src) } catch (e: Exception) { null }
                val d = if (sp == null) -1 else board.diffCount(sp)
                if (d == 0) {
                    syncNote.setTextColor(Color.rgb(150, 220, 160))
                    syncNote.text = "✓ Sama dengan papan di layar"
                } else {
                    syncNote.setTextColor(Color.rgb(255, 190, 90))
                    syncNote.text = "⚠ Beda $d kotak dari layar (tekan SAMAKAN)"
                }
            }
        }
        val syncLoop = object : Runnable {
            override fun run() {
                if (practice == null) return
                syncCheck()
                practice?.postDelayed(this, 600)
            }
        }
        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        val actions2 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        actions.addView(makeButton("UNDO") { board.undo() }, LinearLayout.LayoutParams(0, dp(42), 1f))
        actions.addView(makeButton("RESET") {
            follow = false
            board.resetBoard()
        }, LinearLayout.LayoutParams(0, dp(42), 1f))
        actions.addView(makeButton("SAMAKAN") {
            follow = true
            syncCheck()
        }, LinearLayout.LayoutParams(0, dp(42), 1f))
        var analysisBtn: Button? = null
        analysisBtn = makeButton("ANALISIS: MATI") {
            board.analysisOn = !board.analysisOn
            if (board.analysisOn) EngineHub.ensureStarted(this)
            analysisBtn?.text = if (board.analysisOn) "ANALISIS: ON" else "ANALISIS: MATI"
        }
        actions2.addView(analysisBtn, LinearLayout.LayoutParams(0, dp(42), 2f))
        var sideBtn: Button? = null
        sideBtn = makeButton("SISI: AUTO") {
            orientationMode = (orientationMode + 1) % 3
            applyBoardOrientation(SharedState.sourceFlipped)
            sideBtn?.text = when (orientationMode) {
                1 -> "SISI: PUTIH"
                2 -> "SISI: HITAM"
                else -> "SISI: AUTO"
            }
        }
        actions2.addView(sideBtn, LinearLayout.LayoutParams(0, dp(42), 2f))
        actions2.addView(makeButton("TUTUP") { hidePractice() }, LinearLayout.LayoutParams(0, dp(42), 1f))

        actions3.addView(makeButton("GILIRAN") { board.toggleSide() }, LinearLayout.LayoutParams(0, dp(42), 1f))
        actions3.addView(makeButton("TERAPKAN") {
            SharedState.applyFen = board.pos.toFen()
            SharedState.applyFlipped = board.flipped
            SharedState.guessFen = null
            board.editMode = false
            actions3.visibility = View.GONE
            palette.visibility = View.GONE
            follow = true
            status.text = "Posisi diterapkan"
        }, LinearLayout.LayoutParams(0, dp(42), 1f))

        // --- ukuran dan tata letak: bisa diperkecil, diperbesar, dan horizontal ---
        var boardDp = 260
        var horizontal = resources.displayMetrics.widthPixels > resources.displayMetrics.heightPixels
        val body = LinearLayout(this)
        val controls = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        controls.addView(status)
        controls.addView(syncNote)
        controls.addView(actions3)
        controls.addView(palette)
        controls.addView(actions)
        controls.addView(actions2)
        body.addView(board)
        body.addView(controls)
        fun applyLayout() {
            val bp = dp(boardDp)
            body.orientation = if (horizontal) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            board.layoutParams = LinearLayout.LayoutParams(bp, bp)
            controls.layoutParams = LinearLayout.LayoutParams(
                if (horizontal) dp(220) else bp, LinearLayout.LayoutParams.WRAP_CONTENT
            )
            try { windowManager.updateViewLayout(box, params) } catch (_: Exception) { }
        }
        fun small(label: String, action: () -> Unit) = makeButton(label, action)
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(title, LinearLayout.LayoutParams(0, dp(38), 1f))
        header.addView(small("−") { boardDp = Math.max(140, boardDp - 30); applyLayout() }, LinearLayout.LayoutParams(dp(38), dp(34)))
        header.addView(small("+") { boardDp = Math.min(340, boardDp + 30); applyLayout() }, LinearLayout.LayoutParams(dp(38), dp(34)))
        header.addView(small("⇄") { horizontal = !horizontal; applyLayout() }, LinearLayout.LayoutParams(dp(38), dp(34)))
        header.addView(small("▁") {
            body.visibility = if (body.visibility == View.VISIBLE) View.GONE else View.VISIBLE
            try { windowManager.updateViewLayout(box, params) } catch (_: Exception) { }
        }, LinearLayout.LayoutParams(dp(38), dp(34)))
        box.addView(header)
        box.addView(body)
        applyLayout()
        windowManager.addView(box, params)
        practice = box
        practiceParams = params
        practiceBoard = board
        practiceStatus = status
        box.postDelayed(syncLoop, 600)
    }

    private fun hidePractice() {
        practice?.let {
            try { windowManager.removeView(it) } catch (_: Exception) { }
        }
        practice = null
        practiceParams = null
        practiceBoard = null
        practiceStatus = null
    }

    /** step > 0 membesarkan grid, step < 0 mengecilkan (dalam piksel per sisi). */
    private fun resizeGuide(step: Float) {
        val view = guide ?: return
        val metrics = resources.displayMetrics
        val rect = view.boardRect
        val delta: Float
        if (step > 0f) {
            // Membesar: berhenti tepat di tepi layar, bukan menolak langkah penuh.
            delta = minOf(
                step,
                rect.left,
                metrics.widthPixels - rect.right,
                rect.top,
                metrics.heightPixels - rect.bottom
            )
        } else {
            // Mengecil: jaga ukuran minimum.
            val minWidth = 160f * metrics.density
            if (rect.width() <= minWidth) return
            delta = maxOf(step, -(rect.width() - minWidth) / 2f)
        }
        if (delta == 0f) return
        rect.inset(-delta, -delta)
        view.invalidate()
    }

    /** Geser grid (dalam piksel); posisinya dijaga tetap di dalam layar. */
    private fun moveGuide(dx: Float, dy: Float) {
        val view = guide ?: return
        val metrics = resources.displayMetrics
        val rect = view.boardRect
        val minDx = -rect.left
        val maxDx = metrics.widthPixels - rect.right
        val minDy = -rect.top
        val maxDy = metrics.heightPixels - rect.bottom
        val moveX = if (minDx <= maxDx) dx.coerceIn(minDx, maxDx) else 0f
        val moveY = if (minDy <= maxDy) dy.coerceIn(minDy, maxDy) else 0f
        if (moveX == 0f && moveY == 0f) return
        rect.offset(moveX, moveY)
        view.invalidate()
    }

    private fun makeButton(
        label: String,
        action: () -> Unit
    ): Button {
        return Button(this).apply {
            text = label
            textSize = 11f
            setTextColor(Color.WHITE)
            backgroundTintList = ColorStateList.valueOf(Color.rgb(45, 105, 190))
            setOnClickListener { action() }
        }
    }

    override fun onDestroy() {
        loop.removeCallbacks(guessWatcher)
        hidePractice()
        EngineHub.close()
        try { stopService(Intent(this, AutoService::class.java)) } catch (_: Exception) { }
        panel?.let {
            try {
                windowManager.removeView(it)
            } catch (_: Exception) {
            }
        }
        guide?.let {
            try {
                windowManager.removeView(it)
            } catch (_: Exception) {
            }
        }
        panel = null
        guide = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
