package com.kuro.museswitcher

import android.Manifest
import android.annotation.SuppressLint
import android.app.DownloadManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.Message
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
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.webkit.ProxyConfig
import androidx.webkit.ProxyController
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import org.json.JSONObject
import java.util.concurrent.Executors

/**
 * WebView satu akun dengan profil terisolasi (AndroidX WebKit Multi-Profile):
 * cookie/storage/localStorage terpisah total antar akun dan persisten.
 * Dipakai dashboard (MainActivity) dan layar penuh (SiteActivity).
 * Pemilih berkas + izin runtime didaftarkan activity pemilik, lalu
 * diteruskan ke instance ini lewat [fileCallback]/[pendingPermission].
 */
@SuppressLint("SetJavaScriptEnabled")
class AkunWebView(
    private val activity: AppCompatActivity,
    val akun: Site,
    private val onProgress: (Int) -> Unit = {},
    private val mintaBerkas: (Intent) -> Unit = {},
    private val mintaIzin: (Array<String>) -> Unit = {},
    private val onInfoAkun: () -> Unit = {},
    private val onHalamanSiap: () -> Unit = {}
) : FrameLayout(activity) {

    val webView: WebView = WebView(activity)

    /** True bila akun ini yang sedang tampil; webview cache di latar false. */
    var aktif: Boolean = true
    var sudahDimulai: Boolean = false
        private set
    var halamanPernahSiap: Boolean = false
        private set

    /** Terakhir akun ini dibuka/ditinggalkan; dasar hibernasi 30 menit. */
    var terakhirAktif: Long = System.currentTimeMillis()
    var fileCallback: ValueCallback<Array<Uri>>? = null
    var pendingPermission: PermissionRequest? = null

    private val penangan = Handler(Looper.getMainLooper())
    private var relayIdMenunggu: String? = null
    private var relayTerakhirMinta: Long = 0L
    private var kuotaTerakhirCek: Long = 0L
    private var avatarTerakhirCoba: Long = 0L
    private var avatarTerakhirSukses: Long = 0L
    private var avatarSedangBaca = false
    private var dihancurkan = false
    private var tombolStopTerlihat = false
    private var persetujuanSudahDiberitahu = false
    private var stopHilangSejak: Long = 0L
    private var stopTerlihatSejak: Long = 0L
    /** Sidik pesan terakhir saat agent mulai jalan; pembanding anti-palsu. */
    private var sidikAwalJalan: String = ""
    /** Kapan akun ini mulai dimuat; dasar masa tenang anti-spam v1.3.8. */
    private var mulaiPada: Long = 0L
    /** Sidik kartu persetujuan terakhir yang diklik + waktunya. */
    private var kartuTerakhirKlik: String = ""
    private var waktuKlikTerakhir: Long = 0L

    companion object {
        fun berkasSnapshot(ctx: Context, akunId: String) =
            java.io.File(ctx.filesDir, "snapshot-akun/$akunId.jpg")

        fun bacaSnapshot(ctx: Context, akunId: String): android.graphics.Bitmap? =
            runCatching {
                val f = berkasSnapshot(ctx, akunId)
                if (f.exists()) android.graphics.BitmapFactory.decodeFile(f.absolutePath)
                else null
            }.getOrNull()

        fun hapusSnapshot(ctx: Context, akunId: String) {
            runCatching { berkasSnapshot(ctx, akunId).delete() }
        }
    }

    private fun keepAliveAktif() = akun.keepAlive || FiturStore.getKeepAliveGlobal(activity)

    private val putaranKeepAlive = object : Runnable {
        override fun run() {
            if (dihancurkan) return
            if (keepAliveAktif()) {
                // Jaga sesi tetap hidup: halaman tidak dijeda dan disentuh berkala.
                webView.onResume()
                webView.evaluateJavascript("document.title", null)
                runCatching { WebViewCompat.getProfile(webView).cookieManager.flush() }
            }
            penangan.postDelayed(this, 60000)
        }
    }

    private val putaranPemantau = object : Runnable {
        override fun run() {
            if (!dihancurkan) {
                periksaPersetujuan(webView)
                // Avatar halaman SPA sering baru muncul jauh sesudah
                // onPageFinished. Selama belum ada avatar tersimpan
                // (dan tidak ada avatar manual terkunci), coba lagi
                // berkala; kegagalan TIDAK mengunci percobaan berikut.
                if (!AvatarStore.adaManual(activity, akun.id) &&
                    !AvatarStore.adaOtomatis(activity, akun.id) &&
                    System.currentTimeMillis() - avatarTerakhirCoba > 15000) {
                    bacaAvatar(webView)
                }
            }
            penangan.postDelayed(this, 2000)
        }
    }

    init {
        // Kunci isolasi: profil dipasang SEBELUM halaman dimuat, lalu diverifikasi.
        WebViewCompat.setProfile(webView, akun.id)
        check(WebViewCompat.getProfile(webView).name == akun.id) { "Profil WebView tidak cocok" }
        configure(webView, isPopup = false)
        addView(webView, LayoutParams(-1, -1))
    }

    fun mulai(muatUrl: Boolean = true) {
        if (sudahDimulai) { aktifkan(); return }
        sudahDimulai = true
        mulaiPada = System.currentTimeMillis()
        // Anti-spam v1.3.8: sesudah masa tenang 2 menit, backlog
        // persetujuan otomatis saat aplikasi/akun baru dibuka hanya
        // diringkas jadi maksimal 1 notifikasi per akun (atau diam
        // bila tidak ada backlog / batas 10 menit belum lewat).
        penangan.postDelayed({
            if (!dihancurkan) {
                val jumlah = Notifikasi.ringkasanSetujuOtomatis(activity, akun.id)
                if (jumlah > 0) beriTahu(
                    "Persetujuan otomatis",
                    "Akun ${akun.name}: $jumlah permintaan disetujui sendiri",
                    jenis = "setuju_otomatis"
                )
            }
        }, 125000)
        if (aktif) terakhirAktif = System.currentTimeMillis()
        PantauService.pakai(activity)
        terapkanProksi(akun.proxy)
        if (muatUrl) webView.loadUrl(urlPembuka())
        penangan.removeCallbacks(putaranPemantau)
        penangan.postDelayed(putaranPemantau, 3000)
        penangan.removeCallbacks(putaranKeepAlive)
        penangan.postDelayed(putaranKeepAlive, 60000)
    }

    fun jeda() {
        if (aktif) simpanSnapshot()
        runCatching { WebViewCompat.getProfile(webView).cookieManager.flush() }
        // Keep-alive / pantau latar menyala: WebView tidak dijeda supaya
        // sesi/agent dan pemantau notifikasi tetap jalan di latar.
        if (!keepAliveAktif() && !FiturStore.getPantauLatar(activity)) webView.onPause()
    }

    fun lanjut() { webView.onResume() }

    /**
     * Akun cache ditampilkan lagi: halaman terakhir langsung tampil
     * seketika, TANPA loadUrl/reload. Hanya proksi global dipasang ulang
     * ke proksi akun ini dan WebView dilanjutkan.
     */
    fun aktifkan() {
        terakhirAktif = System.currentTimeMillis()
        terapkanProksi(akun.proxy)
        webView.onResume()
    }

    /** Halaman terakhir akun ini (host sama), supaya sesudah hibernasi
     *  dibuka lagi kembali ke halaman yang sama, sesi tetap login. */
    private fun urlPembuka(): String {
        val tersimpan = activity.getSharedPreferences("muse_switcher_ui", Context.MODE_PRIVATE)
            .getString("url_terakhir_" + akun.id, null)
        if (tersimpan.isNullOrBlank()) return akun.url
        val hostTersimpan = runCatching { Uri.parse(tersimpan).host }.getOrNull()
        val hostAkun = runCatching { Uri.parse(akun.url).host }.getOrNull()
        return if (hostTersimpan != null && hostTersimpan == hostAkun) tersimpan else akun.url
    }

    private fun simpanUrlTerakhir(url: String?) {
        if (url.isNullOrBlank() || !url.startsWith("http")) return
        activity.getSharedPreferences("muse_switcher_ui", Context.MODE_PRIVATE).edit()
            .putString("url_terakhir_" + akun.id, url).apply()
    }

    /**
     * Hibernasi: webview dihancurkan untuk hemat memori/baterai, tapi
     * profil sesi (cookie/storage) dan snapshot + URL terakhir tetap
     * tersimpan, jadi dibuka lagi langsung tampil dan tetap login.
     * Hanya untuk akun yang TIDAK sedang terbuka.
     */
    fun hibernasi() {
        simpanUrlTerakhir(webView.url)
        runCatching { WebViewCompat.getProfile(webView).cookieManager.flush() }
        runCatching { webView.stopLoading() }
        runCatching { webView.onPause() }
        hancurkan()
    }

    /**
     * Simpan snapshot halaman terakhir (privat di filesDir) supaya buka
     * akun dari dingin langsung menampilkan isi terakhir selagi halaman
     * asli dimuat, bukan layar putih pemanasan.
     */
    fun simpanSnapshot() {
        if (!halamanPernahSiap || dihancurkan) return
        if (android.os.Build.VERSION.SDK_INT < 26) return
        if (webView.width <= 0 || webView.height <= 0) return
        runCatching {
            val lokasi = IntArray(2)
            webView.getLocationInWindow(lokasi)
            val rect = android.graphics.Rect(
                lokasi[0], lokasi[1],
                lokasi[0] + webView.width, lokasi[1] + webView.height
            )
            val bmp = android.graphics.Bitmap.createBitmap(
                webView.width, webView.height, android.graphics.Bitmap.Config.ARGB_8888
            )
            android.view.PixelCopy.request(
                activity.window, rect, bmp,
                { hasil ->
                    if (hasil == android.view.PixelCopy.SUCCESS) {
                        Thread {
                            runCatching {
                                val kecil = android.graphics.Bitmap.createScaledBitmap(
                                    bmp, (bmp.width / 2).coerceAtLeast(1),
                                    (bmp.height / 2).coerceAtLeast(1), true
                                )
                                val berkas = berkasSnapshot(activity, akun.id)
                                berkas.parentFile?.mkdirs()
                                berkas.outputStream().use { out ->
                                    kecil.compress(
                                        android.graphics.Bitmap.CompressFormat.JPEG, 70, out
                                    )
                                }
                            }
                        }.start()
                    }
                },
                penangan
            )
        }
    }

    fun hancurkan() {
        if (!dihancurkan) PantauService.lepas(activity)
        dihancurkan = true
        penangan.removeCallbacks(putaranPemantau)
        penangan.removeCallbacks(putaranKeepAlive)
        runCatching { WebViewCompat.getProfile(webView).cookieManager.flush() }
        (parent as? android.view.ViewGroup)?.removeView(this)
        removeAllViews()
        webView.destroy()
    }

    private fun configure(wv: WebView, isPopup: Boolean) {
        wv.settings.apply {
            // Raster di luar layar: permukaan halaman tetap siap digambar
            // seketika saat akun cache ditampilkan lagi.
            offscreenPreRaster = true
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
                    activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                    true
                }.getOrDefault(true)
            }

            override fun onPageFinished(view: WebView, url: String?) {
                profileCookies.flush()
                if (!isPopup) {
                    halamanPernahSiap = true
                    simpanUrlTerakhir(url)
                    onHalamanSiap()
                }
                terapkanZonaWaktu(view)
                if (!isPopup) {
                    suntikPlugin(view)
                    periksaKuota(view)
                    // Avatar SPA belum tentu ada saat page-finish:
                    // coba sekarang + tertunda, berhenti bila sukses.
                    for (jeda in longArrayOf(0, 2000, 5000, 10000, 20000)) {
                        penangan.postDelayed({
                            if (!dihancurkan &&
                                !AvatarStore.adaManual(activity, akun.id) &&
                                System.currentTimeMillis() - avatarTerakhirSukses > 300000) {
                                bacaAvatar(view)
                            }
                        }, jeda)
                    }
                }
            }
        }

        wv.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, newProgress: Int) {
                if (!isPopup) onProgress(newProgress)
            }

            override fun onCreateWindow(
                view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message
            ): Boolean {
                // Jendela popup (mis. login OAuth) memakai profil akun yang sama.
                val popup = WebView(activity)
                WebViewCompat.setProfile(popup, akun.id)
                if (WebViewCompat.getProfile(popup).name != akun.id) {
                    popup.destroy()
                    return false
                }
                configure(popup, isPopup = true)
                val dialog = AlertDialog.Builder(activity)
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
                // Webview cache di latar tidak boleh membuka pemilih berkas.
                if (!aktif) return false
                fileCallback?.onReceiveValue(null)
                fileCallback = filePathCallback
                val intent = fileChooserParams.createIntent().apply {
                    putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                }
                return runCatching { mintaBerkas(intent); true }.getOrDefault(false)
            }

            override fun onPermissionRequest(request: PermissionRequest) {
                val needed = mutableListOf<String>()
                if (PermissionRequest.RESOURCE_VIDEO_CAPTURE in request.resources &&
                    ContextCompat.checkSelfPermission(activity, Manifest.permission.CAMERA) !=
                    PackageManager.PERMISSION_GRANTED
                ) needed.add(Manifest.permission.CAMERA)
                if (PermissionRequest.RESOURCE_AUDIO_CAPTURE in request.resources &&
                    ContextCompat.checkSelfPermission(activity, Manifest.permission.RECORD_AUDIO) !=
                    PackageManager.PERMISSION_GRANTED
                ) needed.add(Manifest.permission.RECORD_AUDIO)
                if (needed.isEmpty()) {
                    request.grant(request.resources)
                } else {
                    pendingPermission = request
                    mintaIzin(needed.toTypedArray())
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
                (activity.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager).enqueue(req)
                Toast.makeText(activity, "Mengunduh $fileName", Toast.LENGTH_SHORT).show()
            }.onFailure {
                Toast.makeText(activity, "Unduhan gagal dimulai", Toast.LENGTH_SHORT).show()
            }
        }
    }

    /**
     * Proksi per akun: Android hanya punya satu proksi WebView untuk seluruh
     * aplikasi, jadi proksi akun yang sedang dibuka dipasang saat akun dibuka
     * dan dibersihkan bila akun berikutnya tanpa proksi.
     */
    private fun terapkanProksi(proxy: String) {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) {
            if (proxy.isNotBlank()) Toast.makeText(
                activity, "WebView perangkat ini tidak mendukung proksi per akun", Toast.LENGTH_LONG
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
            Toast.makeText(activity, "Proksi akun ini tidak bisa dipasang, periksa alamatnya", Toast.LENGTH_LONG).show()
        }
    }

    /** Zona waktu per akun untuk halaman web (Intl), hanya bila diisi. */
    private fun terapkanZonaWaktu(view: WebView) {
        val zona = akun.zonaWaktu.trim()
        if (zona.isEmpty()) return
        val aman = zona.replace("'", "")
        val js = "(function(){try{var asli=Intl.DateTimeFormat;" +
            "Intl.DateTimeFormat=function(l,o){o=o||{};if(!o.timeZone)o.timeZone='" + aman + "';" +
            "return new asli(l,o);};Intl.DateTimeFormat.prototype=asli.prototype;" +
            "Intl.DateTimeFormat.supportedLocalesOf=asli.supportedLocalesOf;}catch(e){}})();"
        view.evaluateJavascript(js, null)
    }

    /**
     * Cari tombol persetujuan di halaman. Bila persetujuan otomatis akun ini
     * menyala, tombol setuju diklik sendiri. Bila mati tapi relay aktif,
     * permintaan dikirim ke relay dan keputusan jarak jauh diterapkan.
     * Selector teks ini BELUM teruji di halaman Muse asli.
     */
    private fun periksaPersetujuan(view: WebView) {
        // Teks tombol dibaca dari innerText + aria-label + title, dan
        // keterlihatan dicek dari rect+computed style (offsetParent null
        // untuk elemen fixed, padahal kartu persetujuan biasanya fixed).
        val js = "(function(){var kataSetuju=['setuju','izinkan','approve','allow','konfirmasi','ya, lanjutkan','lanjutkan'];" +
            "var kataTolak=['tolak','batalkan','reject','deny','jangan izinkan'];" +
            "var tombol=[].slice.call(document.querySelectorAll('button,[role=button]'));" +
            "function label(el){return ((el.innerText||'')+' '+(el.getAttribute('aria-label')||'')+' '+(el.title||'')).trim().toLowerCase();}" +
            "function terlihat(el){var r=el.getBoundingClientRect();if(r.width<4||r.height<4)return false;" +
            "var s=getComputedStyle(el);return s.display!=='none'&&s.visibility!=='hidden'&&parseFloat(s.opacity||'1')>0.05;}" +
            "function cocok(daftar){for(var i=0;i<tombol.length;i++){var t=label(tombol[i]);" +
            "if(t&&t.length<60&&terlihat(tombol[i])){for(var j=0;j<daftar.length;j++)" +
            "if(t===daftar[j]||t.indexOf(daftar[j])===0)return daftar[j];}}return '';}" +
            // Sidik kartu: teks wadah di sekitar tombol setuju, supaya
            // kartu yang sama tidak diklik/dihitung berulang (v1.3.8).
            "function sidikKartu(){for(var i=0;i<tombol.length;i++){var t=label(tombol[i]);" +
            "if(!t||t.length>=60||!terlihat(tombol[i]))continue;" +
            "var cocokSetuju=false;for(var j=0;j<kataSetuju.length;j++)" +
            "if(t===kataSetuju[j]||t.indexOf(kataSetuju[j])===0)cocokSetuju=true;" +
            "if(!cocokSetuju)continue;var el=tombol[i];" +
            "for(var naik=0;naik<6&&el.parentElement;naik++){el=el.parentElement;" +
            "var teks=(el.innerText||'').replace(/\\s+/g,' ').trim();" +
            "if(teks.length>=20)return teks.slice(0,160).toLowerCase();}" +
            "return t;}return '';}" +
            "return JSON.stringify({setuju:cocok(kataSetuju),tolak:cocok(kataTolak),kartu:sidikKartu()," +
            "judul:(document.title||'').slice(0,120),stop:cocok(['stop','berhenti','hentikan','stop generating'])});})();"
        view.evaluateJavascript(js) { hasil ->
            if (dihancurkan) return@evaluateJavascript
            val teksJson = runCatching {
                JSONObject("{\"x\":" + (hasil ?: "null") + "}").optString("x")
            }.getOrDefault("")
            val o = runCatching { JSONObject(teksJson) }.getOrNull()
                ?: return@evaluateJavascript
            periksaSelesai(view, o.optString("stop").isNotBlank())
            val adaSetuju = o.optString("setuju").isNotBlank()
            if (!adaSetuju) {
                relayIdMenunggu = null
                persetujuanSudahDiberitahu = false
                return@evaluateJavascript
            }
            if (akun.persetujuanOtomatis) {
                // Anti-spam v1.3.8 (8 notifikasi menumpuk begitu
                // aplikasi dibuka): dedupe di sumber + batas laju murni
                // waktu + masa tenang backlog saat akun baru dimuat.
                val sekarangKlik = System.currentTimeMillis()
                val kartu = o.optString("kartu")
                // Kartu yang sama baru saja diklik: jangan klik lagi
                // tiap poll 2 detik; beri waktu halaman bereaksi.
                // Lewat 15 detik boleh klik ulang (klik pertama mungkin
                // gagal), tapi tidak dihitung/dinotifikasi dua kali.
                if (kartu.isNotBlank() && kartu == kartuTerakhirKlik &&
                    sekarangKlik - waktuKlikTerakhir < 15000L
                ) return@evaluateJavascript
                kartuTerakhirKlik = kartu
                waktuKlikTerakhir = sekarangKlik
                klikTombol(view, setuju = true)
                if (Notifikasi.klaimKartuSetuju(activity, akun.id, kartu)) {
                    val masaTenang = mulaiPada > 0L &&
                        sekarangKlik - mulaiPada < 120000L
                    val jumlah = Notifikasi.catatSetujuOtomatis(
                        activity, akun.id, masaTenang
                    )
                    if (jumlah > 0) beriTahu(
                        "Persetujuan otomatis",
                        "Akun ${akun.name}: $jumlah permintaan disetujui sendiri",
                        jenis = "setuju_otomatis"
                    )
                }
                return@evaluateJavascript
            }
            // Persetujuan menunggu WAJIB diberitahukan walau relay mati.
            // Dulu di sini langsung return, jadi notifikasi tidak pernah
            // muncul untuk akun tanpa persetujuan otomatis + tanpa relay.
            if (!persetujuanSudahDiberitahu) {
                persetujuanSudahDiberitahu = true
                beriTahu("Persetujuan menunggu",
                    "Akun ${akun.name} minta persetujuan, buka untuk memutuskan")
            }
            if (!FiturStore.getRelayAktif(activity)) return@evaluateJavascript
            val sekarang = System.currentTimeMillis()
            val idMenunggu = relayIdMenunggu
            if (idMenunggu == null) {
                if (sekarang - relayTerakhirMinta < 30000) return@evaluateJavascript
                relayTerakhirMinta = sekarang
                Thread {
                    val id = runCatching {
                        Jaringan.relayMinta(activity, akun.name, o.optString("judul"))
                    }.getOrNull()
                    if (id != null) {
                        relayIdMenunggu = id
                        activity.runOnUiThread {
                            beriTahu("Persetujuan menunggu",
                                "Akun ${akun.name} minta persetujuan, putuskan lewat relay")
                        }
                    }
                }.start()
            } else {
                Thread {
                    val keputusan = runCatching { Jaringan.relayKeputusan(activity, idMenunggu) }
                        .getOrDefault("menunggu")
                    if (keputusan == "setuju" || keputusan == "tolak") {
                        relayIdMenunggu = null
                        activity.runOnUiThread {
                            klikTombol(view, setuju = keputusan == "setuju")
                            beriTahu("Keputusan relay",
                                "Akun ${akun.name}: " + if (keputusan == "setuju") "disetujui" else "ditolak")
                        }
                    }
                }.start()
            }
        }
    }

    /**
     * Deteksi agent selesai: tombol Stop terlihat lalu hilang.
     *
     * Perbaikan v1.3.7 (screenshot Baginda Raja: notifikasi cuma
     * "agent tampaknya sudah selesai" dan muncul 3x dalam 3 menit):
     * versi lama tidak pernah membaca isi pesan — teksnya generik
     * hardcoded — dan tiap kedipan tombol Stop (antar tool-call /
     * jeda streaming) dihitung selesai lagi dengan ID notifikasi baru
     * sehingga menumpuk. Sekarang:
     * 1. Stop harus terlihat terus >=4 detik dulu, lalu hilang stabil
     *    >=6 detik, baru dihitung selesai (kedipan tidak memicu).
     * 2. Isi notifikasi = cuplikan pesan terakhir agent yang dibaca
     *    dari halaman, bukan teks generik. Teks generik hanya cadangan
     *    bila bacaan halaman kosong.
     * 3. Pesan yang sama tidak diberitahukan ulang dalam 10 menit
     *    (klaim persisten per akun, lihat Notifikasi.klaimKejadian),
     *    dan pesan yang tidak berubah sejak agent mulai jalan
     *    (sidik awal) tidak diberitahukan sama sekali.
     * Selector teks + probe pesan ini BELUM teruji di halaman Muse asli.
     */
    private fun periksaSelesai(view: WebView, stopTerlihat: Boolean) {
        val sekarang = System.currentTimeMillis()
        if (stopTerlihat) {
            if (!tombolStopTerlihat) {
                tombolStopTerlihat = true
                stopTerlihatSejak = sekarang
                sidikAwalJalan = ""
                // Catat pesan terakhir sebelum jawaban baru jadi, supaya
                // kedipan Stop tidak memberitahukan pesan lama.
                bacaPesanTerakhir(view) { teks -> sidikAwalJalan = sidik(teks) }
            }
            stopHilangSejak = 0L
        } else if (tombolStopTerlihat) {
            if (stopHilangSejak == 0L) {
                stopHilangSejak = sekarang
            } else if (sekarang - stopHilangSejak >= 6000) {
                val jalanCukupLama = stopHilangSejak - stopTerlihatSejak >= 4000
                tombolStopTerlihat = false
                stopHilangSejak = 0L
                stopTerlihatSejak = 0L
                if (jalanCukupLama) beritahuSelesai(view)
            }
        }
    }

    private fun sidik(teks: String): String =
        if (teks.isBlank()) "" else teks.hashCode().toString()

    /** Kirim notifikasi selesai berisi cuplikan pesan terakhir agent. */
    private fun beritahuSelesai(view: WebView) {
        bacaPesanTerakhir(view) { teks ->
            if (dihancurkan) return@bacaPesanTerakhir
            val bersih = teks.replace(Regex("\\s+"), " ").trim()
            val sidikPesan = sidik(bersih)
            // Tidak ada pesan baru sejak agent mulai jalan: kedipan
            // tombol Stop, bukan kejadian selesai yang asli.
            if (bersih.isNotBlank() && sidikPesan == sidikAwalJalan) return@bacaPesanTerakhir
            val isi = if (bersih.isNotBlank()) {
                if (bersih.length > 400) bersih.take(400).trimEnd() + "…" else bersih
            } else {
                "Agent tampaknya sudah selesai, buka untuk melihat hasilnya"
            }
            // Pesan sama (atau cadangan generik sama) tidak diulang
            // dalam 10 menit, termasuk dari webview lain akun ini.
            val kunciSidik = if (bersih.isNotBlank()) sidikPesan else "generik"
            if (!Notifikasi.klaimKejadian(
                    activity, "selesai_" + akun.id, kunciSidik, 10 * 60 * 1000L
                )
            ) return@bacaPesanTerakhir
            beriTahu("${akun.name} · agent selesai", isi)
        }
    }

    /**
     * Baca pesan terakhir agent dari halaman. Berlapis dari yang paling
     * spesifik: penanda role assistant -> class assistant/agent ->
     * wadah markdown/prose -> article -> paragraf di main. Navigasi,
     * sidebar, header, kolom pesan, dan tombol dibuang. Kandidat
     * terakhir di DOM yang ukurannya wajar yang diambil; wadah raksasa
     * (seluruh riwayat chat) diambil ekornya. Probe BELUM teruji di
     * halaman Muse asli; hasil kosong ditangani pemanggil.
     */
    private fun bacaPesanTerakhir(view: WebView, selesai: (String) -> Unit) {
        val js = """
            (function(){
            function bersih(t){return (t||'').replace(/\s+/g,' ').trim();}
            function terlihat(el){var r=el.getBoundingClientRect();
              if(r.width<40||r.height<10)return false;
              var s=getComputedStyle(el);
              return s.display!=='none'&&s.visibility!=='hidden'&&
                parseFloat(s.opacity||'1')>0.05;}
            function terlarang(el){
              if(el.closest('nav,aside,header,footer,form,button,textarea,'+
                '[contenteditable="true"],[role="navigation"],'+
                '[role="banner"],[role="complementary"]'))return true;
              if(el.querySelector('textarea,[contenteditable="true"]'))return true;
              return false;}
            function layak(el){
              if(terlarang(el)||!terlihat(el))return '';
              var t=bersih(el.innerText||el.textContent);
              if(t.length<20)return '';
              if(/^(kirim|send|stop|berhenti|hentikan|persetujuan|approve|allow)\b/i.test(t))return '';
              return t;}
            var tingkat=[
              '[data-role="assistant"],[data-author="assistant"],'+
                '[data-testid*="assistant" i],[data-message-author-role="assistant"]',
              '[class*="assistant" i],[class*="agent-message" i],'+
                '[class*="bot-message" i]',
              '.markdown-body,.prose,[class*="markdown" i]',
              'main article,main [role="article"],article',
              'main p,main li,main pre'
            ];
            for(var i=0;i<tingkat.length;i++){
              var els=document.querySelectorAll(tingkat[i]);
              var kandidat=[];
              for(var j=0;j<els.length;j++){
                var t=layak(els[j]);
                if(t)kandidat.push(t);
              }
              if(!kandidat.length)continue;
              // Terakhir di DOM, tapi lewati wadah raksasa riwayat chat
              // bila ada kandidat berukuran wajar sesudah/sebelumnya.
              for(var k=kandidat.length-1;k>=0;k--){
                if(kandidat[k].length<=3000)
                  return JSON.stringify({teks:kandidat[k].slice(0,1200)});
              }
              var ekor=kandidat[kandidat.length-1];
              return JSON.stringify({teks:ekor.slice(-1200)});
            }
            return JSON.stringify({teks:''});
            })();
        """.trimIndent()
        view.evaluateJavascript(js) { hasil ->
            val teksJson = runCatching {
                JSONObject("{\"x\":" + (hasil ?: "null") + "}").optString("x")
            }.getOrDefault("")
            val teks = runCatching { JSONObject(teksJson).optString("teks") }
                .getOrDefault("")
            selesai(teks)
        }
    }

    private fun klikTombol(view: WebView, setuju: Boolean) {
        val daftar = if (setuju)
            "['setuju','izinkan','approve','allow','konfirmasi','ya, lanjutkan','lanjutkan']"
        else "['tolak','batalkan','reject','deny','jangan izinkan']"
        val js = "(function(){var daftar=$daftar;" +
            "var tombol=[].slice.call(document.querySelectorAll('button,[role=button]'));" +
            "for(var i=0;i<tombol.length;i++){var el=tombol[i];var r=el.getBoundingClientRect();" +
            "var t=((el.innerText||'')+' '+(el.getAttribute('aria-label')||'')).trim().toLowerCase();" +
            "if(t&&r.width>4&&r.height>4){for(var j=0;j<daftar.length;j++)" +
            "if(t===daftar[j]||t.indexOf(daftar[j])===0){el.click();return 'klik';}}}return '';})();"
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
            "if(b.length>3&&b.length<160&&(/\\d+\\s*%/.test(b)||/reset/i.test(b))&&" +
            "/kuota|sisa|terpakai|usage|limit|reset|kredit|token/i.test(b))hasil.push(b);}" +
            "var email=(teks.match(/[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}/)||[''])[0];" +
            "return JSON.stringify({kuota:hasil.slice(0,3).join(' | '),email:email});})();"
        view.evaluateJavascript(js) { hasil ->
            val teksJson = runCatching {
                JSONObject("{\"x\":" + (hasil ?: "null") + "}").optString("x")
            }.getOrDefault("")
            val o = runCatching { JSONObject(teksJson) }.getOrNull()
                ?: return@evaluateJavascript
            val bersih = o.optString("kuota").replace("\n", " ").trim()
            val email = o.optString("email").trim()
            var berubah = false
            if (bersih.isNotBlank() && bersih != "null") {
                akun.kuotaOtomatis = bersih
                akun.kuotaDicek = System.currentTimeMillis()
                Regex("(\\d{1,3})\\s*%").find(bersih)?.groupValues?.get(1)?.toIntOrNull()
                    ?.let { akun.kuotaPersen = it.coerceIn(0, 100) }
                hitungReset(bersih)?.let { akun.kuotaResetPada = it }
                berubah = true
            }
            if (email.isNotBlank() && email != akun.emailAkun) {
                akun.emailAkun = email
                berubah = true
            }
            if (berubah) {
                val semua = SiteStore.load(activity)
                semua.firstOrNull { it.id == akun.id }?.let {
                    it.kuotaOtomatis = akun.kuotaOtomatis
                    it.kuotaDicek = akun.kuotaDicek
                    it.kuotaPersen = akun.kuotaPersen
                    it.kuotaResetPada = akun.kuotaResetPada
                    it.emailAkun = akun.emailAkun
                }
                SiteStore.save(activity, semua)
                onInfoAkun()
            }
        }
    }

    /** Baca avatar sekarang juga (dari menu akun), abaikan jeda berkala. */
    fun bacaAvatarSekarang(selesai: (Boolean) -> Unit) {
        avatarTerakhirSukses = 0L
        bacaAvatar(webView, selesai, paksa = true)
    }

    /**
     * Baca avatar akun agent dari halaman Muse yang login.
     *
     * Perbaikan v1.3.4 (sidebar profil tidak berubah di HP Baginda Raja):
     * versi lama hanya mencoba sekali di onPageFinished — padahal avatar
     * SPA baru dirender belakangan — dan kegagalan ikut kena throttle
     * 5 menit tanpa retry, jadi avatar tidak pernah tersimpan dan sidebar
     * (penuh maupun mini rail) selalu fallback logo Muse. Sekarang:
     * percobaan tertunda + retry berkala selama belum ada avatar,
     * kandidat <img> DAN background-image, rantai ambil gambar
     * fetch -> canvas crossOrigin -> canvas elemen (taint tidak lagi
     * diam-diam gagal), hasil ditunggu sampai 5 detik.
     * Avatar manual pengguna tidak ditimpa tampilannya (manual menang).
     * Probe BELUM teruji di halaman Muse asli.
     */
    private fun bacaAvatar(
        view: WebView,
        selesai: ((Boolean) -> Unit)? = null,
        paksa: Boolean = false
    ) {
        if (avatarSedangBaca) { selesai?.invoke(false); return }
        val sekarang = System.currentTimeMillis()
        if (!paksa && sekarang - avatarTerakhirSukses < 300000) {
            selesai?.invoke(false); return
        }
        avatarSedangBaca = true
        avatarTerakhirCoba = sekarang
        val js = "(function(){window.__avatarMuse='';" +
            "var kandidat=[];" +
            "function nilai(el,src){if(!src)return;" +
            "var rendah=src.toLowerCase();" +
            "if(/logo|favicon|sprite/.test(rendah))return;" +
            "var r=el.getBoundingClientRect();" +
            "if(r.width<16||r.width>260||r.height<16||r.height>260)return;" +
            "var rasio=r.width/r.height;if(rasio<0.6||rasio>1.6)return;" +
            "var tanda=((el.alt||'')+' '+(el.className||'')+' '+(el.id||'')+' '+" +
            "(el.getAttribute&&el.getAttribute('aria-label')||'')+' '+" +
            "(el.parentElement?(el.parentElement.className||''):''))" +
            ".toLowerCase();" +
            "if(/\\.svg/.test(rendah)&&!/avatar|profile|agent/.test(tanda))return;" +
            "var skor=0;" +
            "if(/avatar|profile|profil|foto|agent|pengguna|user|account/.test(tanda))skor+=10;" +
            "if(/icon|ikon|logo/.test(tanda))skor-=8;" +
            "if(r.top<200)skor+=3;" +
            "try{var br=parseFloat(getComputedStyle(el).borderRadius)||0;" +
            "if(br>=r.width*0.35)skor+=3;}catch(e){}" +
            "if(rasio>0.85&&rasio<1.18)skor+=2;" +
            "if(r.width>=24&&r.width<=110)skor+=2;" +
            "skor+=Math.min(r.width,120)/60;" +
            "kandidat.push({el:el,src:src,skor:skor});}" +
            "var imgs=document.images;" +
            "for(var i=0;i<imgs.length;i++){var im=imgs[i];" +
            "var src=im.currentSrc||im.src||im.getAttribute('data-src')||'';" +
            "if(!src&&im.srcset)src=im.srcset.split(',')[0].trim().split(' ')[0];" +
            "nilai(im,src);}" +
            "var semua=document.querySelectorAll('div,span,a,button');" +
            "for(var j=0;j<semua.length&&j<900;j++){var el=semua[j];" +
            "try{var bg=getComputedStyle(el).backgroundImage||'';" +
            "var m=bg.match(/url\\([\"']?([^\"')]+)[\"']?\\)/);" +
            "if(m)nilai(el,m[1]);}catch(e){}}" +
            "if(!kandidat.length)return 'tidak-ada';" +
            "kandidat.sort(function(a,b){return b.skor-a.skor;});" +
            "var best=kandidat[0],sumber=best.src;" +
            "function selesaiCanvas(gambar){try{" +
            "var c=document.createElement('canvas');c.width=256;c.height=256;" +
            "var g=c.getContext('2d');" +
            "var sisi=Math.min(gambar.naturalWidth,gambar.naturalHeight);" +
            "if(!sisi)return false;" +
            "g.drawImage(gambar,(gambar.naturalWidth-sisi)/2," +
            "(gambar.naturalHeight-sisi)/2,sisi,sisi,0,0,256,256);" +
            "window.__avatarMuse=c.toDataURL('image/jpeg',0.85);return true;" +
            "}catch(e){return false;}}" +
            "function viaCanvas(){var muat=new Image();" +
            "muat.crossOrigin='anonymous';" +
            "muat.onload=function(){if(!selesaiCanvas(muat)&&best.el.tagName==='IMG')" +
            "selesaiCanvas(best.el);};" +
            "muat.onerror=function(){if(best.el.tagName==='IMG')" +
            "selesaiCanvas(best.el);};" +
            "muat.src=sumber;}" +
            "if(sumber.indexOf('data:image')===0){" +
            "window.__avatarMuse=sumber;return 'data';}" +
            "fetch(sumber,{credentials:'include'})" +
            ".then(function(r){if(!r.ok)throw 0;return r.blob();})" +
            ".then(function(b){var fr=new FileReader();" +
            "fr.onload=function(){window.__avatarMuse=fr.result;};" +
            "fr.onerror=function(){viaCanvas();};" +
            "fr.readAsDataURL(b);})" +
            ".catch(function(){viaCanvas();});" +
            "return 'proses';})();"
        view.evaluateJavascript(js, null)
        // Tunggu hasil probe sampai 5 detik (fetch/canvas async).
        var sisaCek = 10
        fun cekHasil() {
            if (dihancurkan) {
                avatarSedangBaca = false; selesai?.invoke(false); return
            }
            view.evaluateJavascript("window.__avatarMuse||''") { hasil ->
                val dataUrl = runCatching {
                    JSONObject("{\"x\":" + (hasil ?: "null") + "}").optString("x")
                }.getOrDefault("")
                val ok = dataUrl.startsWith("data:image") &&
                    AvatarStore.simpanOtomatis(activity, akun.id, dataUrl)
                if (ok) {
                    avatarSedangBaca = false
                    avatarTerakhirSukses = System.currentTimeMillis()
                    onInfoAkun()
                    selesai?.invoke(true)
                } else if (--sisaCek > 0) {
                    penangan.postDelayed({ cekHasil() }, 500)
                } else {
                    avatarSedangBaca = false
                    selesai?.invoke(false)
                }
            }
        }
        penangan.postDelayed({ cekHasil() }, 600)
    }


    /** Ubah teks "reset dalam 2 jam 15 menit" / "resets in 2h 15m" jadi waktu reset. */
    private fun hitungReset(teks: String): Long? {
        val t = teks.lowercase()
        if (!t.contains("reset")) return null
        var menit = 0L
        Regex("(\\d+)\\s*(hari|days?|d)\\b").find(t)?.groupValues?.get(1)?.toLongOrNull()
            ?.let { menit += it * 24 * 60 }
        Regex("(\\d+)\\s*(jam|hours?|hrs?|h)\\b").find(t)?.groupValues?.get(1)?.toLongOrNull()
            ?.let { menit += it * 60 }
        Regex("(\\d+)\\s*(menit|minutes?|mins?|m)\\b").find(t)?.groupValues?.get(1)?.toLongOrNull()
            ?.let { menit += it }
        if (menit <= 0) return null
        return System.currentTimeMillis() + menit * 60000
    }

    /** Sisipkan teks bebas (mis. notebook) ke kolom pesan halaman ini. */
    fun sisipkanTeks(isi: String, label: String) {
        if (isi.isBlank()) {
            Toast.makeText(activity, "$label masih kosong", Toast.LENGTH_LONG).show()
            return
        }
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
            Toast.makeText(activity,
                if (hasil?.contains("ok") == true) "$label tersisip, periksa lalu kirim sendiri"
                else "Kolom pesan tidak ketemu di halaman ini",
                Toast.LENGTH_LONG).show()
        }
    }

    /** Sisipkan isi SKILL.md aktif ke kolom pesan halaman ini. */
    fun sisipkanSkill() {
        val daftar = FiturStore.skillAktif(activity).filter { it.jenis == "skill" }
        if (daftar.isEmpty()) {
            Toast.makeText(activity, "Belum ada Skill aktif, tambah di menu Skill", Toast.LENGTH_LONG).show()
            return
        }
        AlertDialog.Builder(activity)
            .setTitle("Sisipkan Skill ke kolom pesan")
            .setItems(daftar.map { it.nama }.toTypedArray()) { _, which ->
                val isi = FiturStore.isiSkill(activity, daftar[which].id)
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
                    Toast.makeText(activity,
                        if (hasil?.contains("ok") == true) "Skill tersisip, periksa lalu kirim sendiri"
                        else "Kolom pesan tidak ketemu di halaman ini",
                        Toast.LENGTH_LONG).show()
                }
            }
            .show()
    }

    /** Plugin aktif = potongan JavaScript yang disuntik tiap halaman selesai. */
    private fun suntikPlugin(view: WebView) {
        for (plugin in FiturStore.skillAktif(activity).filter { it.jenis == "plugin" }) {
            val isi = FiturStore.isiSkill(activity, plugin.id)
            if (isi.isNotBlank()) view.evaluateJavascript(isi, null)
        }
    }

    private fun beriTahu(judul: String, isi: String, jenis: String? = null) {
        Notifikasi.kirim(activity, judul, isi, akun.id, jenis)
    }
}
