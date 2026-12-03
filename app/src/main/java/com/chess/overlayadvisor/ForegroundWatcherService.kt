package com.chess.overlayadvisor

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent

/**
 * Accessibility Service yang diaktifkan sendiri oleh pengguna di Pengaturan.
 * Hanya mencatat nama aplikasi yang sedang di depan. Tidak membaca isi layar
 * (canRetrieveWindowContent=false), tidak membuat gestur, dan tidak mengendalikan aplikasi lain.
 */
class ForegroundWatcherService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        SharedState.accessibilityOn = true
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null || event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        if (pkg == packageName || pkg == "com.android.systemui" || pkg.contains("inputmethod")) return
        SharedState.foregroundPkg = pkg
    }

    override fun onInterrupt() {}

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        SharedState.accessibilityOn = false
        return super.onUnbind(intent)
    }
}
