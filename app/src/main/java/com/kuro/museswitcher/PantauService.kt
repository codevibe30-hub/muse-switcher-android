package com.kuro.museswitcher

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat

/**
 * Layanan latar yang menjaga proses aplikasi tetap hidup selagi ada akun
 * terbuka, supaya pemantau persetujuan/agent-selesai di AkunWebView tetap
 * jalan saat aplikasi di latar. Tanpa ini Android membekukan/membunuh
 * proses dan notifikasi tidak pernah terpicu.
 * Notifikasi permanennya sengaja senyap (IMPORTANCE_LOW).
 */
class PantauService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val channelId = "pantau_latar"
        if (Build.VERSION.SDK_INT >= 26) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(
                NotificationChannel(
                    channelId, "Pemantau akun", NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Menjaga pemantau persetujuan dan agent selesai tetap jalan"
                    setShowBadge(false)
                }
            )
        }
        val buka = Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val pending = PendingIntent.getActivity(
            this, 4242, buka,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notif = NotificationCompat.Builder(this, channelId)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("Muse Switcher memantau akun")
            .setContentText("Persetujuan menunggu dan agent selesai akan diberitahukan")
            .setContentIntent(pending)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(4242, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(4242, notif)
        }
        berjalan = true
        return START_STICKY
    }

    override fun onDestroy() {
        berjalan = false
        super.onDestroy()
    }

    companion object {
        @Volatile var berjalan: Boolean = false
            private set

        private var pemakai = 0

        @Synchronized
        fun pakai(ctx: Context) {
            pemakai++
            if (!FiturStore.getPantauLatar(ctx)) return
            runCatching {
                ContextCompat.startForegroundService(
                    ctx, Intent(ctx, PantauService::class.java)
                )
            }
        }

        @Synchronized
        fun lepas(ctx: Context) {
            pemakai = (pemakai - 1).coerceAtLeast(0)
            if (pemakai == 0) runCatching { ctx.stopService(Intent(ctx, PantauService::class.java)) }
        }

        fun terapkanPengaturan(ctx: Context) {
            if (FiturStore.getPantauLatar(ctx)) {
                if (pemakai > 0) runCatching {
                    ContextCompat.startForegroundService(
                        ctx, Intent(ctx, PantauService::class.java)
                    )
                }
            } else {
                runCatching { ctx.stopService(Intent(ctx, PantauService::class.java)) }
            }
        }
    }
}
