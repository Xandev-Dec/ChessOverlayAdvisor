package com.chess.overlayadvisor

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import com.catur.overlay.chess.Engine
import com.catur.overlay.chess.Move
import com.catur.overlay.chess.Position
import java.util.concurrent.Executors

/**
 * Papan analisis interaktif dengan aturan catur lengkap: langkah legal, makan, rokade,
 * en passant, promosi (pilih bidak), batalkan langkah, dan panah langkah terbaik.
 */
class PracticeBoardView(context: Context) : View(context) {

    private val light = Color.rgb(238, 218, 181)
    private val dark = Color.rgb(119, 150, 105)

    var pos: Position = Position.start()
        private set
    private val history = ArrayList<Position>()
    private var lastMove = -1
    private var selected = -1
    private var targets = IntArray(0)
    private var promoFrom = -1
    private var promoTo = -1

    var flipped = false
        set(v) { field = v; invalidate() }
    /** Mode koreksi: ketuk bidak untuk mengganti jenisnya (warna tetap). */
    var editMode = false
        set(v) { field = v; selected = -1; editSel = -1; targets = IntArray(0); invalidate() }
    private var editSel = -1
    var onPositionChanged: ((String) -> Unit)? = null
    /** Dipanggil saat pengguna sendiri menggerakkan bidak (bukan dari sinkronisasi). */
    var onUserMove: (() -> Unit)? = null

    var analysisOn = false
        set(v) {
            field = v
            if (v) analyze() else { hint = -1; EngineHub.stopSearch(); invalidate() }
        }
    private var hint = -1
    private var gen = 0
    private val ui = Handler(Looper.getMainLooper())
    private val exec = Executors.newSingleThreadExecutor()

