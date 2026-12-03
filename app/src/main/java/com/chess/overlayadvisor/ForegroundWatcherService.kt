package com.chess.overlayadvisor

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.view.accessibility.AccessibilityEvent

/**
 * Accessibility Service yang diaktifkan sendiri oleh pengguna di Pengaturan.
 * Hanya mencatat nama aplikasi yang sedang di depan. Tidak membaca isi layar
 * (canRetrieveWindowContent=false), tidak membuat gestur, dan tidak mengendalikan aplikasi lain.
 */
class ForegroundWatcherService : AccessibilityService() {

    companion object {
        @Volatile var instance: ForegroundWatcherService? = null
            private set
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        SharedState.accessibilityOn = true
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null || (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
            event.eventType != AccessibilityEvent.TYPE_WINDOWS_CHANGED)) return
        val pkg = event.packageName?.toString() ?: return
        if (pkg == packageName || pkg == "com.android.systemui" || pkg.contains("inputmethod")) return
        SharedState.foregroundPkg = pkg
    }

    /** Mengirim ketukan ke kotak asal, lalu tujuan; dipanggil hanya setelah konfirmasi. */
    fun tapMove(x1: Float, y1: Float, x2: Float, y2: Float, done: (Boolean) -> Unit) {
        if (!SharedState.accessibilityOn || SharedState.sourcePkg.isNullOrBlank() ||
            SharedState.foregroundPkg != SharedState.sourcePkg) {
            done(false)
            return
        }
        tap(x1, y1) { first ->
            if (!first || SharedState.foregroundPkg != SharedState.sourcePkg) {
                done(false)
            } else {
                tap(x2, y2, done)
            }
        }
    }

    private fun tap(x: Float, y: Float, done: (Boolean) -> Unit) {
        val path = Path().apply { moveTo(x, y) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 100))
            .build()
        val accepted = dispatchGesture(gesture, object : GestureResultCallback() {
            override fun onCompleted(gestureDescription: GestureDescription?) = done(true)
            override fun onCancelled(gestureDescription: GestureDescription?) = done(false)
        }, null)
        if (!accepted) done(false)
    }

    override fun onInterrupt() {}

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        instance = null
        SharedState.accessibilityOn = false
        return super.onUnbind(intent)
    }
}
