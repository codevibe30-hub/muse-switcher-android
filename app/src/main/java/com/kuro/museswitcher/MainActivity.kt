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
import android.widget.ImageView
import android.widget.ProgressBar
import androidx.activity.OnBackPressedCallback
import androidx.webkit.WebViewFeature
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
    private lateinit var webBox: FrameLayout
    private lateinit var judulAkun: TextView
    private lateinit var subAkun: TextView
    private lateinit var progress: ProgressBar
    private var sites: MutableList<Site> = mutableListOf()
    private var terpilihId: String? = null
    private var akunWeb: AkunWebView? = null

    private val filePicker = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val cb = akunWeb?.fileCallback ?: return@registerForActivityResult
        akunWeb?.fileCallback = null
        val data = result.data
        if (result.resultCode != RESULT_OK || data == null) {
            cb.onReceiveValue(null)
            return@registerForActivityResult
        }
        val uris = mutableListOf<android.net.Uri>()
        data.clipData?.let { clip ->
            for (i in 0 until clip.itemCount) clip.getItemAt(i).uri?.let { uris.add(it) }
        }
        if (uris.isEmpty()) data.data?.let { uris.add(it) }
        cb.onReceiveValue(if (uris.isEmpty()) null else uris.toTypedArray())
    }

    private val runtimePerms = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { granted ->
        val req = akunWeb?.pendingPermission ?: return@registerForActivityResult
        akunWeb?.pendingPermission = null
        val allowed = req.resources.filter { res ->
            when (res) {
                android.webkit.PermissionRequest.RESOURCE_VIDEO_CAPTURE ->
                    granted[android.Manifest.permission.CAMERA] == true ||
                        checkSelfPermission(android.Manifest.permission.CAMERA) ==
                        android.content.pm.PackageManager.PERMISSION_GRANTED
                android.webkit.PermissionRequest.RESOURCE_AUDIO_CAPTURE ->
                    granted[android.Manifest.permission.RECORD_AUDIO] == true ||
                        checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) ==
                        android.content.pm.PackageManager.PERMISSION_GRANTED
                else -> true
            }
        }
        if (allowed.isEmpty()) req.deny() else req.grant(allowed.toTypedArray())
    }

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
        terpilihId = getSharedPreferences("muse_switcher_ui", Context.MODE_PRIVATE)
            .getString("akun_terpilih", null)
        setContentView(buildUi())
        renderList()
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                val wv = akunWeb?.webView
                if (wv != null && wv.canGoBack()) wv.goBack() else finish()
            }
        })
    }

    override fun onResume() {
        super.onResume()
        sites = SiteStore.load(this)
        renderList()
        akunWeb?.lanjut()
    }

    override fun onPause() {
        super.onPause()
        akunWeb?.jeda()
    }

    override fun onDestroy() {
        akunWeb?.hancurkan()
        akunWeb = null
        super.onDestroy()
    }

    /**
     * Dashboard v1.2.0: sidebar kecil di kiri (logo, nama, usage tiap akun),
     * isi utama langsung webview akun terpilih. Bukan daftar kartu.
     */
    private fun buildUi(): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(Design.PANEL_BG)
        }

        // ---------- Sidebar ----------
        val sidebar = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Design.SIDEBAR_BG)
            setPadding(dp(8f), dp(12f), dp(8f), dp(10f))
        }
        val logo = ImageView(this).apply {
            setImageResource(R.mipmap.ic_launcher)
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = Design.rounded(this@MainActivity, Color.WHITE, 10f)
            clipToOutline = true
            contentDescription = "Muse Switcher"
        }
        val logoParams = LinearLayout.LayoutParams(dp(40f), dp(40f))
        logoParams.gravity = Gravity.CENTER_HORIZONTAL
        sidebar.addView(logo, logoParams)
        sidebar.addView(Design.centerText(this, "Switcher", 10.5f, Design.SIDEBAR_MUTED, Typeface.BOLD)
            .apply { setPadding(0, dp(5f), 0, dp(10f)) })
        sidebar.addView(View(this).apply { setBackgroundColor(Design.SIDEBAR_LINE) },
            LinearLayout.LayoutParams(-1, dp(1f)))

        val scrollAkun = ScrollView(this).apply { isFillViewport = false }
        listBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(8f), 0, dp(8f))
        }
        scrollAkun.addView(listBox)
        sidebar.addView(scrollAkun, LinearLayout.LayoutParams(-1, 0, 1f))

        sidebar.addView(View(this).apply { setBackgroundColor(Design.SIDEBAR_LINE) },
            LinearLayout.LayoutParams(-1, dp(1f)))
        fun menuSidebar(teks: String, aksi: () -> Unit) {
            sidebar.addView(Design.centerText(this, teks, 11f, Design.SIDEBAR_MUTED, Typeface.BOLD).apply {
                setPadding(dp(2f), dp(9f), dp(2f), dp(9f))
                isClickable = true
                setOnClickListener { aksi() }
            }, LinearLayout.LayoutParams(-1, -2))
        }
        menuSidebar("+ Akun") { showSiteSheet(null) }
        menuSidebar("Cari") { cariAkun() }
        menuSidebar("Grup") { startActivity(Intent(this, GrupActivity::class.java)) }
        menuSidebar("Skill") { startActivity(Intent(this, SkillActivity::class.java)) }
        menuSidebar("Cadangan") { showCadangan() }
        menuSidebar("Atur") { startActivity(Intent(this, PengaturanActivity::class.java)) }
        sidebar.addView(Design.centerText(this, "v1.2.0", 9.5f, Design.SIDEBAR_MUTED)
            .apply { setPadding(0, dp(6f), 0, 0) })
        root.addView(sidebar, LinearLayout.LayoutParams(dp(84f), -1))

        // ---------- Isi utama: webview akun terpilih ----------
        val utama = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Design.PANEL_BG)
        }
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14f), dp(10f), dp(10f), dp(10f))
        }
        val teksBar = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        judulAkun = Design.text(this, "Muse Switcher", 15f, Design.TEXT_MAIN, Typeface.BOLD).apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        subAkun = Design.text(this, "Pilih akun di sidebar", 11.5f, Design.TEXT_MUTED).apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(0, dp(2f), 0, 0)
        }
        teksBar.addView(judulAkun)
        teksBar.addView(subAkun)
        bar.addView(teksBar, LinearLayout.LayoutParams(0, -2, 1f))
        fun tombolBar(teks: String, aksi: () -> Unit) {
            bar.addView(Design.centerText(this, teks, 12.5f, Design.TEXT_SUB, Typeface.BOLD).apply {
                background = Design.pill(this@MainActivity, Design.PANEL_SUBTLE, Design.BORDER)
                setPadding(dp(11f), dp(8f), dp(11f), dp(8f))
                isClickable = true
                setOnClickListener { aksi() }
                val p = LinearLayout.LayoutParams(-2, -2)
                p.leftMargin = dp(6f)
                layoutParams = p
            })
        }
        tombolBar("Skill") { akunWeb?.sisipkanSkill() }
        tombolBar("Muat Ulang") { akunWeb?.webView?.reload() }
        tombolBar("Atur Akun") {
            akunTerpilih()?.let { showSiteActions(it) }
                ?: Toast.makeText(this, "Belum ada akun terpilih", Toast.LENGTH_SHORT).show()
        }
        utama.addView(bar)
        utama.addView(View(this).apply { setBackgroundColor(Design.BORDER) },
            LinearLayout.LayoutParams(-1, dp(1f)))

        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progressDrawable = android.graphics.drawable.LayerDrawable(arrayOf(
                android.graphics.drawable.ColorDrawable(Color.TRANSPARENT),
                android.graphics.drawable.ClipDrawable(
                    android.graphics.drawable.ColorDrawable(Design.PRIMARY),
                    Gravity.START, android.graphics.drawable.ClipDrawable.HORIZONTAL
                )
            )).apply { setId(0, android.R.id.background); setId(1, android.R.id.progress) }
            visibility = View.GONE
        }
        utama.addView(progress, LinearLayout.LayoutParams(-1, dp(3f)))

        webBox = FrameLayout(this)
        emptyBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(28f), dp(28f), dp(28f), dp(28f))
            val logoBesar = ImageView(this@MainActivity).apply {
                setImageResource(R.mipmap.ic_launcher)
                scaleType = ImageView.ScaleType.CENTER_CROP
                background = Design.rounded(this@MainActivity, Design.PANEL_SUBTLE, 16f, Design.BORDER)
                clipToOutline = true
            }
            addView(logoBesar, LinearLayout.LayoutParams(dp(64f), dp(64f)))
            addView(Design.centerText(this@MainActivity, "Belum ada akun", 16f, Design.TEXT_MAIN, Typeface.BOLD)
                .apply { setPadding(0, dp(16f), 0, 0) })
            addView(Design.centerText(
                this@MainActivity,
                "Tambah akun Muse pertama. Login dilakukan sendiri di dalam akun itu, sesinya terpisah dari akun lain.",
                13f, Design.TEXT_SUB
            ).apply { setPadding(0, dp(6f), 0, dp(18f)) })
            addView(Design.centerText(this@MainActivity, "+ Tambah Akun", 13.5f, Color.WHITE, Typeface.BOLD).apply {
                background = Design.primaryButton(this@MainActivity)
                setPadding(dp(20f), dp(12f), dp(20f), dp(12f))
                isClickable = true
                setOnClickListener { showSiteSheet(null) }
            })
        }
        webBox.addView(emptyBox, FrameLayout.LayoutParams(-1, -1))
        utama.addView(webBox, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(utama, LinearLayout.LayoutParams(0, -1, 1f))

        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            root.setPadding(0, bars.top, 0, bars.bottom)
            insets
        }
        return root
    }

    private fun dp(v: Float): Int = Design.dp(this, v)

    private fun urut(): List<Site> = sites
        .sortedWith(compareByDescending<Site> { it.disematkan }.thenByDescending { it.terakhirDibuka })

    private fun akunTerpilih(): Site? =
        sites.firstOrNull { it.id == terpilihId } ?: urut().firstOrNull()

    private fun persenKuota(site: Site): Int? {
        val teks = site.kuotaOtomatis.ifBlank { site.catatanKuota }
        return Regex("(\\d{1,3})\\s*%").find(teks)
            ?.groupValues?.get(1)?.toIntOrNull()?.coerceIn(0, 100)
    }

    private fun teksUsage(site: Site): String {
        val persen = persenKuota(site)
        if (persen != null) return "$persen% terpakai"
        val teks = site.kuotaOtomatis.ifBlank { site.catatanKuota }
        return teks.ifBlank { "usage belum terbaca" }
    }

    /** Segarkan sidebar + bar atas; webview hanya diganti bila akun berubah. */
    private fun renderList() {
        if (!::listBox.isInitialized) return
        val terpilih = akunTerpilih()
        terpilihId = terpilih?.id
        listBox.removeAllViews()
        for (site in urut()) listBox.addView(itemSidebar(site, site.id == terpilihId))
        emptyBox.visibility = if (terpilih == null) View.VISIBLE else View.GONE
        if (terpilih == null) {
            judulAkun.text = "Muse Switcher"
            subAkun.text = "Belum ada akun"
            if (akunWeb != null) { akunWeb?.hancurkan(); akunWeb = null }
            return
        }
        judulAkun.text = terpilih.name
        subAkun.text = SiteStore.hostOf(terpilih.url) + " · " + teksUsage(terpilih) +
            if (terpilih.persetujuanOtomatis) " · persetujuan otomatis" else ""
        if (akunWeb?.akun?.id != terpilih.id) pasangWebview(terpilih)
    }

    private fun pasangWebview(site: Site) {
        akunWeb?.hancurkan()
        akunWeb = null
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
            AlertDialog.Builder(this)
                .setTitle("Tidak didukung")
                .setMessage("WebView di perangkat ini tidak mendukung profil terpisah, jadi sesi akun tidak bisa diisolasi. Perbarui Android System WebView lalu coba lagi.")
                .setPositiveButton("Mengerti", null)
                .show()
            return
        }
        val web = AkunWebView(
            this, site,
            onProgress = { p ->
                progress.progress = p
                progress.visibility = if (p in 1..99) View.VISIBLE else View.GONE
            },
            mintaBerkas = { intent -> filePicker.launch(intent) },
            mintaIzin = { izin -> runtimePerms.launch(izin) }
        )
        akunWeb = web
        webBox.addView(web, FrameLayout.LayoutParams(-1, -1))
        web.mulai()
    }

    /** Item sidebar kecil: logo, nama, usage. Ketuk = ganti akun, tahan = menu. */
    private fun itemSidebar(site: Site, aktif: Boolean): View {
        val item = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = if (aktif)
                Design.rounded(this@MainActivity, Design.SIDEBAR_ITEM, 12f, Design.SIDEBAR_LINE)
            else null
            setPadding(dp(4f), dp(9f), dp(4f), dp(9f))
            isClickable = true
            setOnClickListener { openSite(site) }
            setOnLongClickListener { showSiteActions(site); true }
            val p = LinearLayout.LayoutParams(-1, -2)
            p.bottomMargin = dp(4f)
            layoutParams = p
        }
        val logoWrap = FrameLayout(this)
        if (SiteStore.hostOf(site.url).contains("muse.ai")) {
            val img = ImageView(this).apply {
                setImageResource(R.mipmap.ic_launcher)
                scaleType = ImageView.ScaleType.CENTER_CROP
                background = Design.rounded(this@MainActivity, Color.WHITE, 10f)
                clipToOutline = true
                alpha = if (aktif) 1f else 0.75f
            }
            logoWrap.addView(img, FrameLayout.LayoutParams(dp(38f), dp(38f)))
        } else {
            val huruf = Design.centerText(this,
                site.name.trim().firstOrNull()?.uppercase() ?: "?",
                15f, Color.WHITE, Typeface.BOLD).apply {
                background = Design.rounded(this@MainActivity, Design.PRIMARY, 10f)
            }
            logoWrap.addView(huruf, FrameLayout.LayoutParams(dp(38f), dp(38f)))
        }
        if (site.disematkan) {
            val titik = View(this).apply {
                background = Design.lingkaran(Design.PRIMARY, Design.SIDEBAR_BG)
            }
            logoWrap.addView(titik,
                FrameLayout.LayoutParams(dp(10f), dp(10f), Gravity.TOP or Gravity.END))
        }
        item.addView(logoWrap, LinearLayout.LayoutParams(dp(38f), dp(38f)))
        item.addView(Design.centerText(this, site.name, 10.5f,
            if (aktif) Design.SIDEBAR_TEXT else Design.SIDEBAR_MUTED,
            if (aktif) Typeface.BOLD else Typeface.NORMAL).apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(dp(2f), dp(5f), dp(2f), 0)
        }, LinearLayout.LayoutParams(-1, -2))
        val persen = persenKuota(site)
        item.addView(Design.centerText(this,
            if (persen != null) "$persen%" else "—",
            9.5f, Design.SIDEBAR_MUTED).apply {
            setPadding(0, dp(2f), 0, 0)
        })
        // Bar usage tipis, warna solid menurut tingkat pemakaian.
        val rel = FrameLayout(this).apply {
            background = Design.rounded(this@MainActivity, Design.SIDEBAR_LINE, 999f)
            val p = LinearLayout.LayoutParams(dp(44f), dp(3f))
            p.topMargin = dp(4f)
            layoutParams = p
        }
        if (persen != null && persen > 0) {
            val warna = when {
                persen >= 90 -> Design.DANGER
                persen >= 70 -> Design.WARN
                else -> Design.PRIMARY
            }
            val isi = View(this).apply {
                background = Design.rounded(this@MainActivity, warna, 999f)
            }
            rel.addView(isi, FrameLayout.LayoutParams(dp(44f) * persen / 100, -1))
        }
        item.addView(rel)
        return item
    }

    private fun cariAkun() {
        if (sites.isEmpty()) {
            Toast.makeText(this, "Belum ada akun", Toast.LENGTH_SHORT).show()
            return
        }
        val input = EditText(this).apply {
            hint = "Nama akun"
            isSingleLine = true
            setPadding(dp(20f), dp(14f), dp(20f), dp(14f))
        }
        val daftar = urut()
        AlertDialog.Builder(this)
            .setTitle("Cari akun")
            .setView(input)
            .setItems(daftar.map { it.name + " · " + teksUsage(it) }.toTypedArray()) { _, which ->
                openSite(daftar[which])
            }
            .setPositiveButton("Cari") { _, _ ->
                val kata = input.text.toString().trim().lowercase()
                val ketemu = daftar.firstOrNull { it.name.lowercase().contains(kata) }
                if (ketemu != null) openSite(ketemu)
                else Toast.makeText(this, "Akun tidak ketemu", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    /** Ganti akun terpilih; dashboard langsung menampilkan webview-nya. */
    private fun openSite(site: Site) {
        site.terakhirDibuka = System.currentTimeMillis()
        terpilihId = site.id
        getSharedPreferences("muse_switcher_ui", Context.MODE_PRIVATE).edit()
            .putString("akun_terpilih", site.id).apply()
        SiteStore.save(this, sites)
        renderList()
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
