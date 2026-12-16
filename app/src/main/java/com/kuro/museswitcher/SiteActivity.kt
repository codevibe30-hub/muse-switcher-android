package com.kuro.museswitcher

import android.Manifest
import android.annotation.SuppressLint
import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.os.Message
import android.view.Gravity
import android.view.View
import android.webkit.CookieManager
import android.webkit.PermissionRequest
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import androidx.webkit.ProxyConfig
import androidx.webkit.ProxyController
import java.util.concurrent.Executors
import android.os.Handler
import android.os.Looper
import android.app.NotificationChannel
import android.app.NotificationManager
import androidx.core.app.NotificationCompat
import org.json.JSONObject

/**
 * Layar situs full screen. Isolasi sesi memakai AndroidX WebKit
 * Multi-Profile (pola yang sama dengan Diehao): tiap situs = satu profil
 * WebView bernama UUID situs, jadi cookie/storage/localStorage terpisah
 * total antar situs dan tetap tersimpan antar sesi aplikasi.
 */
class SiteActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_ID = "site_id"
        const val EXTRA_NAME = "site_name"
        const val EXTRA_URL = "site_url"

        fun clearProfile(ctx: Context, siteId: String) {
            runCatching {
                if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
                    ProfileStore.getInstance().deleteProfile(siteId)
                }
            }
        }
    }

    private lateinit var webView: WebView
    private lateinit var progress: ProgressBar
    private lateinit var titleView: android.widget.TextView
    private var siteId: String = ""
    private var fileCallback: ValueCallback<Array<Uri>>? = null
    private var pendingPermission: PermissionRequest? = null
    private var akun: Site? = null

    private val filePicker = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val cb = fileCallback ?: return@registerForActivityResult
        fileCallback = null
        val data = result.data
        if (result.resultCode != RESULT_OK || data == null) {
            cb.onReceiveValue(null)
            return@registerForActivityResult
        }
        val uris = mutableListOf<Uri>()
        data.clipData?.let { clip ->
            for (i in 0 until clip.itemCount) clip.getItemAt(i).uri?.let { uris.add(it) }
        }
        if (uris.isEmpty()) data.data?.let { uris.add(it) }
        cb.onReceiveValue(if (uris.isEmpty()) null else uris.toTypedArray())
    }

    private val runtimePerms = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { granted ->
        val req = pendingPermission ?: return@registerForActivityResult
        pendingPermission = null
        val allowed = req.resources.filter { res ->
            when (res) {
                PermissionRequest.RESOURCE_VIDEO_CAPTURE ->
                    granted[Manifest.permission.CAMERA] == true ||
                        ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) ==
                        PackageManager.PERMISSION_GRANTED
                PermissionRequest.RESOURCE_AUDIO_CAPTURE ->
                    granted[Manifest.permission.RECORD_AUDIO] == true ||
                        ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
                        PackageManager.PERMISSION_GRANTED
                else -> true
            }
        }
        if (allowed.isEmpty()) req.deny() else req.grant(allowed.toTypedArray())
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        siteId = intent.getStringExtra(EXTRA_ID) ?: ""
        val siteName = intent.getStringExtra(EXTRA_NAME) ?: "Akun"
        val siteUrl = intent.getStringExtra(EXTRA_URL) ?: ""

        if (!WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
            AlertDialog.Builder(this)
                .setTitle("Tidak didukung")
                .setMessage("WebView di perangkat ini tidak mendukung profil terpisah, jadi sesi situs tidak bisa diisolasi. Perbarui Android System WebView lalu coba lagi.")
                .setPositiveButton("Kembali") { _, _ -> finish() }
                .setOnDismissListener { finish() }
                .show()
            return
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = Design.backgroundGradient()
        }

        // Bar atas kaca: kembali ke daftar, judul situs, muat ulang
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = Design.rounded(this@SiteActivity, Design.CHROME_BG, 0f)
            setPadding(Design.dp(this@SiteActivity, 8f), Design.dp(this@SiteActivity, 8f),
                Design.dp(this@SiteActivity, 8f), Design.dp(this@SiteActivity, 8f))
        }
        val backBtn = Design.centerText(this, "‹  Akun", 14f, Design.PRIMARY, android.graphics.Typeface.BOLD).apply {
            background = Design.pill(this@SiteActivity, Design.PRIMARY_SOFT)
            setPadding(Design.dp(this@SiteActivity, 16f), Design.dp(this@SiteActivity, 9f),
                Design.dp(this@SiteActivity, 16f), Design.dp(this@SiteActivity, 9f))
            isClickable = true
            setOnClickListener { finish() }
        }
        bar.addView(backBtn)
        titleView = Design.centerText(this, siteName, 15f, Design.TEXT_MAIN, android.graphics.Typeface.BOLD).apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(Design.dp(this@SiteActivity, 10f), 0, Design.dp(this@SiteActivity, 10f), 0)
        }
        bar.addView(titleView, LinearLayout.LayoutParams(0, -2, 1f))
        val gantiBtn = Design.centerText(this, "Ganti Akun", 13f, Color.WHITE, android.graphics.Typeface.BOLD).apply {
            background = Design.primaryButton(this@SiteActivity)
            setPadding(Design.dp(this@SiteActivity, 14f), Design.dp(this@SiteActivity, 9f),
                Design.dp(this@SiteActivity, 14f), Design.dp(this@SiteActivity, 9f))
            isClickable = true
            setOnClickListener { showGantiAkun() }
        }
        bar.addView(gantiBtn)
        val skillBtn = Design.centerText(this, "Skill", 13f, Design.PRIMARY, android.graphics.Typeface.BOLD).apply {
            background = Design.pill(this@SiteActivity, Design.ITEM_BG, Design.INNER_BORDER)
            setPadding(Design.dp(this@SiteActivity, 12f), Design.dp(this@SiteActivity, 9f),
                Design.dp(this@SiteActivity, 12f), Design.dp(this@SiteActivity, 9f))
            isClickable = true
            setOnClickListener { sisipkanSkill() }
        }
        bar.addView(skillBtn)
        val reloadBtn = Design.centerText(this, "↻", 17f, Design.TEXT_SUB, android.graphics.Typeface.BOLD).apply {
            background = Design.pill(this@SiteActivity, Design.ITEM_BG, Design.INNER_BORDER)
            setPadding(Design.dp(this@SiteActivity, 14f), Design.dp(this@SiteActivity, 7f),
                Design.dp(this@SiteActivity, 14f), Design.dp(this@SiteActivity, 7f))
            isClickable = true
            setOnClickListener { if (::webView.isInitialized) webView.reload() }
        }
        bar.addView(reloadBtn)
        root.addView(bar)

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
        root.addView(progress, LinearLayout.LayoutParams(-1, Design.dp(this, 3f)))

        webView = createIsolatedWebView(siteId)
        val frame = FrameLayout(this)
        frame.addView(webView, FrameLayout.LayoutParams(-1, -1))
        root.addView(frame, LinearLayout.LayoutParams(-1, 0, 1f))

        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            root.setPadding(0, bars.top, 0, bars.bottom)
            insets
        }
        setContentView(root)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (::webView.isInitialized && webView.canGoBack()) webView.goBack() else finish()
            }
        })

        akun = SiteStore.load(this).firstOrNull { it.id == siteId }
        terapkanProksi(akun?.proxy ?: "")
        if (savedInstanceState == null) webView.loadUrl(siteUrl)
        else webView.restoreState(savedInstanceState)
        mulaiPemantau()
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun createIsolatedWebView(profileName: String): WebView {
        val wv = WebView(this)
        // Kunci isolasi: profil dipasang SEBELUM halaman dimuat, lalu diverifikasi.
        WebViewCompat.setProfile(wv, profileName)
        check(WebViewCompat.getProfile(wv).name == profileName) { "Profil WebView tidak cocok" }
        configure(wv, isPopup = false)
        return wv
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun configure(wv: WebView, isPopup: Boolean) {
        wv.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            loadsImagesAutomatically = true
            mediaPlaybackRequiresUserGesture = false
            javaScriptCanOpenWindowsAutomatically = true
            setSupportMultipleWindows(true)
            builtInZoomControls = true
            displayZoomControls = false
            useWideViewPort = true
            loadWithOverviewMode = true
            cacheMode = WebSettings.LOAD_DEFAULT
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
        }
        val profileCookies: CookieManager = WebViewCompat.getProfile(wv).cookieManager
        profileCookies.setAcceptCookie(true)
        profileCookies.setAcceptThirdPartyCookies(wv, true)

        wv.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val url = request.url.toString()
                if (url.startsWith("http://") || url.startsWith("https://") ||
                    url.startsWith("about:") || url.startsWith("blob:") || url.startsWith("data:")
                ) return false
                return runCatching {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                    true
                }.getOrDefault(true)
            }

            override fun onPageFinished(view: WebView, url: String?) {
                profileCookies.flush()
                terapkanZonaWaktu(view)
                if (!isPopup) {
                    suntikPlugin(view)
                    periksaKuota(view)
                }
            }
        }

        wv.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, newProgress: Int) {
                if (!isPopup && ::progress.isInitialized) {
                    progress.progress = newProgress
                    progress.visibility = if (newProgress in 1..99) View.VISIBLE else View.GONE
                }
            }

            override fun onReceivedTitle(view: WebView, title: String?) {
                if (!isPopup && !title.isNullOrBlank() && ::titleView.isInitialized) {
                    // Judul tab mengikuti halaman; nama situs tetap dari daftar.
                }
            }

            override fun onCreateWindow(
                view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message
            ): Boolean {
                // Jendela popup (mis. login OAuth) memakai profil situs yang sama.
                val popup = WebView(this@SiteActivity)
                WebViewCompat.setProfile(popup, siteId)
                if (WebViewCompat.getProfile(popup).name != siteId) {
                    popup.destroy()
                    return false
                }
                configure(popup, isPopup = true)
                val dialog = AlertDialog.Builder(this@SiteActivity)
                    .setView(popup)
                    .setNegativeButton("Tutup", null)
                    .create()
                popup.webChromeClient = object : WebChromeClient() {
                    override fun onCloseWindow(window: WebView) {
                        dialog.dismiss()
                        window.destroy()
                    }
                }
                dialog.setOnDismissListener { runCatching { popup.destroy() } }
                dialog.show()
                dialog.window?.setLayout(-1, -1)
                val transport = resultMsg.obj as WebView.WebViewTransport
                transport.webView = popup
                resultMsg.sendToTarget()
                return true
            }

            override fun onShowFileChooser(
                webView: WebView,
                filePathCallback: ValueCallback<Array<Uri>>,
                fileChooserParams: FileChooserParams
            ): Boolean {
                fileCallback?.onReceiveValue(null)
                fileCallback = filePathCallback
                val intent = fileChooserParams.createIntent().apply {
                    putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                }
                return runCatching {
                    filePicker.launch(intent)
                    true
                }.getOrDefault(false)
            }

            override fun onPermissionRequest(request: PermissionRequest) {
                val needed = mutableListOf<String>()
                if (PermissionRequest.RESOURCE_VIDEO_CAPTURE in request.resources &&
                    ContextCompat.checkSelfPermission(this@SiteActivity, Manifest.permission.CAMERA) !=
                    PackageManager.PERMISSION_GRANTED
                ) needed.add(Manifest.permission.CAMERA)
                if (PermissionRequest.RESOURCE_AUDIO_CAPTURE in request.resources &&
                    ContextCompat.checkSelfPermission(this@SiteActivity, Manifest.permission.RECORD_AUDIO) !=
                    PackageManager.PERMISSION_GRANTED
                ) needed.add(Manifest.permission.RECORD_AUDIO)
                if (needed.isEmpty()) {
                    request.grant(request.resources)
                } else {
                    pendingPermission = request
                    runtimePerms.launch(needed.toTypedArray())
                }
            }
        }

        wv.setDownloadListener { url, userAgent, contentDisposition, mimeType, _ ->
            runCatching {
                val fileName = URLUtil.guessFileName(url, contentDisposition, mimeType)
                val req = DownloadManager.Request(Uri.parse(url)).apply {
                    setMimeType(mimeType)
                    addRequestHeader("User-Agent", userAgent)
                    profileCookies.getCookie(url)?.let { addRequestHeader("Cookie", it) }
                    setTitle(fileName)
                    setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                    setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName)
                }
                (getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager).enqueue(req)
                Toast.makeText(this, "Mengunduh $fileName", Toast.LENGTH_SHORT).show()
            }.onFailure {
                Toast.makeText(this, "Unduhan gagal dimulai", Toast.LENGTH_SHORT).show()
            }
        }
    }


    /** Ganti akun cepat dari dalam layar akun, sesi tiap akun tetap terpisah. */
    private fun showGantiAkun() {
        val semua = SiteStore.load(this)
        val lain = semua.filter { it.id != siteId }
        if (lain.isEmpty()) {
            Toast.makeText(this, "Belum ada akun lain, tambah akun dulu di daftar", Toast.LENGTH_LONG).show()
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Ganti ke akun")
            .setItems(lain.map { it.name }.toTypedArray()) { _, which ->
                val tujuan = lain[which]
                tujuan.terakhirDibuka = System.currentTimeMillis()
                SiteStore.save(this, semua)
                startActivity(Intent(this, SiteActivity::class.java).apply {
                    putExtra(EXTRA_ID, tujuan.id)
                    putExtra(EXTRA_NAME, tujuan.name)
                    putExtra(EXTRA_URL, tujuan.url)
                })
                finish()
            }
            .show()
    }

    /**
     * Proksi per akun: Android hanya punya satu proksi WebView untuk seluruh
     * aplikasi, jadi proksi akun yang sedang dibuka dipasang saat akun dibuka
     * dan dibersihkan bila akun berikutnya tanpa proksi.
     */
    private fun terapkanProksi(proxy: String) {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) {
            if (proxy.isNotBlank()) Toast.makeText(
                this, "WebView perangkat ini tidak mendukung proksi per akun", Toast.LENGTH_LONG
            ).show()
            return
        }
        val pelaksana = Executors.newSingleThreadExecutor()
        runCatching {
            if (proxy.isBlank()) {
                ProxyController.getInstance().clearProxyOverride(pelaksana) {}
            } else {
                val aturan = if (proxy.contains("://")) proxy else "http://$proxy"
                val config = ProxyConfig.Builder().addProxyRule(aturan).build()
                ProxyController.getInstance().setProxyOverride(config, pelaksana) {}
            }
        }.onFailure {
            Toast.makeText(this, "Proksi akun ini tidak bisa dipasang, periksa alamatnya", Toast.LENGTH_LONG).show()
        }
    }

    /** Zona waktu per akun untuk halaman web (Intl), hanya bila diisi. */
    private fun terapkanZonaWaktu(view: WebView) {
        val zona = akun?.zonaWaktu?.trim().orEmpty()
        if (zona.isEmpty()) return
        val aman = zona.replace("'", "")
        val js = "(function(){try{var asli=Intl.DateTimeFormat;" +
            "Intl.DateTimeFormat=function(l,o){o=o||{};if(!o.timeZone)o.timeZone='" + aman + "';" +
            "return new asli(l,o);};Intl.DateTimeFormat.prototype=asli.prototype;" +
            "Intl.DateTimeFormat.supportedLocalesOf=asli.supportedLocalesOf;}catch(e){}})();"
        view.evaluateJavascript(js, null)
    }


    // ---------- Pemantau persetujuan + kuota ----------
    private val penangan = Handler(Looper.getMainLooper())
    private var relayIdMenunggu: String? = null
    private var relayTerakhirMinta: Long = 0L
    private var kuotaTerakhirCek: Long = 0L

    private val putaranPemantau = object : Runnable {
        override fun run() {
            if (::webView.isInitialized) periksaPersetujuan(webView)
            penangan.postDelayed(this, 2000)
        }
    }

    private fun mulaiPemantau() {
        penangan.removeCallbacks(putaranPemantau)
        penangan.postDelayed(putaranPemantau, 3000)
    }

    /**
     * Cari tombol persetujuan di halaman. Bila persetujuan otomatis akun ini
     * menyala, tombol setuju diklik sendiri. Bila mati tapi relay aktif,
     * permintaan dikirim ke relay dan keputusan jarak jauh diterapkan.
     * Selector teks ini BELUM teruji di halaman Muse asli.
     */
    private fun periksaPersetujuan(view: WebView) {
        val js = "(function(){var kataSetuju=['setuju','izinkan','approve','allow','konfirmasi','ya, lanjutkan','lanjutkan'];" +
            "var kataTolak=['tolak','batalkan','reject','deny','jangan izinkan'];" +
            "var tombol=[].slice.call(document.querySelectorAll('button,[role=button]'));" +
            "function cocok(daftar){for(var i=0;i<tombol.length;i++){var t=(tombol[i].innerText||'').trim().toLowerCase();" +
            "if(t&&t.length<40&&daftar.indexOf(t)>=0&&tombol[i].offsetParent!==null)return t;}return '';}" +
            "return JSON.stringify({setuju:cocok(kataSetuju),tolak:cocok(kataTolak)," +
            "judul:(document.title||'').slice(0,120)});})();"
        view.evaluateJavascript(js) { hasil ->
            val teksJson = runCatching {
                JSONObject("{\"x\":" + (hasil ?: "null") + "}").optString("x")
            }.getOrDefault("")
            val o = runCatching { JSONObject(teksJson) }.getOrNull()
                ?: return@evaluateJavascript
            val adaSetuju = o.optString("setuju").isNotBlank()
            if (!adaSetuju) { relayIdMenunggu = null; return@evaluateJavascript }
            val akunIni = akun ?: return@evaluateJavascript
            if (akunIni.persetujuanOtomatis) {
                klikTombol(view, setuju = true)
                beriTahu("Persetujuan otomatis", "Akun ${akunIni.name}: permintaan disetujui sendiri")
                return@evaluateJavascript
            }
            if (!FiturStore.getRelayAktif(this)) return@evaluateJavascript
            val sekarang = System.currentTimeMillis()
            val idMenunggu = relayIdMenunggu
            if (idMenunggu == null) {
                if (sekarang - relayTerakhirMinta < 30000) return@evaluateJavascript
                relayTerakhirMinta = sekarang
                Thread {
                    val id = runCatching {
                        Jaringan.relayMinta(this, akunIni.name, o.optString("judul"))
                    }.getOrNull()
                    if (id != null) {
                        relayIdMenunggu = id
                        runOnUiThread {
                            beriTahu("Persetujuan menunggu",
                                "Akun ${akunIni.name} minta persetujuan, putuskan lewat relay")
                        }
                    }
                }.start()
            } else {
                Thread {
                    val keputusan = runCatching { Jaringan.relayKeputusan(this, idMenunggu) }
                        .getOrDefault("menunggu")
                    if (keputusan == "setuju" || keputusan == "tolak") {
                        relayIdMenunggu = null
                        runOnUiThread {
                            klikTombol(view, setuju = keputusan == "setuju")
                            beriTahu("Keputusan relay",
                                "Akun ${akunIni.name}: " + if (keputusan == "setuju") "disetujui" else "ditolak")
                        }
                    }
                }.start()
            }
        }
    }

    private fun klikTombol(view: WebView, setuju: Boolean) {
        val daftar = if (setuju)
            "['setuju','izinkan','approve','allow','konfirmasi','ya, lanjutkan','lanjutkan']"
        else "['tolak','batalkan','reject','deny','jangan izinkan']"
        val js = "(function(){var daftar=$daftar;" +
            "var tombol=[].slice.call(document.querySelectorAll('button,[role=button]'));" +
            "for(var i=0;i<tombol.length;i++){var t=(tombol[i].innerText||'').trim().toLowerCase();" +
            "if(t&&daftar.indexOf(t)>=0&&tombol[i].offsetParent!==null){tombol[i].click();return 'klik';}}return '';})();"
        view.evaluateJavascript(js, null)
    }

    /**
     * Pantau kuota otomatis: pindai teks halaman akun yang sudah login untuk
     * pola persen + kata kuota/sisa/reset. Probe ini BELUM teruji di halaman
     * Muse asli; bila tidak ketemu, catatan kuota manual tetap dipakai.
     */
    private fun periksaKuota(view: WebView) {
        val sekarang = System.currentTimeMillis()
        if (sekarang - kuotaTerakhirCek < 60000) return
        kuotaTerakhirCek = sekarang
        val js = "(function(){var teks=(document.body?document.body.innerText:'')||'';" +
            "var baris=teks.split('\\n');var hasil=[];" +
            "for(var i=0;i<baris.length;i++){var b=baris[i].trim();" +
            "if(b.length>3&&b.length<120&&/\\d+\\s*%/.test(b)&&" +
            "/kuota|sisa|terpakai|usage|limit|reset|kredit|token/i.test(b))hasil.push(b);}" +
            "return hasil.slice(0,3).join(' | ');})();"
        view.evaluateJavascript(js) { hasil ->
            val bersih = runCatching {
                JSONObject("{\"x\":" + (hasil ?: "null") + "}").optString("x")
            }.getOrDefault("").replace("\n", " ").trim()
            val akunIni = akun ?: return@evaluateJavascript
            if (bersih.isNotBlank() && bersih != "null") {
                akunIni.kuotaOtomatis = bersih
                akunIni.kuotaDicek = System.currentTimeMillis()
                val semua = SiteStore.load(this)
                semua.firstOrNull { it.id == akunIni.id }?.let {
                    it.kuotaOtomatis = bersih; it.kuotaDicek = akunIni.kuotaDicek
                }
                SiteStore.save(this, semua)
            }
        }
    }

    /** Sisipkan isi SKILL.md aktif ke kolom pesan halaman ini. */
    private fun sisipkanSkill() {
        val daftar = FiturStore.skillAktif(this).filter { it.jenis == "skill" }
        if (daftar.isEmpty()) {
            Toast.makeText(this, "Belum ada Skill aktif, tambah di menu Skill", Toast.LENGTH_LONG).show()
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Sisipkan Skill ke kolom pesan")
            .setItems(daftar.map { it.nama }.toTypedArray()) { _, which ->
                val isi = FiturStore.isiSkill(this, daftar[which].id)
                val aman = JSONObject.quote(isi)
                val js = "(function(){var kolom=document.querySelector('textarea,[contenteditable=true]');" +
                    "if(!kolom)return 'tidak ada kolom';" +
                    "kolom.focus();" +
                    "if(kolom.tagName==='TEXTAREA'){var setter=Object.getOwnPropertyDescriptor(" +
                    "window.HTMLTextAreaElement.prototype,'value').set;" +
                    "setter.call(kolom,$aman);kolom.dispatchEvent(new Event('input',{bubbles:true}));}" +
                    "else{document.execCommand('insertText',false,$aman);}" +
                    "return 'ok';})();"
                webView.evaluateJavascript(js) { hasil ->
                    Toast.makeText(this,
                        if (hasil?.contains("ok") == true) "Skill tersisip, periksa lalu kirim sendiri"
                        else "Kolom pesan tidak ketemu di halaman ini",
                        Toast.LENGTH_LONG).show()
                }
            }
            .show()
    }

    /** Plugin aktif = potongan JavaScript yang disuntik tiap halaman selesai. */
    private fun suntikPlugin(view: WebView) {
        for (plugin in FiturStore.skillAktif(this).filter { it.jenis == "plugin" }) {
            val isi = FiturStore.isiSkill(this, plugin.id)
            if (isi.isNotBlank()) view.evaluateJavascript(isi, null)
        }
    }

    private fun beriTahu(judul: String, isi: String) {
        runCatching {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(NotificationChannel(
                "persetujuan", "Persetujuan akun", NotificationManager.IMPORTANCE_HIGH))
            val notif = NotificationCompat.Builder(this, "persetujuan")
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle(judul)
                .setContentText(isi)
                .setStyle(NotificationCompat.BigTextStyle().bigText(isi))
                .setAutoCancel(true)
                .build()
            nm.notify((System.currentTimeMillis() % 100000).toInt(), notif)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (::webView.isInitialized) webView.saveState(outState)
    }

    override fun onPause() {
        super.onPause()
        if (::webView.isInitialized) {
            WebViewCompat.getProfile(webView).cookieManager.flush()
            webView.onPause()
        }
    }

    override fun onResume() {
        super.onResume()
        if (::webView.isInitialized) webView.onResume()
    }

    override fun onDestroy() {
        penangan.removeCallbacks(putaranPemantau)
        if (::webView.isInitialized) {
            (webView.parent as? android.view.ViewGroup)?.removeView(webView)
            webView.destroy()
        }
        super.onDestroy()
    }
}
