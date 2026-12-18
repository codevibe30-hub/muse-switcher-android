package com.kuro.museswitcher

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

/**
 * Satu pintu notifikasi akun. Sebelumnya notifikasi dibangun diam-diam di
 * AkunWebView dengan runCatching yang menelan semua kegagalan, jadi izin
 * ditolak / channel mati tidak pernah kelihatan. Di sini status izin,
 * kejadian terakhir, dan hasil kirim dicatat supaya bisa ditampilkan di
 * Pengaturan dan dibaca dari satu screenshot.
 */
object Notifikasi {

    private val idBerikut = AtomicInteger((System.currentTimeMillis() % 100000).toInt())

    fun izinDiberikan(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED

    fun statusIzin(ctx: Context): String = when {
        Build.VERSION.SDK_INT < 33 -> "tidak perlu izin (Android lama)"
        izinDiberikan(ctx) -> "diizinkan"
        else -> "BELUM diizinkan — notifikasi tidak akan muncul"
    }

    private fun prefs(ctx: Context) =
        ctx.getSharedPreferences("muse_switcher_notif", Context.MODE_PRIVATE)

    fun kejadianTerakhir(ctx: Context): String {
        val teks = prefs(ctx).getString("terakhir", null) ?: return "belum ada"
        val waktu = prefs(ctx).getLong("terakhir_waktu", 0L)
        val jam = if (waktu > 0) SimpleDateFormat("dd MMM HH:mm:ss", Locale("in", "ID"))
            .format(Date(waktu)) else "?"
        return "$teks ($jam)"
    }

    /**
     * Anti-dobel kejadian yang sama (v1.3.7): screenshot Baginda Raja
     * menunjukkan 3x "Agent selesai" akun sama dalam 3 menit. Klaim ini
     * persisten per kunci (akun+jenis) dan disinkronkan, jadi webview
     * cache + layar penuh akun yang sama tidak bisa memberitahukan
     * pesan yang sama dua kali, dan restart aplikasi tidak mengulanginya.
     * Mengembalikan true hanya untuk pengklaim pertama dalam jeda itu.
     */
    @Synchronized
    fun klaimKejadian(ctx: Context, kunci: String, sidik: String, jedaMs: Long): Boolean {
        val p = prefs(ctx)
        val sidikLama = p.getString("klaim_$kunci", null)
        val waktuLama = p.getLong("klaim_waktu_$kunci", 0L)
        val sekarang = System.currentTimeMillis()
        if (sidikLama == sidik && sekarang - waktuLama < jedaMs) return false
        p.edit()
            .putString("klaim_$kunci", sidik)
            .putLong("klaim_waktu_$kunci", sekarang)
            .apply()
        return true
    }

    /**
     * Anti-spam persetujuan otomatis (v1.3.8, screenshot Baginda Raja
     * 2026-12-18 09:03: 8 notifikasi menumpuk begitu aplikasi dibuka).
     * Akar masalah v1.3.7: batas 1/menit memakai judul halaman sebagai
     * sidik di klaimKejadian — judul berubah-ubah antar-poll, jadi
     * klaim selalu lolos dan notifikasi ditembakkan tiap 2 detik.
     * Sekarang batas lajunya murni waktu, tanpa sidik: maksimal 1
     * notifikasi persetujuan otomatis per akun per 10 menit.
     *
     * Selama masa tenang sesudah akun dimuat (backlog persetujuan lama
     * yang tertunda saat aplikasi dibuka), persetujuan tetap diklik
     * tapi TIDAK diberitahukan satu-satu; hanya dihitung. Sesudah masa
     * tenang, ringkasanSetujuOtomatis mengirim maksimal 1 ringkasan.
     *
     * Mengembalikan jumlah persetujuan yang harus diberitahukan
     * sekarang (0 = diam).
     */
    @Synchronized
    fun catatSetujuOtomatis(ctx: Context, akunId: String, masaTenang: Boolean): Int {
        val p = prefs(ctx)
        val jumlah = p.getInt("setuju_jumlah_$akunId", 0) + 1
        val sekarang = System.currentTimeMillis()
        val terakhirNotif = p.getLong("setuju_notif_waktu_$akunId", 0L)
        if (masaTenang || sekarang - terakhirNotif < 600_000L) {
            p.edit().putInt("setuju_jumlah_$akunId", jumlah).apply()
            return 0
        }
        p.edit()
            .putInt("setuju_jumlah_$akunId", 0)
            .putLong("setuju_notif_waktu_$akunId", sekarang)
            .apply()
        return jumlah
    }

    /**
     * Ringkasan backlog sesudah masa tenang berakhir: maksimal 1
     * notifikasi per akun, tetap tunduk batas 1 per 10 menit.
     * Mengembalikan jumlah yang diberitahukan (0 = tidak ada/diam).
     */
    @Synchronized
    fun ringkasanSetujuOtomatis(ctx: Context, akunId: String): Int {
        val p = prefs(ctx)
        val jumlah = p.getInt("setuju_jumlah_$akunId", 0)
        if (jumlah <= 0) return 0
        val sekarang = System.currentTimeMillis()
        val terakhirNotif = p.getLong("setuju_notif_waktu_$akunId", 0L)
        if (sekarang - terakhirNotif < 600_000L) return 0
        p.edit()
            .putInt("setuju_jumlah_$akunId", 0)
            .putLong("setuju_notif_waktu_$akunId", sekarang)
            .apply()
        return jumlah
    }

    /**
     * Dedupe kartu persetujuan di sumbernya: kartu yang sama (sidik =
     * teks kartu di sekitar tombol setuju) hanya dihitung sekali dalam
     * 10 menit per akun, walau probe melihatnya berulang tiap 2 detik
     * atau dari dua webview akun yang sama. Menyimpan beberapa sidik
     * terakhir supaya kartu bergantian tidak saling menimpa dedupe.
     */
    @Synchronized
    fun klaimKartuSetuju(ctx: Context, akunId: String, sidik: String): Boolean {
        if (sidik.isBlank()) return true
        val p = prefs(ctx)
        val kunci = "setuju_kartu_$akunId"
        val sekarang = System.currentTimeMillis()
        val entri = (p.getString(kunci, "") ?: "")
            .split("\n").filter { it.isNotBlank() }
            .mapNotNull {
                val potong = it.lastIndexOf('|')
                if (potong <= 0) null
                else it.substring(0, potong) to
                    (it.substring(potong + 1).toLongOrNull() ?: 0L)
            }
            .filter { sekarang - it.second < 600_000L }
        if (entri.any { it.first == sidik }) return false
        val baru = (entri + (sidik to sekarang)).takeLast(20)
        p.edit().putString(
            kunci, baru.joinToString("\n") { "${it.first}|${it.second}" }
        ).apply()
        return true
    }

    private fun catat(ctx: Context, teks: String) {
        prefs(ctx).edit()
            .putString("terakhir", teks)
            .putLong("terakhir_waktu", System.currentTimeMillis())
            .apply()
    }

    /** Buat channel (idempoten) dan kembalikan id-nya. */
    fun siapkanChannel(ctx: Context): String {
        val suara = FiturStore.getNotifSuara(ctx)
        val channelId = if (suara) "akun_suara_v2" else "akun_senyap_v2"
        if (Build.VERSION.SDK_INT >= 26) {
            val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channel = NotificationChannel(
                channelId, "Notifikasi akun", NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Persetujuan menunggu dan agent selesai di akun Muse"
                enableVibration(true)
                setShowBadge(true)
                if (suara) setSound(
                    android.media.RingtoneManager.getDefaultUri(
                        android.media.RingtoneManager.TYPE_NOTIFICATION
                    ), null
                ) else setSound(null, null)
            }
            nm.createNotificationChannel(channel)
        }
        return channelId
    }

    /**
     * Kirim notifikasi akun. Mengembalikan true bila benar-benar diserahkan
     * ke sistem; false bila izin belum ada atau sistem menolak.
     */
    fun kirim(
        ctx: Context, judul: String, isi: String, akunId: String? = null,
        jenis: String? = null
    ): Boolean {
        if (!izinDiberikan(ctx)) {
            catat(ctx, "GAGAL kirim \"$judul\": izin notifikasi belum diberikan")
            return false
        }
        return runCatching {
            val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (!nm.areNotificationsEnabled()) {
                catat(ctx, "GAGAL kirim \"$judul\": notifikasi aplikasi dimatikan di sistem")
                return false
            }
            val channelId = siapkanChannel(ctx)
            val buka = Intent(ctx, MainActivity::class.java).apply {
                if (akunId != null) putExtra("akun_id", akunId)
                addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            }
            val pending = PendingIntent.getActivity(
                ctx, (akunId ?: judul).hashCode(), buka,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val notif = NotificationCompat.Builder(ctx, channelId)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle(judul)
                .setContentText(isi)
                .setStyle(NotificationCompat.BigTextStyle().bigText(isi))
                .setContentIntent(pending)
                .setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_MESSAGE)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setDefaults(NotificationCompat.DEFAULT_VIBRATE)
                // Persetujuan otomatis: pembaruan notifikasi yang sama
                // tidak membunyikan/menggetarkan lagi (anti-spam v1.3.8).
                // Jenis lain (persetujuan menunggu, agent selesai)
                // tetap bergetar seperti sebelumnya.
                .setOnlyAlertOnce(jenis == "setuju_otomatis")
                .build()
            // ID stabil per akun+jenis (cadangan akun+judul): notifikasi
            // baru akun yang sama MENGGANTI yang lama di bilah, bukan
            // menumpuk. Satu notifikasi per akun per jenis, selalu.
            val idNotif = if (akunId != null)
                ("notif_${akunId}_${jenis ?: judul}").hashCode() and 0x7fffffff
            else idBerikut.incrementAndGet()
            nm.notify(idNotif, notif)
            catat(ctx, "terkirim \"$judul\"")
            true
        }.getOrElse {
            catat(ctx, "GAGAL kirim \"$judul\": ${it.javaClass.simpleName}")
            false
        }
    }

    fun tes(ctx: Context): Boolean = kirim(
        ctx, "Tes notifikasi Muse Switcher",
        "Kalau ini muncul, izin dan channel notifikasi beres. " +
            "Deteksi persetujuan/agent selesai tetap perlu kejadian asli."
    )
}
