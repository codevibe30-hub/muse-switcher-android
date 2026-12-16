package com.kuro.museswitcher

import android.util.Base64
import org.json.JSONObject
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Cadangan terenkripsi: kata sandi pengguna -> PBKDF2-SHA256 (210 ribu putaran)
 * -> AES-256-GCM. Berkas hasil berupa JSON berisi garam/iv/data base64.
 */
object Kripto {
    private const val PUTARAN = 210_000

    private fun kunci(sandi: CharArray, garam: ByteArray): SecretKeySpec {
        val spec = PBEKeySpec(sandi, garam, PUTARAN, 256)
        val bytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            .generateSecret(spec).encoded
        return SecretKeySpec(bytes, "AES")
    }

    fun enkripsi(teks: String, sandi: String): String {
        val acak = SecureRandom()
        val garam = ByteArray(16).also { acak.nextBytes(it) }
        val iv = ByteArray(12).also { acak.nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, kunci(sandi.toCharArray(), garam), GCMParameterSpec(128, iv))
        val data = cipher.doFinal(teks.toByteArray(Charsets.UTF_8))
        return JSONObject()
            .put("aplikasi", "Muse Switcher")
            .put("jenis", "cadangan-terenkripsi")
            .put("versi", 1)
            .put("garam", Base64.encodeToString(garam, Base64.NO_WRAP))
            .put("iv", Base64.encodeToString(iv, Base64.NO_WRAP))
            .put("data", Base64.encodeToString(data, Base64.NO_WRAP))
            .toString(2)
    }

    fun dekripsi(berkas: String, sandi: String): String {
        val o = JSONObject(berkas)
        require(o.optString("jenis") == "cadangan-terenkripsi") { "bukan cadangan terenkripsi" }
        val garam = Base64.decode(o.getString("garam"), Base64.DEFAULT)
        val iv = Base64.decode(o.getString("iv"), Base64.DEFAULT)
        val data = Base64.decode(o.getString("data"), Base64.DEFAULT)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, kunci(sandi.toCharArray(), garam), GCMParameterSpec(128, iv))
        return String(cipher.doFinal(data), Charsets.UTF_8)
    }
}
