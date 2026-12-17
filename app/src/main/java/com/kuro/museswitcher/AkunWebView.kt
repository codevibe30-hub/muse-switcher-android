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
    private val mintaIzin: (Array<String>) -> Unit = {}
) : FrameLayout(activity) {

    val webView: WebView = WebView(activity)
    var fileCallback: ValueCallback<Array<Uri>>? = null
    var pendingPermission: PermissionRequest? = null

    private val penangan = Handler(Looper.getMainLooper())
    private var relayIdMenunggu: String? = null
    private var relayTerakhirMinta: Long = 0L
    private var kuotaTerakhirCek: Long = 0L
    private var dihancurkan = false

    private val putaranPemantau = object : Runnable {
        override fun run() {
            if (!dihancurkan) periksaPersetujuan(webView)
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
        terapkanProksi(akun.proxy)
        if (muatUrl) webView.loadUrl(akun.url)
        penangan.removeCallbacks(putaranPemantau)
        penangan.postDelayed(putaranPemantau, 3000)
    }

    fun jeda() {
        runCatching { WebViewCompat.getProfile(webView).cookieManager.flush() }
        webView.onPause()
    }

    fun lanjut() { webView.onResume() }

    fun hancurkan() {
        dihancurkan = true
        penangan.removeCallbacks(putaranPemantau)
        runCatching { WebViewCompat.getProfile(webView).cookieManager.flush() }
        (parent as? android.view.ViewGroup)?.removeView(this)
        removeAllViews()
        webView.destroy()
    }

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
                    activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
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
        val js = "(function(){var kataSetuju=['setuju','izinkan','approve','allow','konfirmasi','ya, lanjutkan','lanjutkan'];" +
            "var kataTolak=['tolak','batalkan','reject','deny','jangan izinkan'];" +
            "var tombol=[].slice.call(document.querySelectorAll('button,[role=button]'));" +
            "function cocok(daftar){for(var i=0;i<tombol.length;i++){var t=(tombol[i].innerText||'').trim().toLowerCase();" +
            "if(t&&t.length<40&&daftar.indexOf(t)>=0&&tombol[i].offsetParent!==null)return t;}return '';}" +
            "return JSON.stringify({setuju:cocok(kataSetuju),tolak:cocok(kataTolak)," +
            "judul:(document.title||'').slice(0,120)});})();"
        view.evaluateJavascript(js) { hasil ->
            if (dihancurkan) return@evaluateJavascript
            val teksJson = runCatching {
                JSONObject("{\"x\":" + (hasil ?: "null") + "}").optString("x")
            }.getOrDefault("")
            val o = runCatching { JSONObject(teksJson) }.getOrNull()
                ?: return@evaluateJavascript
            val adaSetuju = o.optString("setuju").isNotBlank()
            if (!adaSetuju) { relayIdMenunggu = null; return@evaluateJavascript }
            if (akun.persetujuanOtomatis) {
                klikTombol(view, setuju = true)
                beriTahu("Persetujuan otomatis", "Akun ${akun.name}: permintaan disetujui sendiri")
                return@evaluateJavascript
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
            if (bersih.isNotBlank() && bersih != "null") {
                akun.kuotaOtomatis = bersih
                akun.kuotaDicek = System.currentTimeMillis()
                val semua = SiteStore.load(activity)
                semua.firstOrNull { it.id == akun.id }?.let {
                    it.kuotaOtomatis = bersih; it.kuotaDicek = akun.kuotaDicek
                }
                SiteStore.save(activity, semua)
            }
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

    private fun beriTahu(judul: String, isi: String) {
        runCatching {
            val nm = activity.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(NotificationChannel(
                "persetujuan", "Persetujuan akun", NotificationManager.IMPORTANCE_HIGH))
            val notif = NotificationCompat.Builder(activity, "persetujuan")
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle(judul)
                .setContentText(isi)
                .setStyle(NotificationCompat.BigTextStyle().bigText(isi))
                .setAutoCancel(true)
                .build()
            nm.notify((System.currentTimeMillis() % 100000).toInt(), notif)
        }
    }
}