    private val sq = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pc = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("serif", Typeface.BOLD)
    }
    private val mark = Paint(Paint.ANTI_ALIAS_FLAG)
    private val symbols = mapOf(
        'K' to "♔", 'Q' to "♕", 'R' to "♖", 'B' to "♗", 'N' to "♘", 'P' to "♙",
        'k' to "♚", 'q' to "♛", 'r' to "♜", 'b' to "♝", 'n' to "♞", 'p' to "♟"
    )

    private fun cellOf(s: Int): Pair<Int, Int> {
        val f = s and 7
        val r = s shr 3
        return Pair(if (flipped) 7 - f else f, if (flipped) r else 7 - r)
    }

    private fun squareAt(col: Int, row: Int): Int {
        val f = if (flipped) 7 - col else col
        val r = if (flipped) row else 7 - row
        return r * 8 + f
    }

    private fun pieceChar(v: Int): Char {
        val c = "pnbrqk"[Math.abs(v) - 1]
        return if (v > 0) c.uppercaseChar() else c
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cell = minOf(width, height) / 8f
        val left = (width - cell * 8) / 2f
        val top = (height - cell * 8) / 2f
        for (row in 0..7) for (col in 0..7) {
            val l = left + col * cell
            val t = top + row * cell
            val s = squareAt(col, row)
            sq.color = if ((row + col) % 2 == 0) light else dark
            canvas.drawRect(l, t, l + cell, t + cell, sq)
            if (lastMove >= 0 && (s == Move.from(lastMove) || s == Move.to(lastMove))) {
                sq.color = Color.argb(90, 255, 235, 59)
                canvas.drawRect(l, t, l + cell, t + cell, sq)
            }
            if (editMode && s == editSel) {
                sq.color = Color.argb(170, 255, 120, 0)
                canvas.drawRect(l, t, l + cell, t + cell, sq)
            }
            if (s == selected) {
                sq.color = Color.argb(140, 255, 210, 60)
                canvas.drawRect(l, t, l + cell, t + cell, sq)
            }
            val v = pos.b[s]
            if (v != 0) {
                val ch = pieceChar(v)
                pc.textSize = cell * 0.76f
                pc.color = if (ch.isUpperCase()) Color.WHITE else Color.rgb(25, 28, 34)
                pc.setShadowLayer(2f, 1f, 2f, Color.GRAY)
                canvas.drawText(symbols[ch] ?: ch.toString(), l + cell / 2f, t + cell * 0.78f, pc)
                pc.clearShadowLayer()
            }
        }
        // titik langkah legal
        for (tsq in targets) {
            val (c, r) = cellOf(tsq)
            val cx = left + (c + 0.5f) * cell
            val cy = top + (r + 0.5f) * cell
            if (pos.b[tsq] != 0) {
                mark.style = Paint.Style.STROKE
                mark.strokeWidth = cell * 0.08f
                mark.color = Color.argb(190, 220, 60, 60)
                canvas.drawCircle(cx, cy, cell * 0.44f, mark)
            } else {
                mark.style = Paint.Style.FILL
                mark.color = Color.argb(150, 30, 30, 30)
                canvas.drawCircle(cx, cy, cell * 0.12f, mark)
            }
        }
        // panah langkah terbaik
        if (hint >= 0) {
            val (c1, r1) = cellOf(Move.from(hint))
            val (c2, r2) = cellOf(Move.to(hint))
            val x1 = left + (c1 + 0.5f) * cell
            val y1 = top + (r1 + 0.5f) * cell
            val x2 = left + (c2 + 0.5f) * cell
            val y2 = top + (r2 + 0.5f) * cell
            val dx = x2 - x1
            val dy = y2 - y1
            val len = Math.sqrt((dx * dx + dy * dy).toDouble()).toFloat()
            if (len > 1f) {
                val ux = dx / len
                val uy = dy / len
                val w = cell * 0.12f
                val head = w * 3.2f
                mark.color = Color.argb(200, 0, 200, 83)
                mark.style = Paint.Style.STROKE
                mark.strokeWidth = w
                mark.strokeCap = Paint.Cap.ROUND
                canvas.drawLine(x1, y1, x2 - ux * head * 0.6f, y2 - uy * head * 0.6f, mark)
                val bx = x2 - ux * head
                val by = y2 - uy * head
                val p = Path()
                p.moveTo(x2, y2)
                p.lineTo(bx - uy * head * 0.55f, by + ux * head * 0.55f)
                p.lineTo(bx + uy * head * 0.55f, by - ux * head * 0.55f)
                p.close()
                mark.style = Paint.Style.FILL
                canvas.drawPath(p, mark)
            }
        }
        // pilihan promosi
        if (promoFrom >= 0) {
            val by = top + cell * 3.5f
            val bl = left + cell * 2f
            mark.style = Paint.Style.FILL
            mark.color = Color.argb(235, 25, 32, 45)
            canvas.drawRect(bl - 4, by - 4, bl + cell * 4 + 4, by + cell + 4, mark)
            val white = pos.side == 1
            val opts = if (white) "QRBN" else "qrbn"
            for (i in 0..3) {
                pc.textSize = cell * 0.76f
                pc.color = if (white) Color.WHITE else Color.rgb(230, 230, 230)
                canvas.drawText(symbols[opts[i]] ?: "?", bl + (i + 0.5f) * cell, by + cell * 0.78f, pc)
            }
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.action != MotionEvent.ACTION_UP) return true
        val cell = minOf(width, height) / 8f
        val left = (width - cell * 8) / 2f
        val top = (height - cell * 8) / 2f
        if (promoFrom >= 0) {
            val by = top + cell * 3.5f
            val bl = left + cell * 2f
            val i = ((e.x - bl) / cell).toInt()
            if (e.y in by..(by + cell) && i in 0..3) {
                val promo = intArrayOf(Position.Q, Position.R, Position.B, Position.N)[i]
                val from = promoFrom
                val to = promoTo
                promoFrom = -1
                promoTo = -1
                play(Move.make(from, to, promo))
            } else {
                promoFrom = -1
                promoTo = -1
                selected = -1
                targets = IntArray(0)
                invalidate()
            }
            return true
        }
        if (editMode) {
            val ec = ((e.x - left) / cell).toInt()
            val er = ((e.y - top) / cell).toInt()
            if (e.x >= left && e.y >= top && ec in 0..7 && er in 0..7) {
                val es = squareAt(ec, er)
                val ev = pos.b[es]
                if (ev != 0) {
                    if (es == editSel) {
                        pos.b[es] = (if (ev > 0) 1 else -1) * ((Math.abs(ev) % 6) + 1)   // ketuk lagi: ganti jenis
                    }
                    editSel = es
                    invalidate()
                }
            }
            return true
        }
        val col = ((e.x - left) / cell).toInt()
        val row = ((e.y - top) / cell).toInt()
        if (e.x < left || e.y < top || col !in 0..7 || row !in 0..7) return true
        val s = squareAt(col, row)
        val v = pos.b[s]
        if (selected >= 0 && targets.contains(s)) {
            val pawn = Math.abs(pos.b[selected]) == Position.P
            val lastRank = (pos.side == 1 && (s shr 3) == 7) || (pos.side == -1 && (s shr 3) == 0)
            if (pawn && lastRank) {
                promoFrom = selected
                promoTo = s
                invalidate()
            } else {
                play(Move.make(selected, s, 0))
            }
            return true
        }
        if (v != 0 && (v > 0) == (pos.side == 1)) {
            selected = s
            targets = pos.legal().filter { Move.from(it) == s }.map { Move.to(it) }.distinct().toIntArray()
        } else {
            selected = -1
            targets = IntArray(0)
        }
        invalidate()
        return true
    }

    private fun play(m: Int) {
        history.add(pos)
        pos = pos.play(m)
        lastMove = m
        selected = -1
        targets = IntArray(0)
        hint = -1
        report()
        onUserMove?.invoke()
        if (analysisOn) analyze()
        invalidate()
    }

    private fun report() {
        val legal = pos.legal().size
        val msg = when {
            legal == 0 && pos.inCheck() -> "Skakmat! " + (if (pos.side == 1) "Hitam" else "Putih") + " menang"
            legal == 0 -> "Remis (pat)"
            pos.inCheck() -> (if (pos.side == 1) "Putih" else "Hitam") + " jalan • SKAK"
            else -> (if (pos.side == 1) "Putih" else "Hitam") + " jalan"
        }
        onPositionChanged?.invoke(msg)
    }

    private fun analyze() {
        val fen = pos.toFen()
        val g = ++gen
        EngineHub.stopSearch()
        if (pos.legal().isEmpty()) { hint = -1; return }
        exec.execute {
            val res = try { EngineHub.analyzer().analyze(Position.fromFen(fen), 30, 1200, 1) } catch (e: Exception) { null }
            val b = res?.best()
            ui.post {
                if (g == gen && b != null && analysisOn) {
                    hint = b.move
                    onPositionChanged?.invoke(
                        (if (pos.side == 1) "Putih" else "Hitam") + " jalan • terbaik " +
                            Move.uci(b.move) + " " + Engine.scoreText(b.score, 1)
                    )
                    invalidate()
                }
            }
        }
    }

    // ---------------------------------------------------------------- kendali luar

    fun undo() {
        if (history.isEmpty()) return
        pos = history.removeAt(history.size - 1)
        lastMove = -1
        selected = -1
        targets = IntArray(0)
        hint = -1
        report()
        if (analysisOn) analyze()
        invalidate()
    }

    /** Mode koreksi: ubah jenis bidak yang sedang dipilih (1=pion .. 6=raja), warna tetap. */
    fun setEditType(t: Int) {
        if (!editMode || editSel < 0) return
        val v = pos.b[editSel]
        if (v == 0) return
        pos.b[editSel] = (if (v > 0) 1 else -1) * t
        invalidate()
    }

    fun toggleSide() {
        pos.side = -pos.side
        pos.ep = -1
        onPositionChanged?.invoke("Giliran: " + (if (pos.side == 1) "Putih" else "Hitam"))
        invalidate()
    }

    fun resetBoard() = setPosition(Position.START_FEN)

    fun setPosition(fen: String) {
        try {
            pos = Position.fromFen(fen)
        } catch (e: Exception) {
            return
        }
        history.clear()
        lastMove = -1
        selected = -1
        targets = IntArray(0)
        promoFrom = -1
        hint = -1
        report()
        if (analysisOn) analyze()
        invalidate()
    }

    /** Jumlah kotak yang isinya beda dari posisi lain (untuk pemeriksaan sinkronisasi). */
    fun diffCount(other: Position): Int {
        var n = 0
        for (i in 0 until 64) if (pos.b[i] != other.b[i]) n++
        return n
    }

    override fun onDetachedFromWindow() {
        gen++
        exec.shutdownNow()
        super.onDetachedFromWindow()
    }
}
