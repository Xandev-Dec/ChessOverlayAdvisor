package com.chess.overlayadvisor

/** Status bersama antara mode AUTO (sumber: papan di layar), papan analisis, dan pengamat aplikasi. */
object SharedState {
    /** FEN posisi yang terbaca dari layar, null bila belum ada partai. */
    @Volatile var sourceFen: String? = null
    @Volatile var sourceFlipped: Boolean = false
    @Volatile var sourceStamp: Long = 0L

    /** Aplikasi di depan (dari Accessibility Service) dan aplikasi tempat papan pertama kali terbaca. */
    @Volatile var foregroundPkg: String? = null
    @Volatile var sourcePkg: String? = null
    @Volatile var accessibilityOn: Boolean = false
}
