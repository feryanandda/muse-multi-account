package com.fery.musemulti

import android.app.Application
import android.webkit.WebView

/**
 * Dijalankan sekali di setiap proses. Proses akun bernama "<paket>:accN".
 * Folder data WebView harus ditentukan di sini, sebelum WebView pertama dibuat di proses itu.
 */
class MuseApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        val proc = Application.getProcessName() ?: return
        val idx = proc.indexOf(":acc")
        if (idx < 0) return
        val suffix = proc.substring(idx + 1) // contoh: "acc3"
        Wipe.runPending(this, suffix)
        WebView.setDataDirectorySuffix(suffix)
    }
}
