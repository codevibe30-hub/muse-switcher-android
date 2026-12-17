package com.kuro.museswitcher

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/** Pengaturan relay + WebDAV, grup chat, dan Skill/plugin. Semua lokal. */
object FiturStore {
    private const val PREFS = "muse_switcher_fitur"

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun getRelayAlamat(ctx: Context) = prefs(ctx).getString("relayAlamat", "") ?: ""
    fun setRelayAlamat(ctx: Context, v: String) = prefs(ctx).edit().putString("relayAlamat", v.trim()).apply()
    fun getRelayToken(ctx: Context) = prefs(ctx).getString("relayToken", "") ?: ""
    fun setRelayToken(ctx: Context, v: String) = prefs(ctx).edit().putString("relayToken", v.trim()).apply()
    fun getRelayAktif(ctx: Context) = prefs(ctx).getBoolean("relayAktif", false)
    fun setRelayAktif(ctx: Context, v: Boolean) = prefs(ctx).edit().putBoolean("relayAktif", v).apply()

    fun getWebdavAlamat(ctx: Context) = prefs(ctx).getString("webdavAlamat", "") ?: ""
    fun setWebdavAlamat(ctx: Context, v: String) = prefs(ctx).edit().putString("webdavAlamat", v.trim()).apply()
    fun getWebdavPengguna(ctx: Context) = prefs(ctx).getString("webdavPengguna", "") ?: ""
    fun setWebdavPengguna(ctx: Context, v: String) = prefs(ctx).edit().putString("webdavPengguna", v.trim()).apply()
    fun getWebdavSandi(ctx: Context) = prefs(ctx).getString("webdavSandi", "") ?: ""
    fun setWebdavSandi(ctx: Context, v: String) = prefs(ctx).edit().putString("webdavSandi", v).apply()

    // ---------- Grup chat multi-akun ----------
    data class Grup(val id: String, var nama: String, val anggota: MutableList<String>)

    fun loadGrup(ctx: Context): MutableList<Grup> {
        val raw = prefs(ctx).getString("grup_json", null) ?: return mutableListOf()
        val out = mutableListOf<Grup>()
        runCatching {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val anggota = mutableListOf<String>()
                val a = o.optJSONArray("anggota") ?: JSONArray()
                for (j in 0 until a.length()) anggota.add(a.getString(j))
                out.add(Grup(o.optString("id").ifBlank { UUID.randomUUID().toString() },
                    o.optString("nama"), anggota))
            }
        }
        return out
    }

    fun saveGrup(ctx: Context, grup: List<Grup>) {
        val arr = JSONArray()
        for (g in grup) arr.put(JSONObject().put("id", g.id).put("nama", g.nama)
            .put("anggota", JSONArray(g.anggota)))
        prefs(ctx).edit().putString("grup_json", arr.toString()).apply()
    }

    fun loadTranskrip(ctx: Context, grupId: String): MutableList<Pair<String, String>> {
        val raw = prefs(ctx).getString("transkrip_$grupId", null) ?: return mutableListOf()
        val out = mutableListOf<Pair<String, String>>()
        runCatching {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                out.add(o.optString("dari") to o.optString("teks"))
            }
        }
        return out
    }

    fun saveTranskrip(ctx: Context, grupId: String, pesan: List<Pair<String, String>>) {
        val arr = JSONArray()
        for ((dari, teks) in pesan.takeLast(200))
            arr.put(JSONObject().put("dari", dari).put("teks", teks))
        prefs(ctx).edit().putString("transkrip_$grupId", arr.toString()).apply()
    }

    // ---------- SKILL.md / plugin ----------
    data class Skill(
        val id: String, var nama: String, var jenis: String, // "skill" atau "plugin"
        var aktif: Boolean = true
    )

    private fun folderSkill(ctx: Context): File =
        File(ctx.filesDir, "skill").apply { mkdirs() }

    fun loadSkill(ctx: Context): MutableList<Skill> {
        val raw = prefs(ctx).getString("skill_json", null) ?: return mutableListOf()
        val out = mutableListOf<Skill>()
        runCatching {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                out.add(Skill(o.optString("id"), o.optString("nama"),
                    o.optString("jenis", "skill"), o.optBoolean("aktif", true)))
            }
        }
        return out
    }

    fun saveSkill(ctx: Context, daftar: List<Skill>) {
        val arr = JSONArray()
        for (s in daftar) arr.put(JSONObject().put("id", s.id).put("nama", s.nama)
            .put("jenis", s.jenis).put("aktif", s.aktif))
        prefs(ctx).edit().putString("skill_json", arr.toString()).apply()
    }

    fun tambahSkill(ctx: Context, nama: String, jenis: String, isi: String): Skill {
        val skill = Skill(UUID.randomUUID().toString(), nama, jenis)
        File(folderSkill(ctx), skill.id + ".txt").writeText(isi)
        val daftar = loadSkill(ctx); daftar.add(skill); saveSkill(ctx, daftar)
        return skill
    }

    fun isiSkill(ctx: Context, id: String): String =
        runCatching { File(folderSkill(ctx), "$id.txt").readText() }.getOrDefault("")

    fun hapusSkill(ctx: Context, id: String) {
        runCatching { File(folderSkill(ctx), "$id.txt").delete() }
        saveSkill(ctx, loadSkill(ctx).filter { it.id != id })
    }

    fun skillAktif(ctx: Context): List<Skill> = loadSkill(ctx).filter { it.aktif }

    // ---------- Notebook Markdown global ----------
    fun getNotebook(ctx: Context): String = prefs(ctx).getString("notebook_md", "") ?: ""
    fun setNotebook(ctx: Context, v: String) = prefs(ctx).edit().putString("notebook_md", v).apply()

    // ---------- Pengaturan umum ----------
    fun getNotifSuara(ctx: Context) = prefs(ctx).getBoolean("notifSuara", true)
    fun setNotifSuara(ctx: Context, v: Boolean) = prefs(ctx).edit().putBoolean("notifSuara", v).apply()
    fun getKeepAliveGlobal(ctx: Context) = prefs(ctx).getBoolean("keepAliveGlobal", false)
    /** Pantau persetujuan/agent selesai di latar (layanan permanen senyap). */
    fun getPantauLatar(ctx: Context) = prefs(ctx).getBoolean("pantauLatar", true)
    fun setPantauLatar(ctx: Context, v: Boolean) = prefs(ctx).edit().putBoolean("pantauLatar", v).apply()
    fun setKeepAliveGlobal(ctx: Context, v: Boolean) = prefs(ctx).edit().putBoolean("keepAliveGlobal", v).apply()
    /** Urutan sidebar: "biasa" (sematan+terakhir) atau "kuota" (sisa terbanyak dulu). */
    fun getUrutan(ctx: Context) = prefs(ctx).getString("urutanAkun", "biasa") ?: "biasa"
    fun setUrutan(ctx: Context, v: String) = prefs(ctx).edit().putString("urutanAkun", v).apply()
}
