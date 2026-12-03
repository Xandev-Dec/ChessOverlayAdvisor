package com.catur.overlay.chess;

/** Akses piksel layar (RGB tanpa alfa). Diimplementasikan oleh tangkapan layar Android dan oleh uji. */
public interface Pix {
    int width();
    int height();
    /** Warna 0xRRGGBB di (x, y); koordinat di luar layar harus dijepit oleh pemanggil. */
    int rgb(int x, int y);
}
