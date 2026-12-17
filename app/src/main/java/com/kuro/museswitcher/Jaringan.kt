package com.kuro.museswitcher

import android.content.Context
import android.util.Base64
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewFeature
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** Klien relay persetujuan + WebDAV + cookie per akun + cadangan penuh. */
object Jaringan {

    data class Hasil(val kode: Int, val isi: String)

    fun http(
        metode: String, alamat: String, isi: ByteArray? = null,
        header: Map<String, String> = emptyMap()
    ): Hasil {
        val conn = URL(alamat).openConnection() as HttpURLConnection
        conn.requestMethod = metode
        conn.connectTimeout = 15000
        conn.readTimeout = 30000
        conn.instanceFollowRedirects = true
        for ((k, v) in header) conn.setRequestProperty(k, v)
        if (isi != null) {
            conn.doOutput = true
            conn.setRequestProperty("Content-Length", isi.size.toString())
            conn.outputStream.use { it.write(isi) }
        }
        val kode = conn.responseCode
        val stream = if (kode in 200..399) conn.inputStream else conn.errorStream
        val teks = stream?.bufferedReader()?.readText() ?: ""
        conn.disconnect()
        return Hasil(kode, teks)
    }

    // ---------- Relay persetujuan jarak jauh ----------
    // Protokol relay (server contoh di folder relay/ repo ini):
    // POST {alamat}/minta   {akun, rincian}        -> {id}
    // GET  {alamat}/keputusan?id=...               -> {keputusan: menunggu|setuju|tolak}
    // Header wajib: X-Token-Relay: <token>
    fun relayMinta(ctx: Context, akun: String, rincian: String): String? {
        val alamat = FiturStore.getRelayAlamat(ctx).trimEnd('/')
        if (alamat.isBlank()) return null
        val body = JSONObject().put("akun", akun).put("rincian", rincian).toString()
        val hasil = http("POST", "$alamat/minta", body.toByteArray(Charsets.UTF_8), mapOf(
            "Content-Type" to "application/json",
            "X-Token-Relay" to FiturStore.getRelayToken(ctx)
        ))
        if (hasil.kode !in 200..299) return null
        return runCatching { JSONObject(hasil.isi).optString("id") }.getOrNull()
            ?.ifBlank { null }
    }

    fun relayKeputusan(ctx: Context, id: String): String {
        val alamat = FiturStore.getRelayAlamat(ctx).trimEnd('/')
        if (alamat.isBlank()) return "menunggu"
        val hasil = http("GET", "$alamat/keputusan?id=$id", null,
            mapOf("X-Token-Relay" to FiturStore.getRelayToken(ctx)))
        if (hasil.kode !in 200..299) return "menunggu"
        return runCatching { JSONObject(hasil.isi).optString("keputusan", "menunggu") }
            .getOrDefault("menunggu")
    }

