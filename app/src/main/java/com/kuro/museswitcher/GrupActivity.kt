package com.kuro.museswitcher

import android.annotation.SuppressLint
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import org.json.JSONObject

/**
 * Grup chat multi-akun: satu pesan disiarkan ke semua akun anggota grup.
 * Tiap akun dibuka di WebView tersembunyi dengan profilnya sendiri, pesan
 * disisipkan ke kolom pesan dan dikirim, lalu balasan dipanen dari halaman.
 * Selector kolom pesan/tombol kirim BELUM teruji di halaman Muse asli;
 * bila gagal, grup tetap menyimpan transkrip dan pesan bisa disalin manual.
 */
class GrupActivity : AppCompatActivity() {

    private lateinit var isiBox: LinearLayout
    private lateinit var judulView: android.widget.TextView
    private var grupAktif: FiturStore.Grup? = null
    private var sedangMengirim = false
    private val penangan = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = Design.backgroundGradient()
        }
        val kepala = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16f), dp(14f), dp(16f), dp(8f))
        }
        kepala.addView(Design.text(this, "‹  Kembali", 14f, Design.PRIMARY, Typeface.BOLD).apply {
            isClickable = true
            setOnClickListener { if (grupAktif != null) tampilDaftarGrup() else finish() }
        })
        judulView = Design.text(this, "Grup Chat", 18f, Design.TEXT_MAIN, Typeface.BOLD)
            .apply { setPadding(dp(14f), 0, 0, 0) }
        kepala.addView(judulView, LinearLayout.LayoutParams(0, -2, 1f))
        kepala.addView(Design.centerText(this, "+ Grup", 13f,
            android.graphics.Color.WHITE, Typeface.BOLD).apply {
            background = Design.primaryButton(this@GrupActivity)
            setPadding(dp(14f), dp(9f), dp(14f), dp(9f))
            isClickable = true
            setOnClickListener { buatGrup() }
        })
        root.addView(kepala)
        val scroll = ScrollView(this).apply { isFillViewport = true }
        isiBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14f), dp(6f), dp(14f), dp(24f))
        }
        scroll.addView(isiBox)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            root.setPadding(0, bars.top, 0, bars.bottom)
            insets
        }
        setContentView(root)
        tampilDaftarGrup()
    }

    private fun dp(v: Float) = Design.dp(this, v)

    private fun tampilDaftarGrup() {
        grupAktif = null
        judulView.text = "Grup Chat"
        isiBox.removeAllViews()
        isiBox.addView(Design.text(this,
            "Satu pesan disiarkan ke semua akun anggota grup, balasan tiap akun masuk ke transkrip grup ini.",
            12.5f, Design.TEXT_SUB).apply { setPadding(0, 0, 0, dp(12f)) })
        val daftar = FiturStore.loadGrup(this)
        if (daftar.isEmpty()) {
            isiBox.addView(Design.centerText(this,
                "Belum ada grup.\nKetuk + Grup, pilih akun anggotanya.",
                13.5f, Design.TEXT_SUB).apply { setPadding(0, dp(30f), 0, 0) })
            return
        }
        val akunSemua = SiteStore.load(this).associateBy { it.id }
        for (grup in daftar) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = Design.glassCard(this@GrupActivity, 16f)
                setPadding(dp(14f), dp(12f), dp(14f), dp(12f))
                isClickable = true
                setOnClickListener { bukaGrup(grup) }
                setOnLongClickListener { aksiGrup(grup); true }
                val p = LinearLayout.LayoutParams(-1, -2)
                p.bottomMargin = dp(8f)
                layoutParams = p
            }
            row.addView(Design.text(this, grup.nama, 15f, Design.TEXT_MAIN, Typeface.BOLD))
            row.addView(Design.text(this,
                grup.anggota.mapNotNull { akunSemua[it]?.name }.joinToString(", ")
                    .ifBlank { "Belum ada anggota" },
                12.5f, Design.TEXT_SUB).apply { setPadding(0, dp(3f), 0, 0) })
            isiBox.addView(row)
        }
    }

    private fun aksiGrup(grup: FiturStore.Grup) {
        AlertDialog.Builder(this)
            .setTitle(grup.nama)
            .setItems(arrayOf("Buka grup", "Hapus grup")) { _, which ->
                if (which == 0) bukaGrup(grup) else {
                    FiturStore.saveGrup(this,
                        FiturStore.loadGrup(this).filter { it.id != grup.id })
                    tampilDaftarGrup()
                }
            }
            .show()
    }

    private fun buatGrup() {
        val akun = SiteStore.load(this)
        if (akun.size < 2) {
            Toast.makeText(this, "Butuh minimal 2 akun untuk grup", Toast.LENGTH_LONG).show()
            return
        }
        val namaInput = EditText(this).apply {
            hint = "Nama grup"
            setPadding(dp(20f), dp(14f), dp(20f), dp(14f))
        }
        AlertDialog.Builder(this)
            .setTitle("Grup baru")
            .setView(namaInput)
            .setNegativeButton("Batal", null)
            .setPositiveButton("Pilih anggota") { _, _ ->
                val nama = namaInput.text.toString().trim().ifEmpty { "Grup baru" }
                val dipilih = BooleanArray(akun.size) { true }
                AlertDialog.Builder(this)
                    .setTitle("Anggota grup $nama")
                    .setMultiChoiceItems(akun.map { it.name }.toTypedArray(), dipilih) { _, i, nyala ->
                        dipilih[i] = nyala
                    }
                    .setNegativeButton("Batal", null)
                    .setPositiveButton("Buat grup") { _, _ ->
                        val anggota = akun.filterIndexed { i, _ -> dipilih[i] }.map { it.id }
                        if (anggota.isEmpty()) {
                            Toast.makeText(this, "Pilih minimal satu anggota", Toast.LENGTH_LONG).show()
                            return@setPositiveButton
                        }
                        val daftar = FiturStore.loadGrup(this)
                        daftar.add(FiturStore.Grup(
                            java.util.UUID.randomUUID().toString(), nama,
                            anggota.toMutableList()))
                        FiturStore.saveGrup(this, daftar)
                        tampilDaftarGrup()
                    }
                    .show()
            }
            .show()
    }

    private fun bukaGrup(grup: FiturStore.Grup) {
        grupAktif = grup
        judulView.text = grup.nama
        isiBox.removeAllViews()
        val transkrip = FiturStore.loadTranskrip(this, grup.id)
        if (transkrip.isEmpty()) {
            isiBox.addView(Design.centerText(this,
                "Belum ada pesan. Tulis pesan di bawah, pesan disiarkan ke semua anggota.",
                13f, Design.TEXT_SUB).apply { setPadding(0, dp(20f), 0, dp(12f)) })
        }
        for ((dari, teks) in transkrip) isiBox.addView(gelembung(dari, teks))
        val barisKirim = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(10f), 0, 0)
        }
        val pesanInput = EditText(this).apply {
            hint = "Pesan untuk semua anggota…"
            setTextColor(Design.TEXT_MAIN)
            setHintTextColor(Design.TEXT_MUTED)
            textSize = 14f
            background = Design.rounded(this@GrupActivity,
                Design.PANEL_BG, 14f, Design.INNER_BORDER)
            setPadding(dp(14f), dp(12f), dp(14f), dp(12f))
        }
        barisKirim.addView(pesanInput, LinearLayout.LayoutParams(0, -2, 1f))
        barisKirim.addView(Design.centerText(this, "Kirim", 13.5f,
            android.graphics.Color.WHITE, Typeface.BOLD).apply {
            background = Design.primaryButton(this@GrupActivity)
            setPadding(dp(18f), dp(12f), dp(18f), dp(12f))
            isClickable = true
            val p = LinearLayout.LayoutParams(-2, -2)
            p.leftMargin = dp(8f)
            layoutParams = p
            setOnClickListener {
                val pesan = pesanInput.text.toString().trim()
                if (pesan.isEmpty() || sedangMengirim) return@setOnClickListener
                pesanInput.setText("")
                siarkan(grup, pesan)
            }
        })
        isiBox.addView(barisKirim)
    }

    private fun gelembung(dari: String, teks: String): LinearLayout {
        val kotak = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = if (dari == "Saya")
                Design.rounded(this@GrupActivity, Design.PRIMARY_SOFT, 14f, Design.BORDER)
            else Design.glassCard(this@GrupActivity, 14f)
            setPadding(dp(12f), dp(9f), dp(12f), dp(9f))
            val p = LinearLayout.LayoutParams(-1, -2)
            p.bottomMargin = dp(8f)
            layoutParams = p
        }
        kotak.addView(Design.text(this, dari, 12f, Design.PRIMARY, Typeface.BOLD))
        kotak.addView(Design.text(this, teks, 13.5f, Design.TEXT_MAIN)
            .apply { setPadding(0, dp(2f), 0, 0) })
        return kotak
    }

    private fun catat(grup: FiturStore.Grup, dari: String, teks: String) {
        val transkrip = FiturStore.loadTranskrip(this, grup.id)
        transkrip.add(dari to teks)
        FiturStore.saveTranskrip(this, grup.id, transkrip)
        if (grupAktif?.id == grup.id) bukaGrup(grup)
    }

    /** Siarkan berurutan ke tiap anggota supaya WebView tidak bertumpuk. */
    private fun siarkan(grup: FiturStore.Grup, pesan: String) {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
            Toast.makeText(this, "WebView perangkat ini tidak mendukung profil terpisah",
                Toast.LENGTH_LONG).show()
            return
        }
        sedangMengirim = true
        catat(grup, "Saya", pesan)
        val anggota = SiteStore.load(this).filter { it.id in grup.anggota }
        fun kirimBerikutnya(indeks: Int) {
            if (indeks >= anggota.size) {
                sedangMengirim = false
                Toast.makeText(this, "Siaran grup selesai", Toast.LENGTH_SHORT).show()
                return
            }
            val akun = anggota[indeks]
            kirimKeAkun(akun, pesan) { balasan ->
                catat(grup, akun.name, balasan)
                kirimBerikutnya(indeks + 1)
            }
        }
        kirimBerikutnya(0)
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun kirimKeAkun(akun: Site, pesan: String, selesai: (String) -> Unit) {
        val wadah = FrameLayout(this)
        val wv = WebView(this)
        WebViewCompat.setProfile(wv, akun.id)
        wv.settings.javaScriptEnabled = true
        wv.settings.domStorageEnabled = true
        wadah.addView(wv, FrameLayout.LayoutParams(1, 1))
        isiBox.addView(wadah, LinearLayout.LayoutParams(1, 1))
        var beres = false
        fun tutup(balasan: String) {
            if (beres) return
            beres = true
            runCatching { isiBox.removeView(wadah); wv.destroy() }
            selesai(balasan)
        }
        penangan.postDelayed({
            tutup("Tidak ada balasan terbaca dalam 2 menit. Buka akun ini untuk melihat jawabannya.")
        }, 120000)
        wv.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView, url: String?) {
                penangan.postDelayed({
                    val aman = JSONObject.quote(pesan)
                    val jsKirim = "(function(){var kolom=document.querySelector('textarea,[contenteditable=true]');" +
                        "if(!kolom)return 'tidak ada kolom';kolom.focus();" +
                        "if(kolom.tagName==='TEXTAREA'){var setter=Object.getOwnPropertyDescriptor(" +
                        "window.HTMLTextAreaElement.prototype,'value').set;" +
                        "setter.call(kolom,$aman);kolom.dispatchEvent(new Event('input',{bubbles:true}));}" +
                        "else{document.execCommand('insertText',false,$aman);}" +
                        "return 'terisi';})();"
                    view.evaluateJavascript(jsKirim) { hasil ->
                        if (hasil?.contains("terisi") != true) {
                            tutup("Kolom pesan tidak ketemu. Akun mungkin belum login atau halaman berubah.")
                            return@evaluateJavascript
                        }
                        penangan.postDelayed({
                            val jsKirimTombol = "(function(){var tombol=[].slice.call(document.querySelectorAll('button'));" +
                                "for(var i=0;i<tombol.length;i++){var label=(tombol[i].getAttribute('aria-label')||" +
                                "tombol[i].innerText||'').toLowerCase();" +
                                "if(/kirim|send/.test(label)&&!tombol[i].disabled){tombol[i].click();return 'terkirim';}}" +
                                "return 'tombol tidak ketemu';})();"
                            view.evaluateJavascript(jsKirimTombol) { hasilKirim ->
                                if (hasilKirim?.contains("terkirim") != true) {
                                    tutup("Pesan terisi tapi tombol kirim tidak ketemu. Buka akun ini untuk mengirim sendiri.")
                                } else {
                                    panenBalasan(view, pesan, 0) { tutup(it) }
                                }
                            }
                        }, 800)
                    }
                }, 2500)
            }
        }
        wv.loadUrl(akun.url)
    }

    /** Panen teks balasan terpanjang yang bukan pesan kita, tunggu sampai stabil. */
    private fun panenBalasan(view: WebView, pesan: String, percobaan: Int, selesai: (String) -> Unit) {
        if (percobaan > 24) {
            selesai("Balasan belum terbaca. Buka akun ini untuk melihat jawabannya.")
            return
        }
        val js = "(function(){var blok=[].slice.call(document.querySelectorAll('p,div,article,section'));" +
            "var terbaik='';for(var i=0;i<blok.length;i++){var t=(blok[i].innerText||'').trim();" +
            "if(t.length>terbaik.length&&t.length<8000)terbaik=t;}return terbaik;})();"
        view.evaluateJavascript(js) { hasil ->
            val teks = runCatching {
                JSONObject("{\"x\":" + (hasil ?: "null") + "}").optString("x")
            }.getOrDefault("").trim()
            val bersih = teks.replace(pesan, "").trim()
            if (bersih.length > 40) selesai(bersih.take(4000))
            else penangan.postDelayed({ panenBalasan(view, pesan, percobaan + 1, selesai) }, 5000)
        }
    }
}
