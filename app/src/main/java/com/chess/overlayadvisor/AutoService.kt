package com.chess.overlayadvisor

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.util.DisplayMetrics
import android.view.Display
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.catur.overlay.chess.Analyzer
import com.catur.overlay.chess.ArrowOverlay
import com.catur.overlay.chess.BoardScanner
import com.catur.overlay.chess.Engine
import com.catur.overlay.chess.Move
import com.catur.overlay.chess.Pix
import com.catur.overlay.chess.Position
import com.catur.overlay.chess.Tracker
import com.catur.overlay.chess.UciEngine
import java.io.File
import java.nio.ByteBuffer
import java.util.concurrent.Executors

/** Piksel dari ImageReader (RGBA_8888) sebagai Pix. */
private class ImagePix(
    private val buf: ByteBuffer, private val w: Int, private val h: Int,
    private val rowStride: Int, private val pixStride: Int
) : Pix {
    override fun width(): Int = w
    override fun height(): Int = h
    override fun rgb(x: Int, y: Int): Int {
        if (x < 0 || y < 0 || x >= w || y >= h) return -1
        val o = y * rowStride + x * pixStride
        return ((buf.get(o).toInt() and 255) shl 16) or
            ((buf.get(o + 1).toInt() and 255) shl 8) or
            (buf.get(o + 2).toInt() and 255)
    }
}

/** Menggambar panah langkah terbaik tepat di atas papan asli di layar. */
private class ArrowLayer(ctx: Context) : View(ctx) {
    var shapes: List<ArrowOverlay.Shape> = emptyList()
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val colors = intArrayOf(
        Color.rgb(28, 125, 235),
        Color.rgb(0, 190, 205),
        Color.rgb(245, 165, 35)
    )

    override fun onDraw(c: Canvas) {
        if (shapes.isEmpty()) return
        val loc = IntArray(2)
        getLocationOnScreen(loc)
        c.save()
        c.translate(-loc[0].toFloat(), -loc[1].toFloat())
        shapes.take(3).forEachIndexed { index, s ->
            p.color = colors[index]
            p.style = Paint.Style.STROKE
            p.strokeWidth = s.ringW
            c.drawCircle(s.x1, s.y1, s.ringR, p)
            p.strokeWidth = s.lineW
            p.strokeCap = Paint.Cap.ROUND
            c.drawLine(s.x1, s.y1, s.lx2, s.ly2, p)
            p.style = Paint.Style.FILL
            val path = Path()
            path.moveTo(s.x2, s.y2)
            path.lineTo(s.b1x, s.b1y)
            path.lineTo(s.b2x, s.b2y)
            path.close()
            c.drawPath(path, p)
            p.textSize = (s.lineW * 2.1f).coerceAtLeast(22f)
            p.typeface = Typeface.DEFAULT_BOLD
            p.setShadowLayer(3f, 1f, 1f, Color.BLACK)
            c.drawText("#${index + 1}", s.x2 + s.lineW, s.y2 - s.lineW, p)
            p.clearShadowLayer()
        }
        c.restore()
    }
}

/**
 * Mode otomatis: rekam layar, baca papan catur asli dari layar, hitung langkah terbaik
 * dengan Stockfish, lalu gambar panah di papan.
 */
class AutoService : Service() {

    private val main = Handler(Looper.getMainLooper())
    private lateinit var wm: WindowManager
    private var arrowLayer: ArrowLayer? = null
    private var bar: LinearLayout? = null
    private var statusView: TextView? = null
    private var moveButton: TextView? = null
    private data class PendingMove(val fen: String, val x1: Float, val y1: Float, val x2: Float, val y2: Float)
    @Volatile private var pendingMove: PendingMove? = null
    @Volatile private var moveArmed = false

    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var thread: HandlerThread? = null
    private var capW = 0
    private var capH = 0

    private var recorder: ScreenRecorder? = null
    private var frameBmp: Bitmap? = null
    private var lastPushNs = 0L
    private var lastScanNs = 0L

