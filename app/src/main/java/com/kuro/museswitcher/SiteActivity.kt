package com.kuro.museswitcher

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.webkit.PermissionRequest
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
import androidx.webkit.WebViewFeature

/**
 * Layar akun layar penuh. Dashboard utama sudah menampilkan webview akun
 * terpilih langsung; layar ini tetap ada untuk jalur buka penuh.
 * Isolasi sesi: profil WebView per akun, lihat AkunWebView.
 */
class SiteActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_ID = "site_id"
        const val EXTRA_NAME = "site_name"
        const val EXTRA_URL = "site_url"
        /** Shortcut layar utama: tampilkan webview saja, tanpa bar/sidebar/nav. */
        const val EXTRA_HANYA_WEBVIEW = "hanya_webview"

        fun clearProfile(ctx: Context, siteId: String) {
            runCatching {
                if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
                    ProfileStore.getInstance().deleteProfile(siteId)
                }
            }
        }
    }

    private var akunWeb: AkunWebView? = null
    private lateinit var progress: ProgressBar
    private var siteId: String = ""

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
        val req = akunWeb?.pendingPermission ?: return@registerForActivityResult
        akunWeb?.pendingPermission = null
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

        val akun = SiteStore.load(this).firstOrNull { it.id == siteId }
            ?: Site(siteId, siteName, siteUrl)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Design.PANEL_BG)
        }

        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Design.PANEL_BG)
            setPadding(dp(8f), dp(8f), dp(8f), dp(8f))
        }
        bar.addView(tombolBar("‹  Kembali", Design.PRIMARY, Design.PRIMARY_SOFT) { finish() })
        bar.addView(
            Design.text(this, siteName, 15f, Design.TEXT_MAIN, android.graphics.Typeface.BOLD).apply {
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                setPadding(dp(10f), 0, dp(10f), 0)
            },
            LinearLayout.LayoutParams(0, -2, 1f)
        )
        bar.addView(tombolBar("Skill", Design.TEXT_SUB, Design.PANEL_SUBTLE) {
            akunWeb?.sisipkanSkill()
        })
        bar.addView(tombolBar("Ganti Akun", Color.WHITE, Design.PRIMARY) { showGantiAkun() })
        bar.addView(tombolBar("Muat Ulang", Design.TEXT_SUB, Design.PANEL_SUBTLE) {
            akunWeb?.webView?.reload()
        })
        val hanyaWebview = intent.getBooleanExtra(EXTRA_HANYA_WEBVIEW, false)
        if (!hanyaWebview) {
            root.addView(bar)
            root.addView(View(this).apply { setBackgroundColor(Design.BORDER) },
                LinearLayout.LayoutParams(-1, dp(1f)))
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
        if (!hanyaWebview) root.addView(progress, LinearLayout.LayoutParams(-1, dp(3f)))

        var overlay: android.widget.ImageView? = null
        val penangan = android.os.Handler(android.os.Looper.getMainLooper())
        val web = AkunWebView(
            this, akun,
            onProgress = { p ->
                progress.progress = p
                progress.visibility = if (p in 1..99) View.VISIBLE else View.GONE
            },
            mintaBerkas = { intent -> filePicker.launch(intent) },
            mintaIzin = { izin -> runtimePerms.launch(izin) },
            onHalamanSiap = {
                penangan.postDelayed({
                    overlay?.let { img ->
                        img.animate().alpha(0f).setDuration(200).withEndAction {
                            (img.parent as? android.view.ViewGroup)?.removeView(img)
                        }.start()
                    }
                    overlay = null
                }, 700)
            }
        )
        akunWeb = web
        val frame = FrameLayout(this)
        frame.addView(web, FrameLayout.LayoutParams(-1, -1))
        // Snapshot halaman terakhir langsung tampil selagi halaman asli
        // dimuat, bukan layar putih pemanasan.
        AkunWebView.bacaSnapshot(this, akun.id)?.let { bmp ->
            val img = android.widget.ImageView(this).apply {
                setImageBitmap(bmp)
                scaleType = android.widget.ImageView.ScaleType.FIT_XY
                contentDescription = "Halaman terakhir ${akun.name}"
            }
            overlay = img
            frame.addView(img, FrameLayout.LayoutParams(-1, -1))
            penangan.postDelayed({
                (img.parent as? android.view.ViewGroup)?.removeView(img)
            }, 12000)
        }
        if (hanyaWebview) frame.addView(progress, FrameLayout.LayoutParams(-1, dp(3f)))
        root.addView(frame, LinearLayout.LayoutParams(-1, 0, 1f))

        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            root.setPadding(0, bars.top, 0, bars.bottom)
            insets
        }
        setContentView(root)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                val wv = akunWeb?.webView
                if (wv != null && wv.canGoBack()) wv.goBack() else finish()
            }
        })

        if (savedInstanceState == null) web.mulai()
        else {
            web.mulai(muatUrl = false)
            web.webView.restoreState(savedInstanceState)
        }
    }

    private fun dp(v: Float): Int = Design.dp(this, v)

    private fun tombolBar(teks: String, warnaTeks: Int, warnaLatar: Int, aksi: () -> Unit) =
        Design.centerText(this, teks, 13f, warnaTeks, android.graphics.Typeface.BOLD).apply {
            background = Design.pill(this@SiteActivity, warnaLatar,
                if (warnaLatar == Design.PANEL_SUBTLE) Design.BORDER else null)
            setPadding(dp(12f), dp(8f), dp(12f), dp(8f))
            isClickable = true
            setOnClickListener { aksi() }
            val p = LinearLayout.LayoutParams(-2, -2)
            p.leftMargin = dp(6f)
            layoutParams = p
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

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        akunWeb?.webView?.saveState(outState)
    }

    override fun onPause() {
        super.onPause()
        akunWeb?.jeda()
    }

    override fun onResume() {
        super.onResume()
        akunWeb?.lanjut()
    }

    override fun onDestroy() {
        akunWeb?.hancurkan()
        akunWeb = null
        super.onDestroy()
    }
}
