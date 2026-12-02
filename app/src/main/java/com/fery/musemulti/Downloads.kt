package com.fery.musemulti

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream

class DownloadSink(
    val out: OutputStream,
    val finish: () -> Uri?,
    val abort: () -> Unit
)

object DownloadStore {
    /**
     * Android 10+: tulis ke folder Downloads lewat MediaStore (tanpa izin tambahan).
     * Android 9: tulis ke folder Downloads milik aplikasi (Android/data/<paket>/files/Download).
     */
    fun open(ctx: Context, name: String, mime: String): DownloadSink {
        val safeName = name.replace('/', '_').ifBlank { "download" }
        return if (Build.VERSION.SDK_INT >= 29) {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, safeName)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val resolver = ctx.contentResolver
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IOException("Tidak bisa membuat file di Downloads")
            val out = resolver.openOutputStream(uri) ?: throw IOException("Tidak bisa menulis file")
            DownloadSink(
                out,
                {
                    out.close()
                    val done = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
                    resolver.update(uri, done, null, null)
                    uri
                },
                {
                    try { out.close() } catch (_: Exception) {}
                    resolver.delete(uri, null, null)
                }
            )
        } else {
            val dir = ctx.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: ctx.filesDir
            dir.mkdirs()
            val base = if (safeName.contains('.')) safeName.substringBeforeLast('.') else safeName
            val ext = if (safeName.contains('.')) "." + safeName.substringAfterLast('.') else ""
            var f = File(dir, safeName)
            var n = 1
            while (f.exists()) {
                f = File(dir, "$base ($n)$ext")
                n++
            }
            val out = FileOutputStream(f)
            DownloadSink(
                out,
                { out.close(); null },
                { try { out.close() } catch (_: Exception) {}; f.delete() }
            )
        }
    }
}
