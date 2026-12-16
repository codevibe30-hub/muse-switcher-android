package com.kuro.museswitcher

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat

/**
 * Muse Switcher versi Android: banyak akun Muse terisolasi dalam satu
 * aplikasi, ganti akun cepat, tiap akun sesi loginnya sendiri.
 * Situs terisolasi kustom tetap bisa ditambah (alamat bebas).
 * Seluruh bahasa antarmuka: Bahasa Indonesia.
 */
class MainActivity : AppCompatActivity() {

    private lateinit var listBox: LinearLayout
    private lateinit var emptyBox: LinearLayout
    private var sites: MutableList<Site> = mutableListOf()
    private var kataCari: String = ""

    private val eksporCadangan = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri: Uri? ->
        if (uri == null) return@registerForActivityResult
        runCatching {
            contentResolver.openOutputStream(uri)?.use { out ->
                out.write(SiteStore.toJson(sites).toByteArray(Charsets.UTF_8))
            }
            Toast.makeText(this, "Cadangan tersimpan (tanpa sesi login)", Toast.LENGTH_LONG).show()
        }.onFailure {
            Toast.makeText(this, "Cadangan gagal disimpan", Toast.LENGTH_LONG).show()
        }
    }

    private var akunCookie: Site? = null

    private val eksporCookie = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri: Uri? ->
        val akun = akunCookie ?: return@registerForActivityResult
        if (uri == null) return@registerForActivityResult
        runCatching {
            contentResolver.openOutputStream(uri)?.use { out ->
                out.write(Jaringan.eksporCookie(akun).toByteArray(Charsets.UTF_8))
            }
            Toast.makeText(this, "Cookie ${akun.name} tereksport. Berkas ini setara kunci login, simpan baik-baik.", Toast.LENGTH_LONG).show()
        }.onFailure {
            Toast.makeText(this, "Ekspor cookie gagal", Toast.LENGTH_LONG).show()
        }
    }

    private val imporCookie = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        val akun = akunCookie ?: return@registerForActivityResult
        if (uri == null) return@registerForActivityResult
        runCatching {
            val mentah = contentResolver.openInputStream(uri)?.bufferedReader()?.readText()
                ?: error("kosong")
            val jumlah = Jaringan.imporCookie(akun, mentah)
            Toast.makeText(this, "$jumlah cookie terpasang ke ${akun.name}", Toast.LENGTH_LONG).show()
        }.onFailure {
            Toast.makeText(this, "Berkas cookie tidak terbaca", Toast.LENGTH_LONG).show()
        }
    }

    private val imporCadangan = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri == null) return@registerForActivityResult
        runCatching {
            val raw = contentResolver.openInputStream(uri)?.bufferedReader()?.readText()
                ?: error("kosong")
            val masuk = SiteStore.parse(raw)
            require(masuk.isNotEmpty()) { "kosong" }
            // Akun hasil impor diberi identitas baru supaya sesi login lama
            // tidak tertimpa; pengguna login sendiri di tiap akun.
            for (s in masuk) sites.add(s.copy(id = SiteStore.newId()))
            SiteStore.save(this, sites)
            renderList()
            Toast.makeText(this, "${masuk.size} akun terimpor, silakan login di tiap akun", Toast.LENGTH_LONG).show()
        }.onFailure {
            Toast.makeText(this, "Berkas cadangan tidak terbaca", Toast.LENGTH_LONG).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        sites = SiteStore.load(this)
        if (android.os.Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 7)
        }
        setContentView(buildUi())
        renderList()
    }

    override fun onResume() {
        super.onResume()
        sites = SiteStore.load(this)
        renderList()
    }

    private fun buildUi(): View {
        val root = FrameLayout(this).apply { background = Design.backgroundGradient() }
        val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(column, FrameLayout.LayoutParams(-1, -1))

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = Design.rounded(this@MainActivity, Design.CHROME_BG, 0f)
            setPadding(dp(14f), dp(10f), dp(14f), dp(10f))
        }
        val brandMark = Design.centerText(this, "M", 14f, Color.WHITE, Typeface.BOLD).apply {
            background = Design.primaryButton(this@MainActivity)
        }
        header.addView(brandMark, LinearLayout.LayoutParams(dp(28f), dp(28f)))
        header.addView(
            Design.text(this, "Muse Switcher", 15f, Design.TEXT_MAIN, Typeface.BOLD)
                .apply { setPadding(dp(9f), 0, 0, 0) },
            LinearLayout.LayoutParams(0, -2, 1f)
        )
        val cadanganBtn = Design.centerText(this, "Cadangan", 13f, Design.PRIMARY, Typeface.BOLD).apply {
            background = Design.pill(this@MainActivity, Design.GLASS_STRONG, Design.GLASS_BORDER)
            setPadding(dp(14f), dp(9f), dp(14f), dp(9f))
            isClickable = true
            setOnClickListener { showCadangan() }
        }
        header.addView(cadanganBtn)
        val addBtn = Design.centerText(this, "+ Tambah Akun", 13f, Color.WHITE, Typeface.BOLD).apply {
            background = Design.primaryButton(this@MainActivity)
            setPadding(dp(16f), dp(9f), dp(16f), dp(9f))
            isClickable = true
            setOnClickListener { showSiteSheet(null) }
        }
        val addParams = LinearLayout.LayoutParams(-2, -2)
        addParams.leftMargin = dp(8f)
        header.addView(addBtn, addParams)
        column.addView(header)

        val garisChrome = View(this).apply { setBackgroundColor(Design.BORDER) }
        column.addView(garisChrome, LinearLayout.LayoutParams(-1, dp(1f)))

        // Segmented workspace switcher ala topbar desktop
        val segWrap = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(12f), dp(10f), dp(12f), dp(10f))
        }
        val seg = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = Design.rounded(this@MainActivity, Design.SEG_TRACK, 11f, Design.BORDER)
            setPadding(dp(3f), dp(3f), dp(3f), dp(3f))
        }
        fun segItem(teks: String, aktif: Boolean, tujuan: Class<*>?) =
            Design.centerText(this, teks, 12.5f,
                if (aktif) Design.PRIMARY else Design.TEXT_SUB,
                if (aktif) Typeface.BOLD else Typeface.NORMAL).apply {
                if (aktif) background =
                    Design.rounded(this@MainActivity, Design.PANEL_BG, 8f, Design.BORDER)
                setPadding(dp(14f), dp(7f), dp(14f), dp(7f))
                isClickable = true
                setOnClickListener {
                    if (tujuan != null) startActivity(Intent(this@MainActivity, tujuan))
                }
            }
        seg.addView(segItem("▦ Ruang Kerja", true, null))
        seg.addView(segItem("💬 Grup Chat", false, GrupActivity::class.java))
        seg.addView(segItem("☆ Skill", false, SkillActivity::class.java))
        seg.addView(segItem("⚙ Atur", false, PengaturanActivity::class.java))
        segWrap.addView(seg)
        column.addView(segWrap)

        val cari = EditText(this).apply {
            hint = "⌕  Saring akun / alamat / label…"
            setTextColor(Design.TEXT_MAIN)
            setHintTextColor(Design.TEXT_MUTED)
            textSize = 14f
            isSingleLine = true
            background = Design.rounded(this@MainActivity, Design.PANEL_BG, 10f, Design.BORDER)
            setPadding(dp(14f), dp(11f), dp(14f), dp(11f))
            addTextChangedListener(object : android.text.TextWatcher {
                override fun afterTextChanged(t: android.text.Editable?) {
                    kataCari = t?.toString()?.trim()?.lowercase() ?: ""
                    renderList()
                }
                override fun beforeTextChanged(t: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(t: CharSequence?, a: Int, b: Int, c: Int) {}
            })
        }
        val cariParams = LinearLayout.LayoutParams(-1, -2)
        cariParams.setMargins(dp(12f), 0, dp(12f), dp(10f))
        column.addView(cari, cariParams)

        val scroll = ScrollView(this).apply { isFillViewport = true }
        val scrollInner = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        emptyBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(24f), dp(48f), dp(24f), dp(24f))
            addView(Design.centerText(this@MainActivity, "Belum ada akun", 16f, Design.TEXT_MAIN, Typeface.BOLD))
            addView(Design.centerText(
                this@MainActivity,
                "Ketuk + Akun untuk menambah akun Muse pertama.\nLogin dilakukan sendiri di dalam akun itu.",
                13.5f, Design.TEXT_SUB, Typeface.NORMAL
            ).apply { setPadding(0, dp(8f), 0, 0) })
        }
        scrollInner.addView(emptyBox)
        listBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12f), 0, dp(12f), dp(64f))
        }
        scrollInner.addView(listBox)
        scroll.addView(scrollInner)
        column.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        val capsule = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = Design.rounded(this@MainActivity, Design.CHROME_BG, 0f)
            setPadding(dp(14f), dp(9f), dp(14f), dp(9f))
        }
        capsule.addView(Design.centerText(this, "v1.1.0", 11.5f, Design.TEXT_SUB, Typeface.BOLD).apply {
            background = Design.rounded(this@MainActivity, Design.PANEL_BG, 8f, Design.BORDER)
            setPadding(dp(12f), dp(6f), dp(12f), dp(6f))
        })
        capsule.addView(Design.text(this, "Akun terisolasi · sesi terpisah", 11.5f, Design.TEXT_MUTED)
            .apply { setPadding(dp(10f), 0, 0, 0) }, LinearLayout.LayoutParams(0, -2, 1f))
        val capsuleParams = FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM)
        root.addView(capsule, capsuleParams)

        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            column.setPadding(0, bars.top, 0, 0)
            capsule.setPadding(dp(14f), dp(9f), dp(14f), bars.bottom + dp(9f))
            capsule.layoutParams = capsuleParams
            insets
        }
        return root
    }

    private fun dp(v: Float): Int = Design.dp(this, v)

    private fun urut(): List<Site> = sites
        .filter { kataCari.isEmpty() || it.name.lowercase().contains(kataCari) }
        .sortedWith(compareByDescending<Site> { it.disematkan }.thenByDescending { it.terakhirDibuka })

    private fun renderList() {
        if (!::listBox.isInitialized) return
        listBox.removeAllViews()
        val tampil = urut()
        emptyBox.visibility = if (tampil.isEmpty()) View.VISIBLE else View.GONE
        for (site in tampil) listBox.addView(siteRow(site))
    }

    /** Kartu akun ala sidebar desktop: avatar + nama + alamat, kotak kuota
     *  dengan bar, badge status, baris Atur di bawah. */
    private fun siteRow(site: Site): View {
        val indeks = sites.indexOf(site) + 1
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = Design.glassCard(this@MainActivity, 16f)
            elevation = dp(1f).toFloat()
            setPadding(dp(14f), dp(12f), dp(14f), dp(10f))
            isClickable = true
            setOnClickListener { openSite(site) }
            setOnLongClickListener { showSiteActions(site); true }
            val params = LinearLayout.LayoutParams(-1, -2)
            params.bottomMargin = dp(10f)
            layoutParams = params
        }
        val kepala = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val warnaAvatar = listOf(
            Color.parseColor("#0064E0"), Color.parseColor("#0E9F6E"),
            Color.parseColor("#D92D4B"), Color.parseColor("#7C3AED"),
            Color.parseColor("#C27803"), Color.parseColor("#0891B2")
        )[kotlin.math.abs(site.name.hashCode()) % 6]
        val avatarWrap = FrameLayout(this)
        val avatar = Design.centerText(this,
            site.name.trim().firstOrNull()?.uppercase() ?: "?",
            16f, Color.WHITE, Typeface.BOLD).apply {
            background = Design.lingkaran(warnaAvatar)
        }
        avatarWrap.addView(avatar, FrameLayout.LayoutParams(dp(40f), dp(40f)))
        val titik = View(this).apply { background = Design.lingkaran(Design.ONLINE, Color.WHITE) }
        val titikParams = FrameLayout.LayoutParams(dp(11f), dp(11f), Gravity.BOTTOM or Gravity.END)
        avatarWrap.addView(titik, titikParams)
        kepala.addView(avatarWrap, LinearLayout.LayoutParams(dp(40f), dp(40f)))
        val texts = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(11f), 0, dp(6f), 0)
        }
        val barisNama = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        barisNama.addView(Design.text(this,
            (if (site.disematkan) "📌 " else "") + site.name,
            14.5f, Design.TEXT_MAIN, Typeface.BOLD).apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        })
        if (site.persetujuanOtomatis) {
            barisNama.addView(Design.badge(this, "Otomatis", Design.WARN, Design.WARN_SOFT)
                .apply {
                    val p = LinearLayout.LayoutParams(-2, -2)
                    p.leftMargin = dp(7f)
                    layoutParams = p
                })
        }
        texts.addView(barisNama)
        texts.addView(Design.text(this, SiteStore.hostOf(site.url), 12f, Design.TEXT_MUTED).apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(0, dp(2f), 0, 0)
        })
        kepala.addView(texts, LinearLayout.LayoutParams(0, -2, 1f))
        kepala.addView(Design.centerText(this, "#$indeks", 11f, Design.TEXT_MUTED, Typeface.BOLD).apply {
            background = Design.rounded(this@MainActivity, Design.PANEL_SUBTLE, 6f, Design.BORDER)
            setPadding(dp(7f), dp(3f), dp(7f), dp(3f))
        })
        row.addView(kepala)

        // Kotak kuota panel-subtle dengan bar gradasi, seperti desktop
        val teksKuota = site.kuotaOtomatis.ifBlank { site.catatanKuota }
        if (teksKuota.isNotBlank()) {
            val persen = Regex("(\\d{1,3})\\s*%").find(teksKuota)
                ?.groupValues?.get(1)?.toIntOrNull()?.coerceIn(0, 100)
            val kotak = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = Design.rounded(this@MainActivity, Design.PANEL_SUBTLE, 12f, Design.BORDER)
                setPadding(dp(12f), dp(10f), dp(12f), dp(10f))
                val p = LinearLayout.LayoutParams(-1, -2)
                p.topMargin = dp(11f)
                layoutParams = p
            }
            val barisKuota = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            barisKuota.addView(Design.text(this, "Kuota", 12f, Design.TEXT_SUB),
                LinearLayout.LayoutParams(0, -2, 1f))
            barisKuota.addView(Design.text(this,
                if (persen != null) "$persen% terpakai" else teksKuota,
                12f, Design.TEXT_MAIN, Typeface.BOLD).apply {
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            })
            kotak.addView(barisKuota)
            if (persen != null) {
                val rel = FrameLayout(this).apply {
                    background = Design.rounded(this@MainActivity,
                        Color.parseColor("#E8E4DA"), 999f)
                    val p = LinearLayout.LayoutParams(-1, dp(6f))
                    p.topMargin = dp(8f)
                    layoutParams = p
                }
                val isiBar = View(this).apply {
                    background = GradientDrawableKuota(persen)
                }
                rel.post {
                    val lebar = (rel.width * persen / 100).coerceAtLeast(dp(6f))
                    isiBar.layoutParams = FrameLayout.LayoutParams(lebar, -1)
                }
                rel.addView(isiBar, FrameLayout.LayoutParams(dp(6f), -1))
                kotak.addView(rel)
            }
            if (persen != null && teksKuota.length > 12) {
                kotak.addView(Design.text(this, teksKuota, 11.5f, Design.TEXT_MUTED).apply {
                    maxLines = 2
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    setPadding(0, dp(7f), 0, 0)
                })
            }
            row.addView(kotak)
        }

        // Badge + baris Atur bawah kartu, seperti desktop
        val bawah = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(10f), 0, 0)
        }
        bawah.addView(Design.badge(this, "Daring", Design.ONLINE, Design.ONLINE_SOFT))
        if (site.proxy.isNotBlank()) {
            bawah.addView(Design.badge(this, "Proksi", Design.PRIMARY, Design.PRIMARY_SOFT)
                .apply {
                    val p = LinearLayout.LayoutParams(-2, -2)
                    p.leftMargin = dp(6f)
                    layoutParams = p
                })
        }
        bawah.addView(View(this), LinearLayout.LayoutParams(0, -2, 1f))
        bawah.addView(Design.text(this, "⚙ Atur", 12f, Design.TEXT_SUB, Typeface.BOLD).apply {
            isClickable = true
            setPadding(dp(8f), dp(6f), dp(8f), dp(6f))
            setOnClickListener { showSiteActions(site) }
        })
        bawah.addView(Design.text(this, "Buka →", 12f, Design.PRIMARY, Typeface.BOLD).apply {
            isClickable = true
            setPadding(dp(8f), dp(6f), 0, dp(6f))
            setOnClickListener { openSite(site) }
        })
        row.addView(bawah)
        return row
    }

    private fun GradientDrawableKuota(persen: Int): android.graphics.drawable.GradientDrawable {
        val warna = when {
            persen >= 90 -> intArrayOf(Color.parseColor("#F43F5E"), Color.parseColor("#E11D48"))
            persen >= 70 -> intArrayOf(Color.parseColor("#F59E0B"), Color.parseColor("#EA580C"))
            else -> intArrayOf(Color.parseColor("#0059D6"), Color.parseColor("#1A7EFF"))
        }
        return android.graphics.drawable.GradientDrawable(
            android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT, warna
        ).apply {
            shape = android.graphics.drawable.GradientDrawable.RECTANGLE
            cornerRadius = dp(999f).toFloat()
        }
    }

    private fun openSite(site: Site) {
        site.terakhirDibuka = System.currentTimeMillis()
        SiteStore.save(this, sites)
        startActivity(Intent(this, SiteActivity::class.java).apply {
            putExtra(SiteActivity.EXTRA_ID, site.id)
            putExtra(SiteActivity.EXTRA_NAME, site.name)
            putExtra(SiteActivity.EXTRA_URL, site.url)
        })
    }

    private fun salin(teks: String, pesan: String) {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("konteks", teks))
        Toast.makeText(this, pesan, Toast.LENGTH_LONG).show()
    }

    private fun showSiteActions(site: Site) {
        val pilihan = mutableListOf("Buka akun", "Edit akun")
        pilihan.add(if (site.disematkan) "Lepas sematan" else "Sematkan di atas")
        if (site.konteks.isNotBlank()) {
            pilihan.add("Salin konteks serah-terima")
            pilihan.add("Serahkan konteks ke akun lain")
        }
        pilihan.add("Ekspor cookie akun ini")
        pilihan.add("Impor cookie ke akun ini")
        pilihan.add("Tempel cookie ke akun ini")
        pilihan.add(if (site.persetujuanOtomatis)
            "Matikan persetujuan otomatis" else "Nyalakan persetujuan otomatis")
        pilihan.add("Hapus akun")
        AlertDialog.Builder(this)
            .setTitle(site.name)
            .setItems(pilihan.toTypedArray()) { _, which ->
                when (pilihan[which]) {
                    "Buka akun" -> openSite(site)
                    "Edit akun" -> showSiteSheet(site)
                    "Sematkan di atas", "Lepas sematan" -> {
                        site.disematkan = !site.disematkan
                        SiteStore.save(this, sites); renderList()
                    }
                    "Salin konteks serah-terima" ->
                        salin(site.konteks, "Konteks tersalin, tempel di akun tujuan")
                    "Serahkan konteks ke akun lain" -> serahkanKonteks(site)
                    "Ekspor cookie akun ini" -> {
                        akunCookie = site
                        eksporCookie.launch("cookie-${site.name}.json")
                    }
                    "Impor cookie ke akun ini" -> {
                        akunCookie = site
                        imporCookie.launch(arrayOf("application/json", "text/plain", "*/*"))
                    }
                    "Tempel cookie ke akun ini" -> tempelCookie(site)
                    "Nyalakan persetujuan otomatis", "Matikan persetujuan otomatis" -> {
                        site.persetujuanOtomatis = !site.persetujuanOtomatis
                        SiteStore.save(this, sites); renderList()
                        Toast.makeText(this,
                            if (site.persetujuanOtomatis)
                                "Persetujuan otomatis ${site.name} menyala"
                            else "Persetujuan otomatis ${site.name} mati",
                            Toast.LENGTH_LONG).show()
                    }
                    "Hapus akun" -> confirmDelete(site)
                }
            }
            .show()
    }

    private fun serahkanKonteks(dari: Site) {
        val tujuan = sites.filter { it.id != dari.id }
        if (tujuan.isEmpty()) {
            Toast.makeText(this, "Belum ada akun lain sebagai tujuan", Toast.LENGTH_LONG).show()
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Serahkan konteks ke akun")
            .setItems(tujuan.map { it.name }.toTypedArray()) { _, which ->
                val ke = tujuan[which]
                ke.konteks = dari.konteks
                SiteStore.save(this, sites)
                salin(dari.konteks, "Konteks tersalin, membuka ${ke.name}")
                openSite(ke)
            }
            .show()
    }

    private fun tempelCookie(site: Site) {
        val input = EditText(this).apply {
            hint = "nama=nilai; nama2=nilai2"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            minLines = 4
            gravity = Gravity.TOP or Gravity.START
            setPadding(dp(20f), dp(14f), dp(20f), dp(14f))
        }
        AlertDialog.Builder(this)
            .setTitle("Tempel cookie ke ${site.name}")
            .setMessage("Cookie yang ditempel langsung dipasang ke sesi akun ini.")
            .setView(input)
            .setNegativeButton("Batal", null)
            .setPositiveButton("Pasang") { _, _ ->
                val jumlah = Jaringan.imporCookie(site, input.text.toString())
                Toast.makeText(this, "$jumlah cookie terpasang ke ${site.name}",
                    Toast.LENGTH_LONG).show()
            }
            .show()
    }

    private fun showCadangan() {
        AlertDialog.Builder(this)
            .setTitle("Cadangan akun")
            .setMessage("Cadangan hanya berisi daftar dan pengaturan akun. Sesi login tidak ikut dicadangkan, jadi sesudah impor pengguna login sendiri di tiap akun.")
            .setItems(arrayOf("Simpan cadangan ke berkas", "Impor cadangan dari berkas")) { _, which ->
                if (which == 0) eksporCadangan.launch("cadangan-muse-switcher.json")
                else imporCadangan.launch(arrayOf("application/json", "text/plain", "*/*"))
            }
            .show()
    }

    private fun confirmDelete(site: Site) {
        AlertDialog.Builder(this)
            .setTitle("Hapus akun?")
            .setMessage("\"${site.name}\" akan dihapus dari daftar. Sesi login akun ini ikut terhapus dan tidak bisa dikembalikan.")
            .setNegativeButton("Batal", null)
            .setPositiveButton("Hapus") { _, _ ->
                sites.removeAll { it.id == site.id }
                SiteStore.save(this, sites)
                SiteActivity.clearProfile(this, site.id)
                renderList()
                Toast.makeText(this, "Akun dihapus", Toast.LENGTH_SHORT).show()
            }
            .show()
    }

    private fun showSiteSheet(existing: Site?) {
        val isi = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20f), dp(10f), dp(20f), dp(20f))
        }
        val sheet = ScrollView(this).apply {
            background = android.graphics.drawable.GradientDrawable().apply {
                shape = android.graphics.drawable.GradientDrawable.RECTANGLE
                cornerRadii = floatArrayOf(
                    dp(24f).toFloat(), dp(24f).toFloat(), dp(24f).toFloat(), dp(24f).toFloat(),
                    0f, 0f, 0f, 0f
                )
                setColor(Design.PANEL_BG)
                setStroke(dp(1f), Design.GLASS_BORDER)
            }
            addView(isi)
        }
        val grabber = View(this).apply {
            background = Design.pill(this@MainActivity, Color.argb(115, 148, 163, 184))
        }
        val grabberParams = LinearLayout.LayoutParams(dp(38f), dp(4f))
        grabberParams.gravity = Gravity.CENTER_HORIZONTAL
        grabberParams.bottomMargin = dp(16f)
        isi.addView(grabber, grabberParams)

        isi.addView(Design.text(
            this, if (existing == null) "Tambah Akun" else "Edit Akun",
            17f, Design.TEXT_MAIN, Typeface.BOLD
        ))
        isi.addView(Design.text(
            this, "Akun ini punya sesi login sendiri yang terpisah dari akun lain. Alamat boleh diganti untuk situs terisolasi kustom.",
            13f, Design.TEXT_SUB
        ).apply { setPadding(0, dp(4f), 0, dp(14f)) })

        var bulkMode = false
        lateinit var satuanBtn: TextView
        lateinit var bulkBtn: TextView
        var bulkBox: LinearLayout? = null
        var previewText: TextView? = null
        var nameInputRef: EditText? = null
        var countInputRef: EditText? = null
        fun refreshMode() {
            satuanBtn.background = Design.pill(this@MainActivity,
                if (bulkMode) Color.TRANSPARENT else Design.PRIMARY)
            satuanBtn.setTextColor(if (bulkMode) Design.TEXT_SUB else Color.WHITE)
            bulkBtn.background = Design.pill(this@MainActivity,
                if (bulkMode) Design.PRIMARY else Color.TRANSPARENT)
            bulkBtn.setTextColor(if (bulkMode) Color.WHITE else Design.TEXT_SUB)
            bulkBox?.visibility = if (bulkMode) View.VISIBLE else View.GONE
        }
        fun refreshPreview() {
            val preview = previewText ?: return
            val base = (nameInputRef?.text?.toString()?.trim() ?: "").ifEmpty { "Muse" }
            val count = countInputRef?.text?.toString()?.toIntOrNull() ?: 0
            val start = SiteStore.nextBulkStart(sites, base)
            preview.text = if (count in 1..100)
                "Akan dibuat $count akun: $base $start sampai $base ${start + count - 1}, masing-masing sesi loginnya terpisah."
            else "Jumlah akun 1 sampai 100."
        }
        if (existing == null) {
            val seg = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                background = Design.pill(this@MainActivity, Design.ITEM_BG, Design.INNER_BORDER)
                setPadding(dp(4f), dp(4f), dp(4f), dp(4f))
            }
            satuanBtn = Design.centerText(this, "Satuan", 13f, Color.WHITE, Typeface.BOLD).apply {
                setPadding(0, dp(9f), 0, dp(9f))
                isClickable = true
                setOnClickListener { bulkMode = false; refreshMode() }
            }
            bulkBtn = Design.centerText(this, "Bulk Banyak Akun", 13f, Design.TEXT_SUB, Typeface.BOLD).apply {
                setPadding(0, dp(9f), 0, dp(9f))
                isClickable = true
                setOnClickListener { bulkMode = true; refreshMode(); refreshPreview() }
            }
            seg.addView(satuanBtn, LinearLayout.LayoutParams(0, -2, 1f))
            seg.addView(bulkBtn, LinearLayout.LayoutParams(0, -2, 1f))
            val segParams = LinearLayout.LayoutParams(-1, -2)
            segParams.bottomMargin = dp(14f)
            isi.addView(seg, segParams)
        }

        fun field(
            label: String, hint: String, value: String, inputType: Int,
            parent: LinearLayout = isi, banyakBaris: Boolean = false
        ): EditText {
            parent.addView(Design.text(this, label, 12.5f, Design.TEXT_SUB, Typeface.BOLD).apply {
                setPadding(0, 0, 0, dp(6f))
            })
            val input = EditText(this).apply {
                this.hint = hint
                setText(value)
                setTextColor(Design.TEXT_MAIN)
                setHintTextColor(Design.TEXT_MUTED)
                textSize = 14f
                this.inputType = inputType
                background = Design.rounded(this@MainActivity, Design.PANEL_BG, 10f, Design.BORDER)
                setPadding(dp(14f), dp(12f), dp(14f), dp(12f))
                isSingleLine = !banyakBaris
                if (banyakBaris) {
                    minLines = 3
                    gravity = Gravity.TOP or Gravity.START
                }
            }
            val p = LinearLayout.LayoutParams(-1, -2)
            p.bottomMargin = dp(14f)
            parent.addView(input, p)
            return input
        }

        val teksBiasa = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
        val teksMentah = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        val nameInput = field("Nama akun", "Mis. Muse Utama", existing?.name ?: "", teksBiasa)
        val urlInput = field(
            "Alamat (kosongkan untuk Muse)", "https://muse.ai/",
            if (existing == null) "" else existing.url,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        )
        val proxyInput = field(
            "Proksi akun ini (boleh kosong)", "Mis. 127.0.0.1:8080 atau socks5://host:1080",
            existing?.proxy ?: "", teksMentah
        )
        val zonaInput = field(
            "Zona waktu akun ini (boleh kosong)", "Mis. Asia/Jakarta atau Asia/Tokyo",
            existing?.zonaWaktu ?: "", teksMentah
        )
        val kuotaInput = field(
            "Catatan kuota (diisi manual)", "Mis. sisa 60%, reset Senin",
            existing?.catatanKuota ?: "", teksBiasa
        )
        val konteksInput = field(
            "Konteks serah-terima", "Ringkasan tugas untuk diteruskan ke akun lain",
            existing?.konteks ?: "",
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE,
            banyakBaris = true
        )

        val saklarPersetujuan = android.widget.Switch(this).apply {
            text = "Persetujuan otomatis akun ini"
            textSize = 13.5f
            setTextColor(Design.TEXT_MAIN)
            isChecked = existing?.persetujuanOtomatis ?: false
            val p = LinearLayout.LayoutParams(-1, -2)
            p.bottomMargin = dp(14f)
            layoutParams = p
        }
        isi.addView(saklarPersetujuan)
        isi.addView(Design.text(this,
            "Bila menyala, permintaan persetujuan di akun ini disetujui sendiri tanpa ditanya. Bawaan mati.",
            12f, Design.TEXT_SUB).apply { setPadding(0, 0, 0, dp(14f)) })

        nameInputRef = nameInput
        val bulkContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        bulkBox = bulkContainer
        val countInput = field("Jumlah akun", "Mis. 10", "10", InputType.TYPE_CLASS_NUMBER, bulkContainer)
        countInputRef = countInput
        val preview = Design.text(this, "", 12.5f, Design.TEXT_SUB).apply {
            setPadding(0, 0, 0, dp(14f))
        }
        previewText = preview
        bulkContainer.addView(preview)
        bulkContainer.visibility = View.GONE
        isi.addView(bulkContainer)
        val watcher = object : android.text.TextWatcher {
            override fun afterTextChanged(t: android.text.Editable?) = refreshPreview()
            override fun beforeTextChanged(t: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(t: CharSequence?, a: Int, b: Int, c: Int) {}
        }
        nameInput.addTextChangedListener(watcher)
        countInput.addTextChangedListener(watcher)
        if (existing == null) refreshMode()

        val buttons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
        }
        val dialog = AlertDialog.Builder(this).setView(sheet).create()
        val cancelBtn = Design.centerText(this, "Batal", 13.5f, Design.TEXT_MAIN, Typeface.BOLD).apply {
            background = Design.pill(this@MainActivity, Design.ITEM_BG, Design.INNER_BORDER)
            setPadding(dp(22f), dp(11f), dp(22f), dp(11f))
            isClickable = true
            setOnClickListener { dialog.dismiss() }
        }
        val saveBtn = Design.centerText(this, "Simpan", 13.5f, Color.WHITE, Typeface.BOLD).apply {
            background = Design.primaryButton(this@MainActivity)
            setPadding(dp(26f), dp(11f), dp(26f), dp(11f))
            isClickable = true
            setOnClickListener {
                val name = nameInput.text.toString().trim()
                val urlMentah = urlInput.text.toString().trim()
                val url = if (urlMentah.isEmpty()) SiteStore.URL_MUSE
                    else SiteStore.normalizeUrl(urlMentah)
                if (name.isEmpty() || SiteStore.hostOf(url).isBlank()) {
                    Toast.makeText(this@MainActivity, "Nama akun wajib diisi", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                val proxy = proxyInput.text.toString().trim()
                val zona = zonaInput.text.toString().trim()
                val kuota = kuotaInput.text.toString().trim()
                val konteks = konteksInput.text.toString().trim()
                if (existing == null && bulkMode) {
                    val count = countInputRef?.text?.toString()?.toIntOrNull() ?: 0
                    if (count !in 1..100) {
                        Toast.makeText(this@MainActivity, "Jumlah akun 1 sampai 100", Toast.LENGTH_SHORT).show()
                        return@setOnClickListener
                    }
                    val start = SiteStore.nextBulkStart(sites, name)
                    for (i in 0 until count) {
                        sites.add(Site(SiteStore.newId(), "$name ${start + i}", url, proxy, zona, kuota, konteks,
                            persetujuanOtomatis = saklarPersetujuan.isChecked))
                    }
                    Toast.makeText(this@MainActivity, "$count akun dibuat", Toast.LENGTH_SHORT).show()
                } else if (existing == null) {
                    sites.add(Site(SiteStore.newId(), name, url, proxy, zona, kuota, konteks,
                        persetujuanOtomatis = saklarPersetujuan.isChecked))
                } else {
                    existing.name = name
                    existing.url = url
                    existing.proxy = proxy
                    existing.zonaWaktu = zona
                    existing.catatanKuota = kuota
                    existing.konteks = konteks
                    existing.persetujuanOtomatis = saklarPersetujuan.isChecked
                }
                SiteStore.save(this@MainActivity, sites)
                renderList()
                dialog.dismiss()
            }
        }
        buttons.addView(cancelBtn)
        val saveParams = LinearLayout.LayoutParams(-2, -2)
        saveParams.leftMargin = dp(10f)
        buttons.addView(saveBtn, saveParams)
        isi.addView(buttons)

        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setGravity(Gravity.BOTTOM)
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }
        dialog.show()
        dialog.window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    }
}
