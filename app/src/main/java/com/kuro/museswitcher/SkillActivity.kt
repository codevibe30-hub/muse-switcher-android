package com.kuro.museswitcher

import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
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
 * SKILL.md dan plugin. Skill = berkas petunjuk yang disisipkan ke kolom
 * pesan akun. Plugin = potongan JavaScript yang disuntik ke halaman akun
 * tiap halaman selesai dimuat. Keduanya bisa dimatikan per item.
 */
class SkillActivity : AppCompatActivity() {

    private lateinit var daftarBox: LinearLayout
    private var jenisImpor: String = "skill"

    private val imporBerkas = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri == null) return@registerForActivityResult
        runCatching {
            val isi = contentResolver.openInputStream(uri)?.bufferedReader()?.readText()
                ?: error("kosong")
            val nama = namaDariIsi(isi) ?: if (jenisImpor == "skill") "Skill baru" else "Plugin baru"
            FiturStore.tambahSkill(this, nama, jenisImpor, isi)
            render()
            Toast.makeText(this, "$nama terimpor", Toast.LENGTH_LONG).show()
        }.onFailure {
            Toast.makeText(this, "Berkas tidak terbaca", Toast.LENGTH_LONG).show()
        }
    }

    private fun namaDariIsi(isi: String): String? {
        for (baris in isi.lines().take(20)) {
            val b = baris.trim()
            if (b.startsWith("name:")) return b.removePrefix("name:").trim().trim('"', '\'')
            if (b.startsWith("# ")) return b.removePrefix("# ").trim()
        }
        return null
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
        isi.addView(Design.text(this, "Skill dan Plugin", 20f, Design.TEXT_MAIN, Typeface.BOLD))
        isi.addView(Design.text(this,
            "Skill disisipkan ke kolom pesan dari tombol Skill di layar akun. Plugin adalah JavaScript yang dijalankan di halaman akun; hanya pasang plugin dari sumber yang dipercaya.",
            12.5f, Design.TEXT_SUB).apply { setPadding(0, dp(6f), 0, dp(12f)) })

        val barisTombol = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        barisTombol.addView(tombolKecil("+ Skill dari berkas") {
            jenisImpor = "skill"; imporBerkas.launch(arrayOf("text/*", "*/*"))
        }, LinearLayout.LayoutParams(0, -2, 1f))
        barisTombol.addView(tombolKecil("+ Plugin dari berkas") {
            jenisImpor = "plugin"; imporBerkas.launch(arrayOf("text/*", "*/*"))
        }, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(8f) })
        isi.addView(barisTombol)
        isi.addView(tombolKecil("+ Tulis manual") { tulisManual() }.apply {
            val p = LinearLayout.LayoutParams(-1, -2); p.topMargin = dp(8f); layoutParams = p
        })

        daftarBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(14f), 0, 0)
        }
        isi.addView(daftarBox)

        ViewCompat.setOnApplyWindowInsetsListener(scroll) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            isi.setPadding(dp(16f), bars.top + dp(14f), dp(16f), bars.bottom + dp(32f))
            insets
        }
        setContentView(scroll)
        render()
    }

    private fun dp(v: Float) = Design.dp(this, v)

    private fun tombolKecil(teks: String, aksi: () -> Unit) =
        Design.centerText(this, teks, 13f, android.graphics.Color.WHITE, Typeface.BOLD).apply {
            background = Design.primaryButton(this@SkillActivity)
            setPadding(dp(14f), dp(11f), dp(14f), dp(11f))
            isClickable = true
            setOnClickListener { aksi() }
        }

    private fun render() {
        daftarBox.removeAllViews()
        val daftar = FiturStore.loadSkill(this)
        if (daftar.isEmpty()) {
            daftarBox.addView(Design.centerText(this,
                "Belum ada skill atau plugin.\nImpor berkas SKILL.md untuk memulai.",
                13.5f, Design.TEXT_SUB).apply { setPadding(0, dp(30f), 0, 0) })
            return
        }
        for (skill in daftar) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = Design.glassCard(this@SkillActivity, 16f)
                setPadding(dp(14f), dp(10f), dp(8f), dp(10f))
                val p = LinearLayout.LayoutParams(-1, -2)
                p.bottomMargin = dp(8f)
                layoutParams = p
            }
            val teks = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            teks.addView(Design.text(this, skill.nama, 14.5f, Design.TEXT_MAIN, Typeface.BOLD)
                .apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
            teks.addView(Design.text(this,
                if (skill.jenis == "skill") "Skill (SKILL.md)" else "Plugin (JavaScript)",
                12.5f, Design.TEXT_SUB))
            row.addView(teks, LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(Switch(this).apply {
                isChecked = skill.aktif
                setOnCheckedChangeListener { _, nyala ->
                    val semua = FiturStore.loadSkill(this@SkillActivity)
                    semua.firstOrNull { it.id == skill.id }?.aktif = nyala
                    FiturStore.saveSkill(this@SkillActivity, semua)
                }
            })
            row.addView(Design.centerText(this, "···", 18f, Design.TEXT_MUTED, Typeface.BOLD).apply {
                setPadding(dp(10f), dp(8f), dp(10f), dp(8f))
                isClickable = true
                setOnClickListener { aksiSkill(skill) }
            })
            daftarBox.addView(row)
        }
    }

    private fun aksiSkill(skill: FiturStore.Skill) {
        AlertDialog.Builder(this)
            .setTitle(skill.nama)
            .setItems(arrayOf("Lihat isi", "Hapus")) { _, which ->
                if (which == 0) {
                    AlertDialog.Builder(this)
                        .setTitle(skill.nama)
                        .setMessage(FiturStore.isiSkill(this, skill.id).take(4000))
                        .setPositiveButton("Tutup", null)
                        .show()
                } else {
                    FiturStore.hapusSkill(this, skill.id)
                    render()
                    Toast.makeText(this, "Terhapus", Toast.LENGTH_SHORT).show()
                }
            }
            .show()
    }

    private fun tulisManual() {
        AlertDialog.Builder(this)
            .setTitle("Tulis manual sebagai")
            .setItems(arrayOf("Skill (SKILL.md)", "Plugin (JavaScript)")) { _, which ->
                formulirManual(if (which == 0) "skill" else "plugin")
            }
            .show()
    }

    private fun formulirManual(jenis: String) {
        val kotak = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20f), dp(10f), dp(20f), dp(10f))
        }
        val namaInput = EditText(this).apply { hint = "Nama" }
        val isiInput = EditText(this).apply {
            hint = if (jenis == "skill") "Isi SKILL.md" else "JavaScript plugin"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            minLines = 6
            gravity = Gravity.TOP or Gravity.START
        }
        kotak.addView(namaInput)
        kotak.addView(isiInput)
        AlertDialog.Builder(this)
            .setTitle(if (jenis == "skill") "Skill baru" else "Plugin baru")
            .setView(kotak)
            .setNegativeButton("Batal", null)
            .setPositiveButton("Simpan") { _, _ -> simpanManual(namaInput, isiInput, jenis) }
            .show()
    }

    private fun simpanManual(namaInput: EditText, isiInput: EditText, jenis: String) {
        val nama = namaInput.text.toString().trim().ifEmpty { "Tanpa nama" }
        val isi = isiInput.text.toString()
        if (isi.isBlank()) {
            Toast.makeText(this, "Isi masih kosong", Toast.LENGTH_SHORT).show()
            return
        }
        FiturStore.tambahSkill(this, nama, jenis, isi)
        render()
        Toast.makeText(this, "$nama tersimpan", Toast.LENGTH_SHORT).show()
    }
}
