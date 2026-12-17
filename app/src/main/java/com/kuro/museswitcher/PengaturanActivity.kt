package com.kuro.museswitcher

import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat

/**
 * Pengaturan: relay persetujuan jarak jauh, cadangan WebDAV, dan
 * cadangan terenkripsi (termasuk cookie akun, dilindungi kata sandi).
 */
class PengaturanActivity : AppCompatActivity() {

    private var sandiCadangan: String = ""

    private val eksporTerenkripsi = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri: Uri? ->
        if (uri == null) return@registerForActivityResult
        Thread {
            val hasil = runCatching {
                val berkas = Kripto.enkripsi(Jaringan.cadanganPenuh(this), sandiCadangan)
                contentResolver.openOutputStream(uri)?.use {
                    it.write(berkas.toByteArray(Charsets.UTF_8))
                }
            }
            runOnUiThread {
                Toast.makeText(this,
                    if (hasil.isSuccess) "Cadangan terenkripsi tersimpan"
                    else "Cadangan gagal disimpan",
                    Toast.LENGTH_LONG).show()
            }
        }.start()
    }

    private val imporTerenkripsi = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri == null) return@registerForActivityResult
        mintaSandi("Kata sandi cadangan") { sandi ->
            Thread {
                val hasil = runCatching {
                    val berkas = contentResolver.openInputStream(uri)?.bufferedReader()?.readText()
                        ?: error("kosong")
                    Jaringan.pulihkanCadangan(this, Kripto.dekripsi(berkas, sandi))
                }
                runOnUiThread {
                    Toast.makeText(this,
                        hasil.getOrElse { "Gagal memulihkan: kata sandi salah atau berkas rusak" },
                        Toast.LENGTH_LONG).show()
                }
            }.start()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val scroll = ScrollView(this).apply { background = Design.backgroundGradient() }
        val isi = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16f), dp(14f), dp(16f), dp(32f))
        }
        scroll.addView(isi)
        isi.addView(Design.text(this, "‹  Kembali", 14f, Design.PRIMARY, Typeface.BOLD).apply {
            isClickable = true
            setPadding(0, 0, 0, dp(10f))
            setOnClickListener { finish() }
        })
        isi.addView(Design.text(this, "Pengaturan", 20f, Design.TEXT_MAIN, Typeface.BOLD))

        // ---- Menu: pindahan dari sidebar (v1.3.1) ----
        isi.addView(judulBagian("Menu"))
        fun aksiDashboard(aksi: String) {
            setResult(RESULT_OK, android.content.Intent().putExtra("aksi", aksi))
            finish()
        }
        isi.addView(tombol("+ Tambah Akun") { aksiDashboard("tambah_akun") })
        isi.addView(tombol("Smart Switch ke kuota terbanyak") { aksiDashboard("smart") })
        isi.addView(tombol("Cari Akun") { aksiDashboard("cari") })
        isi.addView(tombol("Catatan") {
            startActivity(android.content.Intent(this, NotebookActivity::class.java))
        })
        isi.addView(tombol("Grup Chat") {
            startActivity(android.content.Intent(this, GrupActivity::class.java))
        })
        isi.addView(tombol("Skill") {
            startActivity(android.content.Intent(this, SkillActivity::class.java))
        })
        isi.addView(tombol("Cadangan akun") { aksiDashboard("cadangan") })

        // ---- Umum: notifikasi, keep-alive, urutan akun ----
        isi.addView(judulBagian("Umum"))
        isi.addView(saklar("Suara notifikasi akun",
            FiturStore.getNotifSuara(this)) { FiturStore.setNotifSuara(this, it) })
        isi.addView(Design.text(this,
            "Izin notifikasi: " + Notifikasi.statusIzin(this) +
                "\nPemantau latar: " +
                if (PantauService.berjalan) "jalan" else "tidak jalan (buka satu akun dulu)" +
                "\nKejadian terakhir: " + Notifikasi.kejadianTerakhir(this),
            12.5f, Design.TEXT_SUB).apply { setPadding(0, dp(6f), 0, dp(2f)) })
        if (!Notifikasi.izinDiberikan(this)) {
            isi.addView(tombol("Izinkan notifikasi") {
                if (android.os.Build.VERSION.SDK_INT >= 33 &&
                    shouldShowRequestPermissionRationale(
                        android.Manifest.permission.POST_NOTIFICATIONS)) {
                    requestPermissions(
                        arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 7)
                } else if (android.os.Build.VERSION.SDK_INT >= 33) {
                    // Pernah ditolak permanen / belum pernah diminta dari sini:
                    // coba minta sekali, bila sistem langsung menolak buka
                    // halaman izin aplikasi.
                    requestPermissions(
                        arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 7)
                    android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                        if (!Notifikasi.izinDiberikan(this)) {
                            runCatching {
                                startActivity(android.content.Intent(
                                    android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS
                                ).putExtra(
                                    android.provider.Settings.EXTRA_APP_PACKAGE, packageName))
                            }
                        }
                    }, 1200)
                }
            })
        }
        isi.addView(tombol("Tes notifikasi") {
            val ok = Notifikasi.tes(this)
            Toast.makeText(this,
                if (ok) "Notifikasi tes terkirim, cek bilah notifikasi"
                else "Gagal: " + Notifikasi.statusIzin(this),
                Toast.LENGTH_LONG).show()
            recreate()
        })
        isi.addView(saklar("Pantau di latar (notifikasi permanen senyap)",
            FiturStore.getPantauLatar(this)) {
            FiturStore.setPantauLatar(this, it)
            PantauService.terapkanPengaturan(this)
        })
        isi.addView(Design.text(this,
            "Pantau di latar menjaga aplikasi tetap hidup supaya persetujuan menunggu dan agent selesai tetap diberitahukan saat aplikasi tidak di depan. Matikan bila tidak mau notifikasi permanennya.",
            12.5f, Design.TEXT_SUB).apply { setPadding(0, dp(4f), 0, dp(10f)) })
        isi.addView(saklar("Keep-alive semua akun (sesi tidak dijeda)",
            FiturStore.getKeepAliveGlobal(this)) { FiturStore.setKeepAliveGlobal(this, it) })
        isi.addView(Design.text(this,
            "Keep-alive menjaga WebView akun tetap hidup saat aplikasi di latar. Bisa juga dinyalakan per akun di Edit Akun. Pemakaian baterai bisa naik.",
            12.5f, Design.TEXT_SUB).apply { setPadding(0, dp(4f), 0, dp(10f)) })
        isi.addView(tombol("Urutan akun: " +
            if (FiturStore.getUrutan(this) == "kuota") "sisa kuota terbanyak dulu"
            else "sematan + terakhir dibuka") {
            val baru = if (FiturStore.getUrutan(this) == "kuota") "biasa" else "kuota"
            FiturStore.setUrutan(this, baru)
            Toast.makeText(this, "Urutan akun diganti, kembali ke dashboard untuk melihatnya",
                Toast.LENGTH_LONG).show()
            recreate()
        })

        // ---- Relay persetujuan jarak jauh ----
        isi.addView(judulBagian("Relay persetujuan jarak jauh"))
        isi.addView(Design.text(this,
            "Bila akun minta persetujuan dan persetujuan otomatisnya mati, permintaan dikirim ke server relay, lalu keputusan setuju/tolak dari halaman relay diterapkan di akun itu. Server relay contoh ada di folder relay pada repo aplikasi ini dan harus menyala terus (mis. di VM). Relay hanya bekerja selagi layar akun terbuka.",
            12.5f, Design.TEXT_SUB).apply { setPadding(0, dp(4f), 0, dp(10f)) })
        val relaySaklar = Switch(this).apply {
            text = "Relay persetujuan aktif"
            textSize = 14f
            setTextColor(Design.TEXT_MAIN)
            isChecked = FiturStore.getRelayAktif(this@PengaturanActivity)
            setOnCheckedChangeListener { _, nyala ->
                FiturStore.setRelayAktif(this@PengaturanActivity, nyala)
            }
        }
        isi.addView(relaySaklar)
        val relayAlamat = kolom(isi, "Alamat relay", "Mis. https://relay.contoh.id",
            FiturStore.getRelayAlamat(this))
        val relayToken = kolom(isi, "Token relay", "Token rahasia server relay",
            FiturStore.getRelayToken(this), sandi = true)
        isi.addView(tombol("Simpan pengaturan relay") {
            FiturStore.setRelayAlamat(this, relayAlamat.text.toString())
            FiturStore.setRelayToken(this, relayToken.text.toString())
            Toast.makeText(this, "Pengaturan relay tersimpan", Toast.LENGTH_SHORT).show()
        })

        // ---- WebDAV ----
        isi.addView(judulBagian("Cadangan WebDAV"))
        isi.addView(Design.text(this,
            "Cadangan penuh (akun + cookie + skill) dienkripsi dulu dengan kata sandi, baru diunggah ke WebDAV. Tanpa kata sandi yang benar, isi cadangan tidak bisa dibaca.",
            12.5f, Design.TEXT_SUB).apply { setPadding(0, dp(4f), 0, dp(10f)) })
        val davAlamat = kolom(isi, "Alamat folder WebDAV", "Mis. https://dav.contoh.id/remote.php/dav/files/nama/MuseSwitcher",
            FiturStore.getWebdavAlamat(this))
        val davPengguna = kolom(isi, "Nama pengguna WebDAV", "", FiturStore.getWebdavPengguna(this))
        val davSandi = kolom(isi, "Kata sandi WebDAV", "", FiturStore.getWebdavSandi(this), sandi = true)
        isi.addView(tombol("Simpan pengaturan WebDAV") {
            FiturStore.setWebdavAlamat(this, davAlamat.text.toString())
            FiturStore.setWebdavPengguna(this, davPengguna.text.toString())
            FiturStore.setWebdavSandi(this, davSandi.text.toString())
            Toast.makeText(this, "Pengaturan WebDAV tersimpan", Toast.LENGTH_SHORT).show()
        })
        isi.addView(tombol("Unggah cadangan terenkripsi ke WebDAV") {
            mintaSandi("Buat kata sandi cadangan") { sandi ->
                Toast.makeText(this, "Mengunggah cadangan…", Toast.LENGTH_SHORT).show()
                Thread {
                    val ok = runCatching {
                        val berkas = Kripto.enkripsi(Jaringan.cadanganPenuh(this), sandi)
                        Jaringan.webdavUnggah(this, "cadangan-muse-switcher.msbak", berkas)
                    }.getOrDefault(false)
                    runOnUiThread {
                        Toast.makeText(this,
                            if (ok) "Cadangan terunggah ke WebDAV"
                            else "Unggahan gagal, periksa alamat dan kata sandi WebDAV",
                            Toast.LENGTH_LONG).show()
                    }
                }.start()
            }
        })
        isi.addView(tombol("Unduh dan pulihkan dari WebDAV") {
            mintaSandi("Kata sandi cadangan") { sandi ->
                Toast.makeText(this, "Mengunduh cadangan…", Toast.LENGTH_SHORT).show()
                Thread {
                    val hasil = runCatching {
                        val berkas = Jaringan.webdavUnduh(this, "cadangan-muse-switcher.msbak")
                            ?: error("tidak ada")
                        Jaringan.pulihkanCadangan(this, Kripto.dekripsi(berkas, sandi))
                    }
                    runOnUiThread {
                        Toast.makeText(this,
                            hasil.getOrElse { "Gagal: cadangan tidak ketemu atau kata sandi salah" },
                            Toast.LENGTH_LONG).show()
                    }
                }.start()
            }
        })

        // ---- Cadangan terenkripsi berkas ----
        isi.addView(judulBagian("Cadangan terenkripsi ke berkas"))
        isi.addView(tombol("Simpan cadangan terenkripsi") {
            mintaSandi("Buat kata sandi cadangan") { sandi ->
                sandiCadangan = sandi
                eksporTerenkripsi.launch("cadangan-muse-switcher.msbak")
            }
        })
        isi.addView(tombol("Pulihkan cadangan terenkripsi") {
            imporTerenkripsi.launch(arrayOf("*/*"))
        })

        ViewCompat.setOnApplyWindowInsetsListener(scroll) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            isi.setPadding(dp(16f), bars.top + dp(14f), dp(16f), bars.bottom + dp(32f))
            insets
        }
        setContentView(scroll)
    }

    override fun onRequestPermissionsResult(
        requestCode: Int, permissions: Array<out String>, grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 7) recreate()
    }

    private fun dp(v: Float) = Design.dp(this, v)

    private fun saklar(teks: String, awal: Boolean, berubah: (Boolean) -> Unit) =
        Switch(this).apply {
            text = teks
            textSize = 14f
            setTextColor(Design.TEXT_MAIN)
            isChecked = awal
            setOnCheckedChangeListener { _, nyala -> berubah(nyala) }
            val p = LinearLayout.LayoutParams(-1, -2)
            p.topMargin = dp(6f)
            layoutParams = p
        }

    private fun judulBagian(teks: String) =
        Design.text(this, teks, 16f, Design.TEXT_MAIN, Typeface.BOLD)
            .apply { setPadding(0, dp(22f), 0, dp(4f)) }

    private fun kolom(
        parent: LinearLayout, label: String, hint: String, nilai: String, sandi: Boolean = false
    ): EditText {
        parent.addView(Design.text(this, label, 12.5f, Design.TEXT_SUB, Typeface.BOLD)
            .apply { setPadding(0, dp(8f), 0, dp(6f)) })
        val input = EditText(this).apply {
            this.hint = hint
            setText(nilai)
            setTextColor(Design.TEXT_MAIN)
            setHintTextColor(Design.TEXT_MUTED)
            textSize = 14f
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or
                if (sandi) InputType.TYPE_TEXT_VARIATION_PASSWORD else 0
            background = Design.rounded(this@PengaturanActivity,
                Design.PANEL_BG, 12f, Design.INNER_BORDER)
            setPadding(dp(14f), dp(12f), dp(14f), dp(12f))
        }
        parent.addView(input, LinearLayout.LayoutParams(-1, -2))
        return input
    }

    private fun tombol(teks: String, aksi: () -> Unit) =
        Design.centerText(this, teks, 13.5f, android.graphics.Color.WHITE, Typeface.BOLD).apply {
            background = Design.primaryButton(this@PengaturanActivity)
            setPadding(dp(18f), dp(12f), dp(18f), dp(12f))
            isClickable = true
            setOnClickListener { aksi() }
            val p = LinearLayout.LayoutParams(-1, -2)
            p.topMargin = dp(12f)
            layoutParams = p
        }

    private fun mintaSandi(judul: String, lanjut: (String) -> Unit) {
        val input = EditText(this).apply {
            hint = "Kata sandi cadangan"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setPadding(dp(20f), dp(14f), dp(20f), dp(14f))
        }
        AlertDialog.Builder(this)
            .setTitle(judul)
            .setMessage("Kata sandi ini mengunci cadangan. Lupa kata sandi berarti cadangan tidak bisa dipulihkan.")
            .setView(input)
            .setNegativeButton("Batal", null)
            .setPositiveButton("Lanjut") { _, _ ->
                val sandi = input.text.toString()
                if (sandi.length < 6) {
                    Toast.makeText(this, "Kata sandi minimal 6 huruf", Toast.LENGTH_LONG).show()
                } else lanjut(sandi)
            }
            .show()
    }
}
