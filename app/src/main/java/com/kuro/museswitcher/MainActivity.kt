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
    private lateinit var barisIkonAkun: LinearLayout
    private lateinit var progress: ProgressBar
    private var sites: MutableList<Site> = mutableListOf()
    private var terpilihId: String? = null
    private var akunWeb: AkunWebView? = null

    // Cache webview akun tetap hidup (v1.3.6): pindah akun menampilkan
    // halaman terakhir seketika, tanpa hancur + load ulang dari nol.
    // Maks 6 akun terakhir; yang paling lama tidak dibuka dihancurkan.
    private val cacheWeb = LinkedHashMap<String, AkunWebView>(16, 0.75f, true)
    private val penanganUi = android.os.Handler(android.os.Looper.getMainLooper())
    private var overlaySnapshot: ImageView? = null

    // Akun yang sudah hibernasi: tidak di-preload lagi sampai dibuka
    // sendiri oleh pengguna.
    private val akunHibernasi = mutableSetOf<String>()

    /** Tiap menit: akun cache yang tidak dibuka 30 menit hibernasi.
     *  Akun yang sedang terbuka tidak pernah dihentikan. */
    private val pemeriksaHibernasi = object : Runnable {
        override fun run() {
            val sekarang = System.currentTimeMillis()
            for ((id, web) in cacheWeb.entries.toList()) {
                if (web !== akunWeb && sekarang - web.terakhirAktif > 30 * 60_000L) {
                    cacheWeb.remove(id)
                    akunHibernasi.add(id)
                    web.hibernasi()
                }
            }
            penanganUi.postDelayed(this, 60_000)
        }
    }

    // Mode sidebar (v1.3.2): "penuh" (86dp, logo+nama+usage),
    // "mini" (rail ikon saja 56dp), "sembunyi" (webview full +
    // tombol melayang di tepi kiri). Pilihan terakhir diingat.
    private var modeSidebar: String = "penuh"
    private var modeTerakhirTerlihat: String = "penuh"
    private lateinit var sidebarView: LinearLayout
    private lateinit var utamaView: LinearLayout
    private lateinit var tombolTampil: TextView
    private lateinit var teksSwitcher: TextView
    private lateinit var teksVersi: TextView
    private lateinit var barisToggle: LinearLayout
    private lateinit var tombolKecilkan: TextView
    private lateinit var tombolPerluas: TextView
    private lateinit var tombolSembunyikan: TextView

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
            val isi = org.json.JSONObject(SiteStore.toJson(sites))
                .put("avatar", AvatarStore.untukCadangan(this, sites))
            contentResolver.openOutputStream(uri)?.use { out ->
                out.write(isi.toString(2).toByteArray(Charsets.UTF_8))
            }
            Toast.makeText(this, "Cadangan tersimpan (tanpa sesi login)", Toast.LENGTH_LONG).show()
        }.onFailure {
            Toast.makeText(this, "Cadangan gagal disimpan", Toast.LENGTH_LONG).show()
        }
    }

    private var akunAvatar: Site? = null

    /** Pilih gambar avatar manual dari galeri untuk satu akun. */
    private val pilihAvatar = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        // Id akun juga disimpan persisten: bila activity dibuat ulang
        // selama pemilih galeri terbuka, pilihan tidak hilang diam-diam.
        val prefs = getSharedPreferences("muse_switcher_ui", Context.MODE_PRIVATE)
        val akun = akunAvatar
            ?: sites.firstOrNull { it.id == prefs.getString("akun_avatar_id", null) }
        akunAvatar = null
        prefs.edit().remove("akun_avatar_id").apply()
        if (uri == null) return@registerForActivityResult
        if (akun == null) {
            Toast.makeText(this, "Akun avatar tidak ketemu, coba lagi dari menu akun",
                Toast.LENGTH_LONG).show()
            return@registerForActivityResult
        }
        if (AvatarStore.simpanManual(this, akun.id, uri)) {
            renderList()
            Toast.makeText(this, "Avatar ${akun.name} diganti", Toast.LENGTH_LONG).show()
        } else {
            Toast.makeText(this, "Gambar avatar tidak terbaca", Toast.LENGTH_LONG).show()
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
            val petaAvatar = runCatching {
                org.json.JSONObject(raw).optJSONObject("avatar")
            }.getOrNull()
            for (s in masuk) {
                val salinan = s.copy(id = SiteStore.newId())
                sites.add(salinan)
                AvatarStore.pulihkan(this, salinan.id, petaAvatar?.optJSONObject(s.id))
            }
            SiteStore.save(this, sites)
            renderList()
            Toast.makeText(this, "${masuk.size} akun terimpor, silakan login di tiap akun", Toast.LENGTH_LONG).show()
        }.onFailure {
            Toast.makeText(this, "Berkas cadangan tidak terbaca", Toast.LENGTH_LONG).show()
        }
    }

    /** Menu dari halaman Pengaturan yang aksinya hidup di dashboard. */
    private val bukaPengaturan = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { hasil ->
        when (hasil.data?.getStringExtra("aksi")) {
            "tambah_akun" -> showSiteSheet(null)
            "smart" -> smartSwitch()
            "cari" -> cariAkun()
            "cadangan" -> showCadangan()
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
        terpilihId = intent?.getStringExtra("akun_id")
            ?: getSharedPreferences("muse_switcher_ui", Context.MODE_PRIVATE)
                .getString("akun_terpilih", null)
        val prefsUi = getSharedPreferences("muse_switcher_ui", Context.MODE_PRIVATE)
        modeSidebar = prefsUi.getString("sidebar_mode", "penuh")
            ?.takeIf { it in setOf("penuh", "mini", "sembunyi") } ?: "penuh"
        modeTerakhirTerlihat = prefsUi.getString("sidebar_mode_terlihat", "penuh")
            ?.takeIf { it in setOf("penuh", "mini") } ?: "penuh"
        setContentView(buildUi())
        renderList()
        penanganUi.postDelayed(pemeriksaHibernasi, 60_000)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                val wv = akunWeb?.webView
                if (wv != null && wv.canGoBack()) wv.goBack() else finish()
            }
        })
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intent.getStringExtra("akun_id")?.let { id ->
            sites.firstOrNull { it.id == id }?.let { openSite(it) }
        }
    }

    override fun onResume() {
        super.onResume()
        sites = SiteStore.load(this)
        renderList()
        akunWeb?.lanjut()
    }

    override fun onPause() {
        super.onPause()
        // Semua akun cache dijeda (jeda() sendiri menghormati
        // keep-alive/pantau latar); aktif juga menyimpan snapshot.
        for (web in cacheWeb.values) web.jeda()
        if (cacheWeb.isEmpty()) akunWeb?.jeda()
    }

    override fun onDestroy() {
        penanganUi.removeCallbacksAndMessages(null)
        for (web in cacheWeb.values) web.hancurkan()
        cacheWeb.clear()
        akunWeb = null
        super.onDestroy()
    }

    /**
     * Dashboard v1.3.0 — gaya 2+3 pilihan Baginda Raja: Diehao Liquid
     * Glass terang + palet desktop ivory/kobalt. Sidebar kecil kaca
     * melayang di kiri (logo bawaan repo, nama, usage tiap akun), isi
     * utama langsung webview akun terpilih dalam bingkai kaca membulat.
     */
    private fun buildUi(): View {
        // Bingkai luar menampung tombol melayang penampil sidebar
        // saat sidebar disembunyikan.
        val bingkai = FrameLayout(this).apply {
            background = Design.backgroundGradient()
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(10f), dp(10f), dp(10f), dp(10f))
        }
        bingkai.addView(root, FrameLayout.LayoutParams(-1, -1))

        // ---------- Sidebar kaca melayang ----------
        val sidebar = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = Design.glassCard(this@MainActivity, 28f)
            elevation = dp(6f).toFloat()
            setPadding(dp(8f), dp(14f), dp(8f), dp(12f))
        }
        val logo = ImageView(this).apply {
            setImageResource(R.mipmap.ic_launcher)
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = Design.rounded(this@MainActivity, Color.WHITE, 13f, Design.GLASS_EDGE)
            clipToOutline = true
            elevation = dp(3f).toFloat()
            contentDescription = "Muse Switcher"
        }
        val logoParams = LinearLayout.LayoutParams(dp(42f), dp(42f))
        logoParams.gravity = Gravity.CENTER_HORIZONTAL
        sidebar.addView(logo, logoParams)
        teksSwitcher = Design.centerText(this, "Switcher", 10.5f, Design.TEXT_SUB, Typeface.BOLD)
            .apply { setPadding(0, dp(6f), 0, dp(8f)) }
        sidebar.addView(teksSwitcher)
        // Toggle mode sidebar: kecilkan jadi rail ikon / perluas lagi /
        // sembunyikan total (webview full). Yang tampil menyesuaikan mode.
        fun tombolToggle(teks: String, deskripsi: String, aksi: () -> Unit): TextView =
            Design.centerText(this, teks, 15f, Design.PRIMARY, Typeface.BOLD).apply {
                background = Design.pill(this@MainActivity, Design.GLASS_FILL_SOFT)
                setPadding(dp(4f), dp(5f), dp(4f), dp(5f))
                isClickable = true
                contentDescription = deskripsi
                setOnClickListener { aksi() }
            }
        tombolKecilkan = tombolToggle("‹", "Kecilkan sidebar jadi ikon saja") {
            setModeSidebar("mini")
        }
        tombolPerluas = tombolToggle("›", "Perluas sidebar") {
            setModeSidebar("penuh")
        }
        tombolSembunyikan = tombolToggle("«", "Sembunyikan sidebar") {
            setModeSidebar("sembunyi")
            Toast.makeText(this,
                "Sidebar disembunyikan. Ketuk tombol › di tepi kiri untuk menampilkan lagi.",
                Toast.LENGTH_LONG).show()
        }
        barisToggle = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            val p = LinearLayout.LayoutParams(-1, -2)
            p.bottomMargin = dp(10f)
            layoutParams = p
        }
        sidebar.addView(barisToggle)
        sidebar.addView(View(this).apply { setBackgroundColor(Design.SIDEBAR_LINE) },
            LinearLayout.LayoutParams(-1, dp(1f)))

        val scrollAkun = ScrollView(this).apply {
            isFillViewport = false
            isVerticalScrollBarEnabled = false
        }
        listBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(8f), 0, dp(8f))
        }
        scrollAkun.addView(listBox)
        sidebar.addView(scrollAkun, LinearLayout.LayoutParams(-1, 0, 1f))

        sidebar.addView(View(this).apply { setBackgroundColor(Design.SIDEBAR_LINE) },
            LinearLayout.LayoutParams(-1, dp(1f)))
        fun menuSidebar(teks: String, primer: Boolean = false, aksi: () -> Unit) {
            sidebar.addView(Design.centerText(this, teks, 11f,
                if (primer) Color.WHITE else Design.TEXT_SUB, Typeface.BOLD).apply {
                background = if (primer) Design.primaryButton(this@MainActivity)
                    else Design.pill(this@MainActivity, Design.GLASS_FILL_SOFT)
                setPadding(dp(2f), dp(11f), dp(2f), dp(11f))
                isClickable = true
                setOnClickListener { aksi() }
                val p = LinearLayout.LayoutParams(-1, -2)
                p.topMargin = dp(10f)
                layoutParams = p
            })
        }
        // Ikon akun aktif: muat ulang webview akun yang sedang terbuka
        // dan pengaturan akun itu saja (bukan semua akun).
        fun ikonAkun(simbol: String, deskripsi: String, aksi: () -> Unit) =
            Design.centerText(this, simbol, 17f, Design.PRIMARY, Typeface.BOLD).apply {
                background = Design.pill(this@MainActivity, Design.GLASS_FILL_SOFT)
                setPadding(dp(4f), dp(9f), dp(4f), dp(9f))
                isClickable = true
                contentDescription = deskripsi
                setOnClickListener { aksi() }
            }
        // Tombol + tambah akun, tepat di atas ikon muat ulang.
        val tombolTambah = ikonAkun("+", "Tambah akun") { showSiteSheet(null) }
        val pTambah = LinearLayout.LayoutParams(-1, -2)
        pTambah.topMargin = dp(10f)
        tombolTambah.layoutParams = pTambah
        sidebar.addView(tombolTambah)
        barisIkonAkun = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            val p = LinearLayout.LayoutParams(-1, -2)
            p.topMargin = dp(6f)
            layoutParams = p
        }
        barisIkonAkun.addView(
            ikonAkun("↻", "Muat ulang akun yang sedang terbuka") {
                akunWeb?.webView?.reload()
                    ?: Toast.makeText(this, "Belum ada akun terbuka", Toast.LENGTH_SHORT).show()
            }, LinearLayout.LayoutParams(0, -2, 1f))
        barisIkonAkun.addView(
            ikonAkun("⚙", "Pengaturan akun yang sedang terbuka") {
                akunTerpilih()?.let { showSiteSheet(it) }
                    ?: Toast.makeText(this, "Belum ada akun terpilih", Toast.LENGTH_SHORT).show()
            }, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(6f) })
        sidebar.addView(barisIkonAkun)
        // Sidebar hanya akun + Atur (v1.3.1): semua menu lain pindah
        // ke dalam halaman Pengaturan.
        menuSidebar("Atur", primer = true) {
            bukaPengaturan.launch(Intent(this, PengaturanActivity::class.java))
        }
        teksVersi = Design.centerText(this, "v1.3.7", 9.5f, Design.TEXT_MUTED)
            .apply { setPadding(0, dp(12f), 0, 0) }
        sidebar.addView(teksVersi)
        sidebarView = sidebar
        root.addView(sidebar, LinearLayout.LayoutParams(dp(86f), -1))

        // ---------- Isi utama: webview akun terpilih ----------
        val utama = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val p = LinearLayout.LayoutParams(0, -1, 1f)
            p.leftMargin = dp(10f)
            layoutParams = p
        }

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
        val progressParams = LinearLayout.LayoutParams(-1, dp(3f))
        progressParams.topMargin = dp(2f)
        progressParams.leftMargin = dp(16f)
        progressParams.rightMargin = dp(16f)
        utama.addView(progress, progressParams)

        // Bingkai kaca membulat untuk webview.
        webBox = FrameLayout(this).apply {
            background = Design.glassCard(this@MainActivity, 24f, strong = true)
            elevation = dp(6f).toFloat()
            clipToOutline = true
            val p = LinearLayout.LayoutParams(-1, 0, 1f)
            p.topMargin = dp(6f)
            layoutParams = p
        }
        emptyBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(28f), dp(28f), dp(28f), dp(28f))
            val logoBesar = ImageView(this@MainActivity).apply {
                setImageResource(R.mipmap.ic_launcher)
                scaleType = ImageView.ScaleType.CENTER_CROP
                background = Design.rounded(this@MainActivity, Color.WHITE, 18f, Design.GLASS_EDGE)
                clipToOutline = true
                elevation = dp(4f).toFloat()
            }
            addView(logoBesar, LinearLayout.LayoutParams(dp(68f), dp(68f)))
            addView(Design.centerText(this@MainActivity, "Belum ada akun", 16f, Design.TEXT_MAIN, Typeface.BOLD)
                .apply { setPadding(0, dp(16f), 0, 0) })
            addView(Design.centerText(
                this@MainActivity,
                "Tambah akun Muse pertama. Login dilakukan sendiri di dalam akun itu, sesinya terpisah dari akun lain.",
                13f, Design.TEXT_SUB
            ).apply { setPadding(0, dp(6f), 0, dp(18f)) })
            addView(Design.centerText(this@MainActivity, "+ Tambah Akun", 13.5f, Color.WHITE, Typeface.BOLD).apply {
                background = Design.primaryButton(this@MainActivity)
                setPadding(dp(22f), dp(12f), dp(22f), dp(12f))
                isClickable = true
                setOnClickListener { showSiteSheet(null) }
            })
        }
        webBox.addView(emptyBox, FrameLayout.LayoutParams(-1, -1))
        utama.addView(webBox)
        utamaView = utama
        root.addView(utama)

        // Tombol melayang di tepi kiri untuk memunculkan sidebar lagi
        // saat disembunyikan; hanya tampil di mode sembunyi.
        tombolTampil = Design.centerText(this, "›", 24f, Design.PRIMARY, Typeface.BOLD).apply {
            background = Design.pill(this@MainActivity, Design.GLASS_FILL_STRONG)
            elevation = dp(8f).toFloat()
            isClickable = true
            contentDescription = "Tampilkan sidebar"
            visibility = View.GONE
            setOnClickListener { setModeSidebar(modeTerakhirTerlihat) }
        }
        bingkai.addView(tombolTampil, FrameLayout.LayoutParams(
            dp(38f), dp(84f), Gravity.START or Gravity.CENTER_VERTICAL
        ).apply { leftMargin = dp(2f) })

        ViewCompat.setOnApplyWindowInsetsListener(bingkai) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            root.setPadding(dp(10f), bars.top + dp(10f), dp(10f), bars.bottom + dp(10f))
            insets
        }
        terapkanModeSidebar()
        return bingkai
    }

    /** Ganti mode sidebar dan ingat pilihannya. */
    private fun setModeSidebar(mode: String) {
        modeSidebar = mode
        if (mode != "sembunyi") modeTerakhirTerlihat = mode
        getSharedPreferences("muse_switcher_ui", Context.MODE_PRIVATE).edit()
            .putString("sidebar_mode", modeSidebar)
            .putString("sidebar_mode_terlihat", modeTerakhirTerlihat)
            .apply()
        terapkanModeSidebar()
        renderList()
    }

    /**
     * Terapkan mode sidebar ke tampilan: penuh 86dp, mini rail ikon
     * 56dp, sembunyi hilang total (webview full + tombol melayang).
     */
    private fun terapkanModeSidebar() {
        if (!::sidebarView.isInitialized) return
        val sembunyi = modeSidebar == "sembunyi"
        val mini = modeSidebar == "mini"
        sidebarView.visibility = if (sembunyi) View.GONE else View.VISIBLE
        sidebarView.layoutParams = LinearLayout.LayoutParams(
            dp(if (mini) 56f else 86f), -1
        )
        sidebarView.setPadding(
            dp(if (mini) 6f else 8f), dp(14f),
            dp(if (mini) 6f else 8f), dp(12f)
        )
        (utamaView.layoutParams as LinearLayout.LayoutParams).leftMargin =
            if (sembunyi) 0 else dp(10f)
        utamaView.requestLayout()
        tombolTampil.visibility = if (sembunyi) View.VISIBLE else View.GONE
        if (::barisIkonAkun.isInitialized) {
            barisIkonAkun.orientation =
                if (mini) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
            for (i in 0 until barisIkonAkun.childCount) {
                val anak = barisIkonAkun.getChildAt(i)
                anak.layoutParams = if (mini) LinearLayout.LayoutParams(-1, -2).apply {
                    if (i > 0) topMargin = dp(6f)
                } else LinearLayout.LayoutParams(0, -2, 1f).apply {
                    if (i > 0) leftMargin = dp(6f)
                }
            }
        }
        teksSwitcher.visibility = if (mini) View.GONE else View.VISIBLE
        teksVersi.visibility = if (mini) View.GONE else View.VISIBLE
        // Baris toggle: penuh = [‹ kecilkan][« sembunyikan] sebelahan;
        // mini = [› perluas] di atas [« sembunyikan], bertumpuk.
        barisToggle.removeAllViews()
        barisToggle.orientation =
            if (mini) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        fun tambahToggle(tombol: TextView, pertama: Boolean) {
            val p = if (mini) LinearLayout.LayoutParams(-1, -2)
                else LinearLayout.LayoutParams(0, -2, 1f)
            if (!pertama) {
                if (mini) p.topMargin = dp(6f) else p.leftMargin = dp(6f)
            }
            barisToggle.addView(tombol, p)
        }
        tambahToggle(if (mini) tombolPerluas else tombolKecilkan, pertama = true)
        tambahToggle(tombolSembunyikan, pertama = false)
    }

    private fun dp(v: Float): Int = Design.dp(this, v)

    private fun urut(): List<Site> =
        if (FiturStore.getUrutan(this) == "kuota") {
            // Sisa kuota terbanyak dulu = persen terpakai terkecil; belum terbaca di belakang.
            sites.sortedWith(
                compareBy<Site> { if (persenKuota(it) == null) 1 else 0 }
                    .thenBy { persenKuota(it) ?: 100 }
                    .thenByDescending { it.disematkan }
            )
        } else {
            sites.sortedWith(compareByDescending<Site> { it.disematkan }
                .thenByDescending { it.terakhirDibuka })
        }

    /** Smart Switch: lompat ke akun dengan sisa kuota terbanyak. */
    private fun smartSwitch() {
        val kandidat = sites.filter { persenKuota(it) != null }
        if (kandidat.isEmpty()) {
            Toast.makeText(this,
                "Kuota akun belum terbaca, buka tiap akun sekali supaya kuotanya terpantau",
                Toast.LENGTH_LONG).show()
            return
        }
        val terbaik = kandidat.minByOrNull { persenKuota(it) ?: 100 } ?: return
        Toast.makeText(this,
            "Smart Switch ke ${terbaik.name} (${persenKuota(terbaik)}% terpakai)",
            Toast.LENGTH_SHORT).show()
        openSite(terbaik)
    }

    private fun teksCountdown(site: Site): String {
        val sisa = site.kuotaResetPada - System.currentTimeMillis()
        if (site.kuotaResetPada <= 0 || sisa <= 0) return ""
        val menit = sisa / 60000
        val jam = menit / 60
        val hari = jam / 24
        return when {
            hari >= 1 -> "reset ${hari}h ${jam % 24}j"
            jam >= 1 -> "reset ${jam}j ${menit % 60}m"
            else -> "reset ${menit}m"
        }
    }

    private fun akunTerpilih(): Site? =
        sites.firstOrNull { it.id == terpilihId } ?: urut().firstOrNull()

    private fun persenKuota(site: Site): Int? {
        if (site.kuotaPersen in 0..100) return site.kuotaPersen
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
        // Akun yang sudah dihapus tidak boleh hidup di cache.
        val idHidup = sites.map { it.id }.toSet()
        for (id in cacheWeb.keys.filter { it !in idHidup }) {
            cacheWeb.remove(id)?.hancurkan()
        }
        if (terpilih == null) {
            for (web in cacheWeb.values) web.hancurkan()
            cacheWeb.clear()
            akunWeb = null
            return
        }
        if (akunWeb?.akun?.id != terpilih.id) pasangWebview(terpilih)
        perbaruiShortcut()
    }

    /** Shortcut dinamis: tahan ikon aplikasi -> akun teratas langsung terbuka. */
    private fun perbaruiShortcut() {
        if (android.os.Build.VERSION.SDK_INT < 25) return
        runCatching {
            val sm = getSystemService(android.content.pm.ShortcutManager::class.java)
            val ikon = android.graphics.drawable.Icon.createWithResource(
                this, R.mipmap.ic_launcher)
            sm.dynamicShortcuts = urut().take(4).map { site ->
                android.content.pm.ShortcutInfo.Builder(this, "akun_" + site.id)
                    .setShortLabel(site.name.take(20))
                    .setLongLabel("Buka " + site.name)
                    .setIcon(ikon)
                    .setIntent(Intent(this, SiteActivity::class.java)
                        .setAction(Intent.ACTION_VIEW)
                        .putExtra(SiteActivity.EXTRA_ID, site.id)
                        .putExtra(SiteActivity.EXTRA_NAME, site.name)
                        .putExtra(SiteActivity.EXTRA_URL, site.url)
                        .putExtra(SiteActivity.EXTRA_HANYA_WEBVIEW, true))
                    .build()
            }
        }
    }

    private fun sematkanShortcut(site: Site) {
        if (android.os.Build.VERSION.SDK_INT < 26) {
            Toast.makeText(this, "Shortcut layar utama butuh Android 8 ke atas",
                Toast.LENGTH_LONG).show()
            return
        }
        runCatching {
            val sm = getSystemService(android.content.pm.ShortcutManager::class.java)
            if (!sm.isRequestPinShortcutSupported) {
                Toast.makeText(this, "Launcher ini tidak mendukung shortcut sematan",
                    Toast.LENGTH_LONG).show()
                return
            }
            val info = android.content.pm.ShortcutInfo.Builder(this, "akun_" + site.id)
                .setShortLabel(site.name.take(20))
                .setLongLabel("Buka " + site.name)
                .setIcon(android.graphics.drawable.Icon.createWithResource(
                    this, R.mipmap.ic_launcher))
                .setIntent(Intent(this, SiteActivity::class.java)
                    .setAction(Intent.ACTION_VIEW)
                    .putExtra(SiteActivity.EXTRA_ID, site.id)
                    .putExtra(SiteActivity.EXTRA_NAME, site.name)
                    .putExtra(SiteActivity.EXTRA_URL, site.url)
                    .putExtra(SiteActivity.EXTRA_HANYA_WEBVIEW, true))
                .build()
            sm.requestPinShortcut(info, null)
        }.onFailure {
            Toast.makeText(this, "Shortcut gagal dibuat", Toast.LENGTH_LONG).show()
        }
    }

    /**
     * Tampilkan akun: bila webview-nya masih hidup di cache, halaman
     * terakhir langsung tampil seketika (tanpa reload). Bila dingin,
     * snapshot halaman terakhir ditampilkan selagi halaman asli dimuat,
     * lalu akun lain yang pernah dibuka di-preload di latar.
     */
    private fun pasangWebview(site: Site) {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
            AlertDialog.Builder(this)
                .setTitle("Tidak didukung")
                .setMessage("WebView di perangkat ini tidak mendukung profil terpisah, jadi sesi akun tidak bisa diisolasi. Perbarui Android System WebView lalu coba lagi.")
                .setPositiveButton("Mengerti", null)
                .show()
            return
        }
        // Snapshot akun yang ditinggalkan, untuk buka dingin berikutnya.
        // Jam hibernasinya mulai dari saat ditinggalkan, bukan dibuka.
        akunWeb?.takeIf { it.akun.id != site.id }?.let {
            it.simpanSnapshot()
            it.terakhirAktif = System.currentTimeMillis()
        }
        akunHibernasi.remove(site.id)
        lepasOverlaySnapshot()
        progress.visibility = View.GONE

        val hidup = cacheWeb[site.id]
        if (hidup != null) {
            tandaiAktif(hidup)
            akunWeb = hidup
            webBox.bringChildToFront(hidup)
            hidup.aktifkan()
            jadwalkanPreload()
            return
        }
        val web = buatWebview(site)
        cacheWeb[site.id] = web
        tandaiAktif(web)
        akunWeb = web
        webBox.addView(web, FrameLayout.LayoutParams(-1, -1))
        tampilkanOverlaySnapshot(site)
        web.mulai()
        pangkasCache()
        jadwalkanPreload()
    }

    private fun buatWebview(site: Site): AkunWebView = AkunWebView(
        this, site,
        onProgress = { p ->
            if (akunWeb?.akun?.id == site.id) {
                progress.progress = p
                progress.visibility = if (p in 1..99) View.VISIBLE else View.GONE
            }
        },
        mintaBerkas = { intent -> filePicker.launch(intent) },
        mintaIzin = { izin -> runtimePerms.launch(izin) },
        onInfoAkun = {
            sites = SiteStore.load(this)
            renderList()
        },
        onHalamanSiap = {
            if (akunWeb?.akun?.id == site.id) {
                // Beri SPA sebentar untuk menggambar isi, lalu snapshot pergi.
                penanganUi.postDelayed({ lepasOverlaySnapshot(animasi = true) }, 700)
            }
        }
    )

    private fun tandaiAktif(aktif: AkunWebView) {
        for (web in cacheWeb.values) {
            web.aktif = web === aktif
            if (web !== aktif) web.webView.clearFocus()
        }
        aktif.aktif = true
    }

    /** Jaga cache maks 6 webview; yang paling lama tidak dibuka dihancurkan. */
    private fun pangkasCache() {
        while (cacheWeb.size > 6) {
            val korban = cacheWeb.entries.firstOrNull { it.value !== akunWeb } ?: break
            cacheWeb.remove(korban.key)
            korban.value.hancurkan()
        }
    }

    /**
     * Preload maks 2 akun yang pernah dibuka, tertunda supaya akun aktif
     * dapat jaringan duluan. Akun berproksi beda dilewati: proksi WebView
     * Android global, preload-nya akan menggeser proksi akun aktif.
     */
    private fun jadwalkanPreload() {
        val aktif = akunWeb ?: return
        val kandidat = urut().filter {
            it.id != aktif.akun.id && it.terakhirDibuka > 0 &&
                it.id !in cacheWeb && it.id !in akunHibernasi &&
                it.proxy == aktif.akun.proxy
        }.take(2)
        kandidat.forEachIndexed { i, site ->
            penanganUi.postDelayed({
                if (isFinishing || isDestroyed) return@postDelayed
                if (site.id in cacheWeb || cacheWeb.size >= 6) return@postDelayed
                if (sites.none { it.id == site.id }) return@postDelayed
                val web = buatWebview(site)
                web.aktif = false
                cacheWeb[site.id] = web
                webBox.addView(web, FrameLayout.LayoutParams(-1, -1))
                akunWeb?.let { webBox.bringChildToFront(it) }
                overlaySnapshot?.let { webBox.bringChildToFront(it) }
                web.mulai()
            }, 2500L + i * 3500L)
        }
    }

    /** Snapshot halaman terakhir di atas webview dingin, pergi saat siap. */
    private fun tampilkanOverlaySnapshot(site: Site) {
        val bmp = AkunWebView.bacaSnapshot(this, site.id) ?: return
        val img = ImageView(this).apply {
            setImageBitmap(bmp)
            scaleType = ImageView.ScaleType.FIT_XY
            contentDescription = "Halaman terakhir ${site.name}"
        }
        overlaySnapshot = img
        webBox.addView(img, FrameLayout.LayoutParams(-1, -1))
        // Pengaman: snapshot tidak boleh menutupi halaman selamanya.
        penanganUi.postDelayed({ lepasOverlaySnapshot(animasi = true) }, 12000)
    }

    private fun lepasOverlaySnapshot(animasi: Boolean = false) {
        val img = overlaySnapshot ?: return
        overlaySnapshot = null
        if (animasi) {
            img.animate().alpha(0f).setDuration(200).withEndAction {
                (img.parent as? ViewGroup)?.removeView(img)
            }.start()
        } else {
            (img.parent as? ViewGroup)?.removeView(img)
        }
    }

    /** Item sidebar kecil: logo, nama, usage. Ketuk = ganti akun, tahan = menu. */
    private fun itemSidebar(site: Site, aktif: Boolean): View {
        val item = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = if (aktif)
                Design.rounded(this@MainActivity, Design.GLASS_FILL_STRONG, 18f, Design.PRIMARY)
            else Design.rounded(this@MainActivity, Design.GLASS_FILL_SOFT, 18f, Design.GLASS_EDGE)
            elevation = if (aktif) dp(4f).toFloat() else 0f
            setPadding(dp(4f), dp(9f), dp(4f), dp(9f))
            isClickable = true
            setOnClickListener { openSite(site) }
            setOnLongClickListener { showSiteActions(site); true }
            val p = LinearLayout.LayoutParams(-1, -2)
            p.bottomMargin = dp(4f)
            layoutParams = p
        }
        val logoWrap = FrameLayout(this)
        val avatarBmp = AvatarStore.bitmap(this, site.id)
        if (avatarBmp != null) {
            // Avatar akun agent: manual dari galeri, atau terbaca dari
            // halaman Muse. Logo bawaan hanya fallback bila kosong.
            val img = ImageView(this).apply {
                setImageBitmap(avatarBmp)
                scaleType = ImageView.ScaleType.CENTER_CROP
                background = Design.rounded(this@MainActivity, Color.WHITE, 12f, Design.GLASS_EDGE)
                clipToOutline = true
                alpha = if (aktif) 1f else 0.85f
                contentDescription = "Avatar ${site.name}"
            }
            logoWrap.addView(img, FrameLayout.LayoutParams(
                dp(if (modeSidebar == "mini") 40f else 38f),
                dp(if (modeSidebar == "mini") 40f else 38f)))
        } else if (SiteStore.hostOf(site.url).contains("muse.ai")) {
            val img = ImageView(this).apply {
                setImageResource(R.mipmap.ic_launcher)
                scaleType = ImageView.ScaleType.CENTER_CROP
                background = Design.rounded(this@MainActivity, Color.WHITE, 12f, Design.GLASS_EDGE)
                clipToOutline = true
                alpha = if (aktif) 1f else 0.8f
            }
            logoWrap.addView(img, FrameLayout.LayoutParams(dp(38f), dp(38f)))
        } else {
            val huruf = Design.centerText(this,
                site.name.trim().firstOrNull()?.uppercase() ?: "?",
                15f, Color.WHITE, Typeface.BOLD).apply {
                background = Design.rounded(this@MainActivity, Design.PRIMARY, 12f, Design.GLASS_EDGE)
            }
            logoWrap.addView(huruf, FrameLayout.LayoutParams(dp(38f), dp(38f)))
        }
        if (site.disematkan) {
            val titik = View(this).apply {
                background = Design.lingkaran(Design.PRIMARY, Color.WHITE)
            }
            logoWrap.addView(titik,
                FrameLayout.LayoutParams(dp(10f), dp(10f), Gravity.TOP or Gravity.END))
        }
        item.addView(logoWrap, LinearLayout.LayoutParams(dp(38f), dp(38f)))
        // Mode mini: rail ikon saja, nama/usage/countdown/bar disembunyikan.
        if (modeSidebar == "mini") {
            item.contentDescription = site.name
            return item
        }
        item.addView(Design.centerText(this, site.name, 10.5f,
            if (aktif) Design.TEXT_MAIN else Design.TEXT_SUB,
            if (aktif) Typeface.BOLD else Typeface.NORMAL).apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(dp(2f), dp(5f), dp(2f), 0)
        }, LinearLayout.LayoutParams(-1, -2))
        val persen = persenKuota(site)
        item.addView(Design.centerText(this,
            if (persen != null) "$persen%" else "—",
            9.5f, if (aktif) Design.PRIMARY else Design.TEXT_MUTED).apply {
            setPadding(0, dp(2f), 0, 0)
        })
        if (teksCountdown(site).isNotBlank()) {
            item.addView(Design.centerText(this, teksCountdown(site), 8.5f, Design.TEXT_MUTED)
                .apply { setPadding(0, dp(1f), 0, 0) })
        }
        // Bar usage tipis, warna solid menurut tingkat pemakaian.
        val rel = FrameLayout(this).apply {
            background = Design.rounded(this@MainActivity, Design.SEG_TRACK, 999f)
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
        val pilihan = mutableListOf("Buka akun", "Edit akun", "Ganti avatar akun",
            "Baca avatar dari halaman")
        if (AvatarStore.adaManual(this, site.id))
            pilihan.add("Hapus avatar manual")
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
        pilihan.add(if (site.keepAlive)
            "Matikan keep-alive akun ini" else "Nyalakan keep-alive akun ini")
        pilihan.add("Buat shortcut akun di layar utama")
        pilihan.add("Hapus akun")
        AlertDialog.Builder(this)
            .setTitle(site.name)
            .setItems(pilihan.toTypedArray()) { _, which ->
                when (pilihan[which]) {
                    "Buka akun" -> openSite(site)
                    "Edit akun" -> showSiteSheet(site)
                    "Ganti avatar akun" -> {
                        akunAvatar = site
                        getSharedPreferences("muse_switcher_ui", Context.MODE_PRIVATE)
                            .edit().putString("akun_avatar_id", site.id).apply()
                        pilihAvatar.launch("image/*")
                    }
                    "Baca avatar dari halaman" -> {
                        if (akunWeb?.akun?.id == site.id) {
                            Toast.makeText(this, "Membaca avatar ${site.name}…",
                                Toast.LENGTH_SHORT).show()
                            akunWeb?.bacaAvatarSekarang { ok ->
                                Toast.makeText(this,
                                    if (ok) "Avatar ${site.name} terbaca dari halaman"
                                    else "Avatar tidak ketemu di halaman, logo bawaan tetap dipakai",
                                    Toast.LENGTH_LONG).show()
                                if (ok) renderList()
                            }
                        } else {
                            Toast.makeText(this,
                                "Buka akun ${site.name} dulu, avatar dibaca dari halamannya",
                                Toast.LENGTH_LONG).show()
                        }
                    }
                    "Hapus avatar manual" -> {
                        AvatarStore.hapusManual(this, site.id)
                        renderList()
                        Toast.makeText(this,
                            "Avatar manual ${site.name} dihapus, kembali ke avatar halaman/logo bawaan",
                            Toast.LENGTH_LONG).show()
                    }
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
                    "Nyalakan keep-alive akun ini", "Matikan keep-alive akun ini" -> {
                        site.keepAlive = !site.keepAlive
                        SiteStore.save(this, sites); renderList()
                        Toast.makeText(this,
                            if (site.keepAlive) "Keep-alive ${site.name} menyala"
                            else "Keep-alive ${site.name} mati",
                            Toast.LENGTH_LONG).show()
                    }
                    "Buat shortcut akun di layar utama" -> sematkanShortcut(site)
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
                cacheWeb.remove(site.id)?.hancurkan()
                if (akunWeb?.akun?.id == site.id) akunWeb = null
                SiteActivity.clearProfile(this, site.id)
                AvatarStore.hapusSemua(this, site.id)
                AkunWebView.hapusSnapshot(this, site.id)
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
                    dp(28f).toFloat(), dp(28f).toFloat(), dp(28f).toFloat(), dp(28f).toFloat(),
                    0f, 0f, 0f, 0f
                )
                setColor(Design.GLASS_FILL_STRONG)
                setStroke(dp(1f), Design.GLASS_EDGE)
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
                background = Design.rounded(this@MainActivity, Design.GLASS_FILL_SOFT, 14f, Design.GLASS_EDGE)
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
        val saklarKeepAlive = android.widget.Switch(this).apply {
            text = "Keep-alive akun ini (sesi tidak dijeda)"
            textSize = 13.5f
            setTextColor(Design.TEXT_MAIN)
            isChecked = existing?.keepAlive ?: false
            val p = LinearLayout.LayoutParams(-1, -2)
            p.bottomMargin = dp(14f)
            layoutParams = p
        }
        isi.addView(saklarKeepAlive)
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
                            persetujuanOtomatis = saklarPersetujuan.isChecked,
                            keepAlive = saklarKeepAlive.isChecked))
                    }
                    Toast.makeText(this@MainActivity, "$count akun dibuat", Toast.LENGTH_SHORT).show()
                } else if (existing == null) {
                    sites.add(Site(SiteStore.newId(), name, url, proxy, zona, kuota, konteks,
                        persetujuanOtomatis = saklarPersetujuan.isChecked,
                        keepAlive = saklarKeepAlive.isChecked))
                } else {
                    // Alamat/proksi/zona berubah: webview cache lama basi,
                    // buang supaya dibuat ulang dengan pengaturan baru.
                    if (existing.url != url || existing.proxy != proxy ||
                        existing.zonaWaktu != zona
                    ) {
                        cacheWeb.remove(existing.id)?.hancurkan()
                        if (akunWeb?.akun?.id == existing.id) akunWeb = null
                    }
                    existing.name = name
                    existing.url = url
                    existing.proxy = proxy
                    existing.zonaWaktu = zona
                    existing.catatanKuota = kuota
                    existing.konteks = konteks
                    existing.persetujuanOtomatis = saklarPersetujuan.isChecked
                    existing.keepAlive = saklarKeepAlive.isChecked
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
