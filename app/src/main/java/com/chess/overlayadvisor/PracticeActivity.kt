package com.chess.overlayadvisor

import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

/**
 * Layar latihan dan tinjauan posisi lokal. Tidak melakukan klik otomatis pada papan lain.
 */
class PracticeActivity : AppCompatActivity() {
    private lateinit var board: PracticeBoardView
    private lateinit var status: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        EngineHub.ensureStarted(applicationContext)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.rgb(20, 26, 36))
            setPadding(12, 12, 12, 12)
        }
        status = TextView(this).apply {
            text = "Latihan pribadi • Putih jalan"
            textSize = 15f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(8, 10, 8, 10)
        }
        board = PracticeBoardView(this).apply {
            onPositionChanged = { status.text = it }
        }

        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        top.addView(action("ANALISIS") {
            board.analysisOn = !board.analysisOn
        })
        top.addView(action("PUTIH") {
            board.flipped = false
        })
        top.addView(action("HITAM") {
            board.flipped = true
        })

        val bottom = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        bottom.addView(action("GILIRAN") { board.toggleSide() })
        bottom.addView(action("URUNGKAN") { board.undo() })
        bottom.addView(action("RESET") { board.resetBoard() })

        root.addView(status)
        root.addView(top)
        root.addView(board, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
        ))
        root.addView(bottom)
        setContentView(root)
    }

    private fun action(label: String, run: () -> Unit): Button =
        Button(this).apply {
            text = label
            textSize = 11f
            isAllCaps = false
            setOnClickListener { run() }
        }

    override fun onDestroy() {
        if (::board.isInitialized) board.analysisOn = false
        EngineHub.stopSearch()
        super.onDestroy()
    }
}
