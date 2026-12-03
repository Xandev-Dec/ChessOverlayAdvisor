package com.chess.overlayadvisor

import android.content.Context
import com.catur.overlay.chess.Analyzer
import com.catur.overlay.chess.Engine
import com.catur.overlay.chess.UciEngine
import java.io.File

/** Mesin untuk papan analisis: Stockfish bila tersedia, kalau tidak mesin Java. */
object EngineHub {
    private val fallback = Engine()
    @Volatile private var uci: UciEngine? = null
    @Volatile private var starting = false

    fun ensureStarted(ctx: Context) {
        if (uci != null || starting) return
        starting = true
        val dir = ctx.applicationInfo.nativeLibraryDir
        Thread {
            try {
                val path = "$dir/libstockfish.so"
                if (File(path).exists()) uci = UciEngine.start(path, 1, 16)
            } catch (e: Exception) {
                uci = null
            } finally {
                starting = false
            }
        }.start()
    }

    fun analyzer(): Analyzer = uci?.takeIf { it.isAlive() } ?: fallback

    fun stopSearch() {
        try { uci?.stop() } catch (e: Exception) { }
        fallback.stop()
    }

    fun close() {
        try { uci?.close() } catch (e: Exception) { }
        uci = null
    }
}