    // ---------- WebDAV ----------
    private fun headerWebdav(ctx: Context): Map<String, String> {
        val pengguna = FiturStore.getWebdavPengguna(ctx)
        val sandi = FiturStore.getWebdavSandi(ctx)
        if (pengguna.isBlank()) return emptyMap()
        val dasar = Base64.encodeToString("$pengguna:$sandi".toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
        return mapOf("Authorization" to "Basic $dasar")
    }

    fun webdavUnggah(ctx: Context, namaBerkas: String, isi: String): Boolean {
        val alamat = FiturStore.getWebdavAlamat(ctx).trimEnd('/')
        if (alamat.isBlank()) return false
        val hasil = http("PUT", "$alamat/$namaBerkas", isi.toByteArray(Charsets.UTF_8),
            headerWebdav(ctx) + ("Content-Type" to "application/octet-stream"))
        return hasil.kode in 200..299
    }

    fun webdavUnduh(ctx: Context, namaBerkas: String): String? {
        val alamat = FiturStore.getWebdavAlamat(ctx).trimEnd('/')
        if (alamat.isBlank()) return null
        val hasil = http("GET", "$alamat/$namaBerkas", null, headerWebdav(ctx))
        return if (hasil.kode in 200..299) hasil.isi else null
    }

    // ---------- Cookie per akun ----------
    private val DOMAIN_DICOBA = listOf(
        "https://muse.ai/", "https://www.muse.ai/",
        "https://agent.meta.ai/", "https://www.meta.ai/", "https://meta.ai/"
    )

    private fun pengelolaCookie(akunId: String) =
        if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE))
            ProfileStore.getInstance().getOrCreateProfile(akunId).cookieManager else null

    /** Ekspor cookie akun ini (semua domain yang dikenal + alamat akun). */
    fun eksporCookie(akun: Site): String {
        val cm = pengelolaCookie(akun.id)
        val daftar = JSONArray()
        val alamatDicoba = (listOf(akun.url) + DOMAIN_DICOBA).distinct()
        if (cm != null) {
            for (alamat in alamatDicoba) {
                val cookie = runCatching { cm.getCookie(alamat) }.getOrNull()
                if (!cookie.isNullOrBlank()) {
                    daftar.put(JSONObject()
                        .put("alamat", alamat)
                        .put("domain", SiteStore.hostOf(alamat))
                        .put("cookie", cookie))
                }
            }
        }
        return JSONObject()
            .put("aplikasi", "Muse Switcher")
            .put("jenis", "cookie-akun")
            .put("akun", akun.name)
            .put("daftar", daftar)
            .toString(2)
    }

    /**
     * Impor cookie ke akun ini. Menerima: JSON ekspor aplikasi ini,
     * format Netscape (tab), atau teks "nama=nilai; nama2=nilai2".
     * Mengembalikan jumlah cookie yang dipasang.
     */
    fun imporCookie(akun: Site, mentah: String): Int {
        val cm = pengelolaCookie(akun.id) ?: return 0
        var jumlah = 0
        fun pasang(alamat: String, pasangan: String) {
            val bersih = pasangan.trim()
            if (!bersih.contains("=")) return
            cm.setCookie(alamat, "$bersih; Path=/; Secure")
            jumlah++
        }
        val teks = mentah.trim()
        val json = runCatching { JSONObject(teks) }.getOrNull()
        if (json != null && json.has("daftar")) {
            val daftar = json.getJSONArray("daftar")
            for (i in 0 until daftar.length()) {
                val o = daftar.getJSONObject(i)
                val alamat = o.optString("alamat").ifBlank { "https://${o.optString("domain")}/" }
                for (pasangan in o.optString("cookie").split(";")) pasang(alamat, pasangan)
            }
        } else if (teks.contains("\t")) {
            // Netscape: domain, flag, path, secure, expiry, nama, nilai
            for (baris in teks.lines()) {
                if (baris.isBlank() || baris.startsWith("#")) continue
                val kolom = baris.split("\t")
                if (kolom.size >= 7) {
                    val domain = kolom[0].removePrefix(".")
                    pasang("https://$domain/", "${kolom[5]}=${kolom[6]}")
                }
            }
        } else {
            val alamat = akun.url.ifBlank { SiteStore.URL_MUSE }
            for (pasangan in teks.split(";")) pasang(alamat, pasangan)
        }
        cm.flush()
        return jumlah
    }

    // ---------- Cadangan penuh (untuk terenkripsi + WebDAV) ----------
    fun cadanganPenuh(ctx: Context): String {
        val akun = SiteStore.load(ctx)
        val cookiePerAkun = JSONObject()
        for (a in akun) cookiePerAkun.put(a.id, JSONObject(eksporCookie(a)))
        val skillArr = JSONArray()
        for (s in FiturStore.loadSkill(ctx)) skillArr.put(JSONObject()
            .put("nama", s.nama).put("jenis", s.jenis).put("aktif", s.aktif)
            .put("isi", FiturStore.isiSkill(ctx, s.id)))
        val grupArr = JSONArray()
        for (g in FiturStore.loadGrup(ctx)) grupArr.put(JSONObject()
            .put("nama", g.nama).put("anggota", JSONArray(g.anggota)))
        return JSONObject()
            .put("aplikasi", "Muse Switcher")
            .put("jenis", "cadangan-penuh")
            .put("versi", 1)
            .put("akun", JSONObject(SiteStore.toJson(akun)).optJSONArray("akun"))
            .put("cookie", cookiePerAkun)
            .put("skill", skillArr)
            .put("grup", grupArr)
            .put("notebook", FiturStore.getNotebook(ctx))
            .put("avatar", AvatarStore.untukCadangan(ctx, akun))
            .toString(2)
    }

    /** Pulihkan cadangan penuh. Akun ditambah sebagai akun baru + cookie-nya. */
    fun pulihkanCadangan(ctx: Context, mentah: String): String {
        val root = JSONObject(mentah)
        require(root.optString("jenis") == "cadangan-penuh") { "bukan cadangan penuh" }
        val akunBaru = SiteStore.parse(
            JSONObject().put("akun", root.optJSONArray("akun") ?: JSONArray()).toString())
        val semua = SiteStore.load(ctx)
        val cookiePerAkun = root.optJSONObject("cookie") ?: JSONObject()
        var cookieTerpasang = 0
        for (a in akunBaru) {
            val idLama = a.id
            val salinan = a.copy(id = SiteStore.newId())
            semua.add(salinan)
            val cookieJson = cookiePerAkun.optJSONObject(idLama)
            if (cookieJson != null) cookieTerpasang += imporCookie(salinan, cookieJson.toString())
            AvatarStore.pulihkan(ctx, salinan.id,
                root.optJSONObject("avatar")?.optJSONObject(idLama))
        }
        SiteStore.save(ctx, semua)
        var skillMasuk = 0
        val skillArr = root.optJSONArray("skill") ?: JSONArray()
        for (i in 0 until skillArr.length()) {
            val o = skillArr.getJSONObject(i)
            FiturStore.tambahSkill(ctx, o.optString("nama", "Skill"),
                o.optString("jenis", "skill"), o.optString("isi"))
            skillMasuk++
        }
        val notebook = root.optString("notebook")
        if (notebook.isNotBlank()) FiturStore.setNotebook(ctx, notebook)
        return "${akunBaru.size} akun dipulihkan, $cookieTerpasang cookie terpasang, $skillMasuk skill masuk"
    }
}
