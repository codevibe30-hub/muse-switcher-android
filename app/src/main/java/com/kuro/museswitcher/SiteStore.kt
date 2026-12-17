package com.kuro.museswitcher

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * Satu akun Muse (atau situs terisolasi kustom). Tiap akun = satu profil
 * WebView sendiri, jadi sesi loginnya tidak saling timpa.
 */
data class Site(
    val id: String,
    var name: String,
    var url: String,
    var proxy: String = "",
    var zonaWaktu: String = "",
    var catatanKuota: String = "",
    var konteks: String = "",
    var disematkan: Boolean = false,
    var terakhirDibuka: Long = 0L,
    var persetujuanOtomatis: Boolean = false,
    var kuotaOtomatis: String = "",
    var kuotaDicek: Long = 0L,
    var kuotaPersen: Int = -1,
    var kuotaResetPada: Long = 0L,
    var emailAkun: String = "",
    var keepAlive: Boolean = false
)

object SiteStore {
    private const val PREFS = "muse_switcher_akun"
    private const val KEY = "akun_json"
    const val URL_MUSE = "https://muse.ai/"

    fun load(ctx: Context): MutableList<Site> {
        val raw = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)
            ?: return mutableListOf()
        return parse(raw)
    }

    fun parse(raw: String): MutableList<Site> {
        val out = mutableListOf<Site>()
        runCatching {
            val root = runCatching { JSONObject(raw) }.getOrNull()
            val arr = root?.optJSONArray("akun") ?: JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                out.add(
                    Site(
                        id = o.optString("id").ifBlank { newId() },
                        name = o.getString("name"),
                        url = o.getString("url"),
                        proxy = o.optString("proxy"),
                        zonaWaktu = o.optString("zonaWaktu"),
                        catatanKuota = o.optString("catatanKuota"),
                        konteks = o.optString("konteks"),
                        disematkan = o.optBoolean("disematkan"),
                        terakhirDibuka = o.optLong("terakhirDibuka"),
                        persetujuanOtomatis = o.optBoolean("persetujuanOtomatis"),
                        kuotaOtomatis = o.optString("kuotaOtomatis"),
                        kuotaDicek = o.optLong("kuotaDicek"),
                        kuotaPersen = o.optInt("kuotaPersen", -1),
                        kuotaResetPada = o.optLong("kuotaResetPada"),
                        emailAkun = o.optString("emailAkun"),
                        keepAlive = o.optBoolean("keepAlive")
                    )
                )
            }
        }
        return out
    }

    /** Cadangan hanya berisi pengaturan akun, TANPA cookie/sesi login. */
    fun toJson(sites: List<Site>): String {
        val arr = JSONArray()
        for (s in sites) {
            arr.put(
                JSONObject()
                    .put("id", s.id).put("name", s.name).put("url", s.url)
                    .put("proxy", s.proxy).put("zonaWaktu", s.zonaWaktu)
                    .put("catatanKuota", s.catatanKuota).put("konteks", s.konteks)
                    .put("disematkan", s.disematkan).put("terakhirDibuka", s.terakhirDibuka)
                    .put("persetujuanOtomatis", s.persetujuanOtomatis)
                    .put("kuotaOtomatis", s.kuotaOtomatis).put("kuotaDicek", s.kuotaDicek)
                    .put("kuotaPersen", s.kuotaPersen).put("kuotaResetPada", s.kuotaResetPada)
                    .put("emailAkun", s.emailAkun).put("keepAlive", s.keepAlive)
            )
        }
        return JSONObject()
            .put("aplikasi", "Muse Switcher")
            .put("versiCadangan", 2)
            .put("akun", arr)
            .toString(2)
    }

    fun save(ctx: Context, sites: List<Site>) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY, toJson(sites)).apply()
    }

    fun newId(): String = UUID.randomUUID().toString()

    fun nextBulkStart(sites: List<Site>, base: String): Int {
        val prefix = base.trim() + " "
        var max = 0
        for (s in sites) {
            if (s.name.startsWith(prefix)) {
                val n = s.name.removePrefix(prefix).trim().toIntOrNull()
                if (n != null && n > max) max = n
            }
        }
        return max + 1
    }

    fun normalizeUrl(raw: String): String {
        var u = raw.trim()
        if (u.isEmpty()) return u
        if (!u.contains("://")) u = "https://$u"
        return u
    }

    fun hostOf(url: String): String =
        runCatching { java.net.URI(url).host ?: url }.getOrDefault(url)
}
