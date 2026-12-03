package com.chess.overlayadvisor

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.View

/**
 * Papan latihan manual 8x8.
 * Versi ini menyediakan pemilihan bidak dan pemindahan manual.
 * Validasi aturan catur lengkap akan ditambahkan pada tahap berikutnya.
 */
class PracticeBoardView(context: Context) : View(context) {

    private val lightSquare = Color.rgb(238, 218, 181)
    private val darkSquare = Color.rgb(119, 150, 105)
    private val selectedColor = Color.rgb(255, 210, 60)

    private val pieces = arrayOf(
        charArrayOf('r','n','b','q','k','b','n','r'),
        charArrayOf('p','p','p','p','p','p','p','p'),
        charArrayOf('.','.','.','.','.','.','.','.'),
        charArrayOf('.','.','.','.','.','.','.','.'),
        charArrayOf('.','.','.','.','.','.','.','.'),
        charArrayOf('.','.','.','.','.','.','.','.'),
        charArrayOf('P','P','P','P','P','P','P','P'),
        charArrayOf('R','N','B','Q','K','B','N','R')
    )

    private var selectedRow = -1
    private var selectedCol = -1
    var onPositionChanged: ((String) -> Unit)? = null

    private val squarePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val piecePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = android.graphics.Typeface.create("serif", android.graphics.Typeface.BOLD)
    }
    private val selectionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = selectedColor
        style = Paint.Style.STROKE
        strokeWidth = 5f
    }
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(70, 0, 0, 0)
        style = Paint.Style.STROKE
        strokeWidth = 1f
    }

    private val symbols = mapOf(
        'K' to "♔", 'Q' to "♕", 'R' to "♖", 'B' to "♗", 'N' to "♘", 'P' to "♙",
        'k' to "♚", 'q' to "♛", 'r' to "♜", 'b' to "♝", 'n' to "♞", 'p' to "♟"
    )

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cell = minOf(width, height) / 8f
        val boardWidth = cell * 8f
        val left = (width - boardWidth) / 2f
        val top = (height - boardWidth) / 2f

        for (row in 0..7) {
            for (col in 0..7) {
                val l = left + col * cell
                val t = top + row * cell
                squarePaint.color = if ((row + col) % 2 == 0) lightSquare else darkSquare
                canvas.drawRect(l, t, l + cell, t + cell, squarePaint)
                canvas.drawRect(l, t, l + cell, t + cell, gridPaint)

                if (row == selectedRow && col == selectedCol) {
                    canvas.drawRect(l + 2, t + 2, l + cell - 2, t + cell - 2, selectionPaint)
                }

                val piece = pieces[row][col]
                if (piece != '.') {
                    val symbol = symbols[piece] ?: piece.toString()
                    piecePaint.textSize = cell * 0.76f
                    piecePaint.color = if (piece.isUpperCase()) Color.WHITE else Color.rgb(25, 28, 34)
                    piecePaint.setShadowLayer(2f, 1f, 2f, Color.GRAY)
                    val x = l + cell / 2f
                    val y = t + cell * 0.78f
                    canvas.drawText(symbol, x, y, piecePaint)
                    piecePaint.clearShadowLayer()
                }
            }
        }
    }

    override fun onTouchEvent(event: android.view.MotionEvent): Boolean {
        if (event.action != android.view.MotionEvent.ACTION_UP) return true

        val cell = minOf(width, height) / 8f
        val boardWidth = cell * 8f
        val left = (width - boardWidth) / 2f
        val top = (height - boardWidth) / 2f
        val col = ((event.x - left) / cell).toInt()
        val row = ((event.y - top) / cell).toInt()

        if (row !in 0..7 || col !in 0..7) return true

        if (selectedRow == -1) {
            if (pieces[row][col] != '.') {
                selectedRow = row
                selectedCol = col
            }
        } else {
            if (row == selectedRow && col == selectedCol) {
                selectedRow = -1
                selectedCol = -1
            } else if (pieces[row][col] != '.' &&
                pieces[row][col].isUpperCase() == pieces[selectedRow][selectedCol].isUpperCase()
            ) {
                selectedRow = row
                selectedCol = col
            } else {
                var movingPiece = pieces[selectedRow][selectedCol]
                pieces[row][col] = movingPiece
                pieces[selectedRow][selectedCol] = '.'

                // Promosi visual sederhana: pion mencapai baris terakhir menjadi ratu.
                if (movingPiece == 'P' && row == 0) pieces[row][col] = 'Q'
                if (movingPiece == 'p' && row == 7) pieces[row][col] = 'q'

                selectedRow = -1
                selectedCol = -1
                onPositionChanged?.invoke("Bidak dipindahkan • posisi diperbarui")
            }
        }

        invalidate()
        return true
    }

    fun resetBoard() {
        val initial = arrayOf(
            "rnbqkbnr", "pppppppp", "........", "........",
            "........", "........", "PPPPPPPP", "RNBQKBNR"
        )
        for (row in 0..7) {
            for (col in 0..7) {
                pieces[row][col] = initial[row][col]
            }
        }
        selectedRow = -1
        selectedCol = -1
        invalidate()
        onPositionChanged?.invoke("Posisi awal • ketuk bidak lalu kotak tujuan")
    }
}