    private val tracker = Tracker()
    private var grid: BoardScanner.Grid? = null
    private var gridFrames = 0

    @Volatile private var uci: UciEngine? = null
    private val fallback = Engine()
    private val analyzer = Executors.newSingleThreadExecutor()
    @Volatile private var analyzing = false
    private var analyzedFen = ""
    @Volatile private var gen = 0
    private var engineName = "Mesin Java"

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.getBooleanExtra("stop", false) == true) {
            stopSelf()
            return START_NOT_STICKY
        }
        val code = intent?.getIntExtra("code", 0) ?: 0
        @Suppress("DEPRECATION")
        val data: Intent? = intent?.getParcelableExtra("data")
        if (data == null || projection != null) return START_NOT_STICKY
        goForeground()
        try {
            buildUi()
            startStockfish()
            startCapture(code, data)
        } catch (e: Exception) {
            Toast.makeText(this, "Gagal memulai mode otomatis: ${e.message}", Toast.LENGTH_LONG).show()
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun goForeground() {
        val ch = "chess_auto_channel"
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(ch, "Chess Auto", NotificationManager.IMPORTANCE_LOW))
        val n = Notification.Builder(this, ch)
            .setContentTitle("Chess Overlay: mode otomatis")
            .setContentText("Merekam layar dan membaca papan")
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(
                2, n,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION or ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else if (Build.VERSION.SDK_INT >= 29) {
            startForeground(2, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            startForeground(2, n)
        }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    // ------------------------------------------------------------------ UI

    private fun buildUi() {
        val layer = ArrowLayer(this)
        arrowLayer = layer
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            if (Build.VERSION.SDK_INT >= 28) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            }
        }
        wm.addView(layer, lp)

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(4), dp(4), dp(4))
            background = GradientDrawable().apply {
                setColor(Color.argb(220, 25, 32, 45))
                cornerRadius = dp(18).toFloat()
            }
        }
        val st = TextView(this).apply {
            text = "↔ ● Mencari papan catur…"
            textSize = 12f
            setTextColor(Color.WHITE)
            setTypeface(null, Typeface.BOLD)
        }
        statusView = st
        val stop = TextView(this).apply {
            text = "  ■ BERHENTI  "
            textSize = 12f
            setTextColor(Color.WHITE)
            setTypeface(null, Typeface.BOLD)
            setPadding(dp(8), dp(8), dp(8), dp(8))
            background = GradientDrawable().apply {
                setColor(Color.rgb(190, 50, 50))
                cornerRadius = dp(14).toFloat()
            }
            setOnClickListener { stopSelf() }
        }
        val move = TextView(this).apply {
            text = "GERAK BIDAK"
            textSize = 11f
            setTextColor(Color.WHITE)
            setTypeface(null, Typeface.BOLD)
            setPadding(dp(8), dp(8), dp(8), dp(8))
            background = GradientDrawable().apply {
                setColor(Color.rgb(35, 125, 75))
                cornerRadius = dp(14).toFloat()
            }
            setOnClickListener { confirmOrRunMove() }
        }
        moveButton = move
        box.addView(st)
        box.addView(move, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { leftMargin = dp(6) })
        box.addView(stop, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { leftMargin = dp(8) })
        bar = box
        val bp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = dp(28)
        }
        st.setOnTouchListener(object : View.OnTouchListener {
            var sx = 0; var sy = 0; var tx = 0f; var ty = 0f
            override fun onTouch(v: View, e: android.view.MotionEvent): Boolean {
                when (e.action) {
                    android.view.MotionEvent.ACTION_DOWN -> { sx = bp.x; sy = bp.y; tx = e.rawX; ty = e.rawY }
                    android.view.MotionEvent.ACTION_MOVE -> {
                        bp.x = sx + (e.rawX - tx).toInt()
                        bp.y = sy + (e.rawY - ty).toInt()
                        try { wm.updateViewLayout(box, bp) } catch (_: Exception) { }
                    }
                }
                return true
            }
        })
        wm.addView(box, bp)
    }

    private fun setMoveButton(label: String, enabled: Boolean) {
        main.post {
            moveButton?.text = label
            moveButton?.isEnabled = enabled
            moveButton?.alpha = if (enabled) 1f else 0.45f
        }
    }

    /** Tekan sekali untuk meninjau, tekan lagi untuk mengirim langkah yang sama. */
    private fun confirmOrRunMove() {
        val move = pendingMove
        if (move == null) {
            Toast.makeText(this, "Belum ada langkah yang siap", Toast.LENGTH_SHORT).show()
            return
        }
        if (!moveArmed) {
            moveArmed = true
            setMoveButton("KONFIRMASI", true)
            Toast.makeText(this, "Periksa panah dan langkah, lalu tekan KONFIRMASI", Toast.LENGTH_LONG).show()
            return
        }
        moveArmed = false
        setMoveButton("MENGIRIM…", false)
        if (!SharedState.accessibilityOn || SharedState.sourcePkg.isNullOrBlank() ||
            SharedState.foregroundPkg != SharedState.sourcePkg ||
            SharedState.sourceFen != move.fen ||
            System.currentTimeMillis() - SharedState.sourceStamp > 2500L) {
            pendingMove = null
            setMoveButton("GERAK BIDAK", false)
            Toast.makeText(this, "Dibatalkan: papan berubah atau layanan tidak aktif", Toast.LENGTH_LONG).show()
            return
        }
        val service = ForegroundWatcherService.instance
        if (service == null) {
            setMoveButton("GERAK BIDAK", false)
            Toast.makeText(this, "Aktifkan layanan aksesibilitas Chess Overlay", Toast.LENGTH_LONG).show()
            return
        }
        service.tapMove(move.x1, move.y1, move.x2, move.y2) { ok ->
            main.post {
                pendingMove = null
                setMoveButton("GERAK BIDAK", false)
                Toast.makeText(this, if (ok) "Sentuhan dikirim; periksa papan" else "Gagal mengirim sentuhan", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun status(s: String) {
        main.post { statusView?.text = s }
    }

    private fun showArrow(shapes: List<ArrowOverlay.Shape>?) {
        main.post {
            arrowLayer?.shapes = shapes ?: emptyList()
            arrowLayer?.invalidate()
        }
    }

    // ------------------------------------------------------------- Stockfish

    private fun startStockfish() {
        val dir = applicationInfo.nativeLibraryDir
        Thread {
            try {
                val path = "$dir/libstockfish.so"
                if (!File(path).exists()) throw java.io.IOException("libstockfish.so tidak ada")
                val threads = Math.max(1, Math.min(4, Runtime.getRuntime().availableProcessors() - 1))
                val e = UciEngine.start(path, threads, 64)
                uci = e
                engineName = e.name
                main.post { Toast.makeText(this, "Mesin: ${e.name}", Toast.LENGTH_SHORT).show() }
            } catch (ex: Exception) {
                engineName = "Mesin Java (cadangan)"
                main.post { Toast.makeText(this, "Stockfish tidak tersedia, memakai mesin cadangan", Toast.LENGTH_LONG).show() }
            }
        }.start()
    }

    // -------------------------------------------------- tangkap layar + baca

    @Suppress("DEPRECATION")
    private fun startCapture(code: Int, data: Intent) {
        val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val proj = mpm.getMediaProjection(code, data)
        proj.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() { main.post { stopSelf() } }
        }, main)
        projection = proj

        val dm = DisplayMetrics()
        (getSystemService(Context.DISPLAY_SERVICE) as DisplayManager)
            .getDisplay(Display.DEFAULT_DISPLAY).getRealMetrics(dm)
        capW = dm.widthPixels
        capH = dm.heightPixels

        val t = HandlerThread("auto-capture")
        t.start()
        thread = t
        val h = Handler(t.looper)

        try {
            val r = ScreenRecorder(this, capW, capH)
            r.start()
            recorder = r
        } catch (e: Exception) {
            recorder = null
            Toast.makeText(this, "Rekam video gagal, analisis tetap jalan", Toast.LENGTH_LONG).show()
        }

        val rd = ImageReader.newInstance(capW, capH, PixelFormat.RGBA_8888, 3)
        reader = rd
        rd.setOnImageAvailableListener({ onImage(it) }, h)
        virtualDisplay = proj.createVirtualDisplay(
            "auto-capture", capW, capH, dm.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, rd.surface, null, null
        )
        h.postDelayed(heartbeat, 500)
    }

    private val heartbeat = object : Runnable {
        override fun run() {
            val rec = recorder
            val bmp = frameBmp
            if (rec != null && rec.active && bmp != null && System.nanoTime() - lastPushNs > 500_000_000L) {
                rec.push(bmp)
                lastPushNs = System.nanoTime()
            }
            thread?.looper?.let { Handler(it).postDelayed(this, 500) }
        }
    }

    private fun onImage(r: ImageReader) {
        val img = try { r.acquireLatestImage() } catch (e: Exception) { null } ?: return
        try {
            val plane = img.planes[0]
            val rowPx = plane.rowStride / plane.pixelStride
            val now = System.nanoTime()
            val rec = recorder
            if (rec != null && rec.active && now - lastPushNs >= 60_000_000L) {
                var bmp = frameBmp
                if (bmp == null || bmp.width != rowPx || bmp.height != img.height) {
                    bmp = Bitmap.createBitmap(rowPx, img.height, Bitmap.Config.ARGB_8888)
                    frameBmp = bmp
                }
                val b = plane.buffer
                b.rewind()
                bmp.copyPixelsFromBuffer(b)
                rec.push(bmp)
                lastPushNs = now
            }
            if (now - lastScanNs >= 300_000_000L) {
                lastScanNs = now
                scan(ImagePix(plane.buffer, img.width, img.height, plane.rowStride, plane.pixelStride))
            }
        } catch (e: Exception) {
            // lewati frame bermasalah
        } finally {
            img.close()
        }
    }

    private var arrowSq = intArrayOf(-1, -1)

    private var themeKey = ""

    private fun themeFile(key: String) = File(filesDir, "tema_$key.txt")

    /** Bentuk bidak yang sudah dipelajari disimpan per tema papan, supaya partai di tengah makin akurat. */
    private fun loadTheme(o: BoardScanner.Observation) {
        fun q(c: Int) = ((c shr 16 and 255) / 40).toString() + "-" + ((c shr 8 and 255) / 40) + "-" + ((c and 255) / 40)
        val key = q(o.bgLight) + "_" + q(o.bgDark)
        if (key == themeKey) return
        themeKey = key
        tracker.classifier.clearLearned()
        try {
            val f = themeFile(key)
            if (f.exists()) tracker.classifier.deserialize(f.readText())
        } catch (e: Exception) { }
    }

    private fun saveTheme() {
        if (themeKey.isEmpty()) return
        try { themeFile(themeKey).writeText(tracker.classifier.serialize()) } catch (e: Exception) { }
    }

    private var hiddenByApp = false

    /** True bila pengguna sedang di aplikasi lain (diketahui dari Accessibility Service bila aktif). */
    private fun otherAppInFront(): Boolean {
        if (!SharedState.accessibilityOn) return false
        val src = SharedState.sourcePkg ?: return false
        val fg = SharedState.foregroundPkg ?: return false
        return fg != src
    }

    private fun scan(raw: Pix) {
        if (otherAppInFront()) {
            if (!hiddenByApp) {
                hiddenByApp = true
                arrowSq = intArrayOf(-1, -1)
                showArrow(null)
                status("● Dijeda: aplikasi catur tidak di depan")
            }
            return
        }
        if (hiddenByApp) {
            hiddenByApp = false
            analyzedFen = ""
        }
        var g = grid
        gridFrames++
        g = if (g != null && gridFrames % 40 != 0) BoardScanner.recheck(raw, g) else BoardScanner.find(raw)
        if (g == null) {
            if (grid != null) {
                grid = null
                tracker.reset()
                SharedState.sourceFen = null
                arrowSq = intArrayOf(-1, -1)
                showArrow(null)
                status("● Mencari papan catur…")
            }
            return
        }
        grid = g
        val px: Pix = if (arrowSq[0] >= 0)
            ArrowOverlay(raw, g, tracker.flipped, arrowSq[0], arrowSq[1]) else raw
        val obs = BoardScanner.read(px, g, null)
        if (!obs.plausible || g.size < 0.4f * raw.width()) {
            // bukan papan catur (mis. layar beranda atau foto)
            grid = null
            tracker.reset()
            analyzedFen = ""
            arrowSq = intArrayOf(-1, -1)
            SharedState.sourceFen = null
            SharedState.guessFen = null
            showArrow(null)
            status("● Mencari papan catur…")
            return
        }
        loadTheme(obs)
        val result = tracker.update(obs)
        if (result == Tracker.STARTED) saveTheme()
        val af = SharedState.applyFen
        if (af != null) {
            SharedState.applyFen = null
            if (tracker.adopt(af, SharedState.applyFlipped)) {
                analyzedFen = ""
                SharedState.guessFen = null
                saveTheme()
                status("✓ Posisi diterapkan, mengikuti partai…")
            } else {
                SharedState.guessId++
                main.post { Toast.makeText(this, "Posisi tidak valid, periksa lagi", Toast.LENGTH_LONG).show() }
            }
        }
        if (result == Tracker.SYNCED && tracker.approximate && tracker.game != null) {
            SharedState.guessFen = tracker.game!!.current().toFen()
            SharedState.guessFlipped = tracker.flipped
            SharedState.guessId++
        }
        val game = tracker.game
        if (game != null && !tracker.approximate) {
            SharedState.sourceFen = game.current().toFen()
            SharedState.sourceFlipped = tracker.flipped
            SharedState.sourceStamp = System.currentTimeMillis()
            // Kunci sumber hanya ke aplikasi Chess.com, bukan paket sementara dari overlay/sistem.
            if (SharedState.sourcePkg == null && SharedState.foregroundPkg == "com.chess") {
                SharedState.sourcePkg = "com.chess"
            }
        }
        if (game == null) {
            status("● Papan ditemukan. Menunggu posisi awal / langkah…")
            return
        }
        if (result == Tracker.LOST) {
            analyzedFen = ""
            arrowSq = intArrayOf(-1, -1)
            showArrow(null)
            status("● Posisi hilang, menyinkron ulang…")
            return
        }
        if (tracker.approximate) {
            analyzedFen = ""
            arrowSq = intArrayOf(-1, -1)
            showArrow(null)
            status("✎ Partai di tengah terbaca. Periksa jenis bidak di Papan, lalu TERAPKAN")
            return
        }
        val pos = game.current()
        val fen = pos.toFen()
        if (fen == analyzedFen) return
        analyzedFen = fen
        gen++
        uci?.stop()
        // Analisis mengikuti sisi yang tercantum sebagai giliran pada FEN, bukan
        // hanya sisi yang berada di bawah layar. Dengan begitu pengguna dapat
        // berlatih memakai putih maupun hitam, termasuk saat papan tidak dibalik.
        val sideLabel = if (pos.side > 0) "putih" else "hitam"
        status("● Menghitung langkah terbaik untuk $sideLabel…")
        val myGen = gen
        val flipped = tracker.flipped
        val gridNow = g
        analyzer.execute {
            if (myGen != gen) return@execute
            val a: Analyzer = uci?.takeIf { it.isAlive() } ?: fallback
            val posNow = Position.fromFen(fen)
            val res = try { a.analyze(posNow, 40, 2200, 3) } catch (e: Exception) { null }
            if (myGen != gen) return@execute
            val legalNow = posNow.legal()
            val candidates = (res?.lines ?: emptyList()).take(3).filter { line ->
                val mv = line.move
                val fromState = obs.state[tracker.squareToCell(Move.from(mv))]
                val toState = obs.state[tracker.squareToCell(Move.to(mv))]
                legalNow.contains(mv) && fromState != 0 && fromState != 2 && toState != fromState
            }
            if (candidates.isEmpty()) {
                analyzedFen = ""
                arrowSq = intArrayOf(-1, -1)
                showArrow(null)
                status("● Pembacaan belum cocok, memeriksa ulang…")
                return@execute
            }
            val bestMove = candidates.first().move
            arrowSq = intArrayOf(Move.from(bestMove), Move.to(bestMove))
            val shapes = candidates.map { line ->
                ArrowOverlay.shape(gridNow, flipped, Move.from(line.move), Move.to(line.move))
            }
            val bestShape = shapes.first()
            pendingMove = PendingMove(fen, bestShape.x1, bestShape.y1, bestShape.x2, bestShape.y2)
            moveArmed = false
            setMoveButton("GERAK BIDAK", SharedState.accessibilityOn && SharedState.sourcePkg != null)
            showArrow(shapes)
            val labels = candidates.mapIndexed { index, line ->
                "#${index + 1} ${Move.uci(line.move)} ${Engine.scoreText(line.score, 1)}"
            }.joinToString("   ")
            status("$labels  •  ${res?.depth ?: 0} ply  •  $engineName")
        }
    }

    // ------------------------------------------------------ templat bidak

    private fun setupGlyphs() {
        try {
            val chars = arrayOf("", "♟", "♞", "♝", "♜", "♛", "♚")
            val hf = doubleArrayOf(0.0, 0.60, 0.74, 0.78, 0.66, 0.82, 0.86)
            for (t in 1..6) {
                val paint = Paint(Paint.ANTI_ALIAS_FLAG)
                paint.textSize = 200f
                paint.typeface = Typeface.DEFAULT
                val path = Path()
                paint.getTextPath(chars[t], 0, 1, 0f, 0f, path)
                val b = RectF()
                path.computeBounds(b, true)
                if (b.height() < 1f || b.width() < 1f) return
                val sc = (hf[t] * 64 / b.height()).toFloat()
                val bmp = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
                val c = Canvas(bmp)
                c.drawColor(Color.WHITE)
                val m = Matrix()
                m.postTranslate(-(b.left + b.width() / 2), -b.bottom)
                m.postScale(sc, sc)
                m.postTranslate(32f, (64 * 0.93).toFloat())
                path.transform(m)
                val fill = Paint(Paint.ANTI_ALIAS_FLAG)
                fill.color = Color.BLACK
                c.drawPath(path, fill)
                val mask = BooleanArray(256)
                for (j in 0 until 16) for (i in 0 until 16) {
                    mask[j * 16 + i] = (bmp.getPixel(i * 4 + 2, j * 4 + 2) and 255) < 128
                }
                bmp.recycle()
                tracker.classifier.setGlyph(t, mask)
            }
        } catch (e: Exception) {
            // tanpa templat: hanya partai dari posisi awal yang bisa diikuti
        }
    }

    override fun onDestroy() {
        gen++
        SharedState.sourceFen = null
        SharedState.sourcePkg = null
        pendingMove = null
        try { uci?.stop() } catch (e: Exception) { }
        try { reader?.setOnImageAvailableListener(null, null) } catch (e: Exception) { }
        try { virtualDisplay?.release() } catch (e: Exception) { }
        try { reader?.close() } catch (e: Exception) { }
        try { projection?.stop() } catch (e: Exception) { }
        val saved = try { recorder?.stop() ?: false } catch (e: Exception) { false }
        try { thread?.quitSafely() } catch (e: Exception) { }
        analyzer.shutdownNow()
        Thread { try { uci?.close() } catch (e: Exception) { } }.start()
        arrowLayer?.let { try { wm.removeView(it) } catch (e: Exception) { } }
        bar?.let { try { wm.removeView(it) } catch (e: Exception) { } }
        if (saved) {
            Toast.makeText(this, "Video tersimpan di Movies/ChessOverlayAdvisor", Toast.LENGTH_LONG).show()
        }
        super.onDestroy()
    }
}
