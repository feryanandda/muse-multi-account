package com.fery.musemulti

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import java.util.concurrent.atomic.AtomicInteger

object Notifier {
    private const val CH_REPLY = "reply"
    private const val CH_DOWNLOAD = "download"
    private val downloadId = AtomicInteger(10_000)

    fun ensureChannels(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CH_REPLY, "Muse selesai menjawab", NotificationManager.IMPORTANCE_DEFAULT)
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_DOWNLOAD, "Unduhan", NotificationManager.IMPORTANCE_LOW)
        )
    }

    fun replyDone(ctx: Context, slot: Int, accountName: String, snippet: String) {
        ensureChannels(ctx)
        val nm = NotificationManagerCompat.from(ctx)
        if (!nm.areNotificationsEnabled()) return
        val open = Intent(ctx, AccountRegistry.activityClass(slot))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val pi = PendingIntent.getActivity(
            ctx, slot, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val body = snippet.ifBlank { "Muse selesai menjawab" }
        val n = NotificationCompat.Builder(ctx, CH_REPLY)
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle(accountName)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()
        try { nm.notify(1000 + slot, n) } catch (_: SecurityException) {}
    }

    fun cancelReply(ctx: Context, slot: Int) {
        NotificationManagerCompat.from(ctx).cancel(1000 + slot)
    }

    fun downloadDone(ctx: Context, fileName: String, uri: Uri?, mime: String) {
        ensureChannels(ctx)
        val nm = NotificationManagerCompat.from(ctx)
        if (!nm.areNotificationsEnabled()) return
        val b = NotificationCompat.Builder(ctx, CH_DOWNLOAD)
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle(fileName)
            .setContentText("Unduhan selesai, tersimpan di Downloads")
            .setAutoCancel(true)
        if (uri != null) {
            val view = Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, mime)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            val pi = PendingIntent.getActivity(
                ctx, downloadId.get(), view, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            b.setContentIntent(pi)
        }
        try { nm.notify(downloadId.getAndIncrement(), b.build()) } catch (_: SecurityException) {}
    }
}
