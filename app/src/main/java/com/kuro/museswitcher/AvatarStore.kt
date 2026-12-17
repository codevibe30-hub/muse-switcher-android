package com.kuro.museswitcher

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.util.Base64
import org.json.JSONObject
import java.io.File

/**
 * Avatar akun agent per akun (v1.3.3).
 *
 * Dua sumber, urutan tampil: manual (dipilih pengguna dari galeri,
 * terkunci — probe halaman tidak menimpanya) > otomatis (dibaca dari
 * halaman Muse akun yang login) > logo Muse bawaan / huruf awal.
 * Berkas disimpan lokal di filesDir/avatar, kecil (256px JPEG), dan
 * ikut cadangan sebagai base64.
 */
object AvatarStore {
    private fun dir(ctx: Context): File =
        File(ctx.filesDir, "avatar").apply { mkdirs() }

    private fun berkasManual(ctx: Context, id: String) =
        File(dir(ctx), "$id-manual.jpg")

    private fun berkasOtomatis(ctx: Context, id: String) =
        File(dir(ctx), "$id-otomatis.jpg")

    fun adaManual(ctx: Context, id: String): Boolean =
        berkasManual(ctx, id).let { it.exists() && it.length() > 0 }

    fun adaOtomatis(ctx: Context, id: String): Boolean =
        berkasOtomatis(ctx, id).let { it.exists() && it.length() > 0 }

    /** Bitmap avatar yang ditampilkan; null = pakai logo bawaan. */
    fun bitmap(ctx: Context, id: String): Bitmap? {
        val f = when {
            adaManual(ctx, id) -> berkasManual(ctx, id)
            adaOtomatis(ctx, id) -> berkasOtomatis(ctx, id)
            else -> return null
        }
        return runCatching { BitmapFactory.decodeFile(f.absolutePath) }.getOrNull()
    }

    /**
     * Simpan avatar manual dari galeri. Terkunci dari probe halaman.
     * Decode disampling (foto galeri besar tidak OOM/gagal diam-diam)
     * dan rotasi EXIF diterapkan supaya avatar tidak miring.
     */
    fun simpanManual(ctx: Context, id: String, uri: Uri): Boolean {
        val mentah = runCatching {
            val batas = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            ctx.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, batas)
            }
            var sampel = 1
            while (maxOf(batas.outWidth, batas.outHeight) / (sampel * 2) >= 512) {
                sampel *= 2
            }
            val opsi = BitmapFactory.Options().apply { inSampleSize = sampel }
            val bmp = ctx.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, opsi)
            } ?: return@runCatching null
            val orientasi = runCatching {
                ctx.contentResolver.openInputStream(uri)?.use {
                    ExifInterface(it).getAttributeInt(
                        ExifInterface.TAG_ORIENTATION,
                        ExifInterface.ORIENTATION_NORMAL
                    )
                }
            }.getOrNull() ?: ExifInterface.ORIENTATION_NORMAL
            val derajat = when (orientasi) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
            if (derajat == 0f) bmp else Bitmap.createBitmap(
                bmp, 0, 0, bmp.width, bmp.height,
                Matrix().apply { postRotate(derajat) }, true
            )
        }.getOrNull() ?: return false
        return tulis(berkasManual(ctx, id), mentah)
    }

    /** Simpan avatar hasil baca halaman (data URL base64 dari probe JS). */
    fun simpanOtomatis(ctx: Context, id: String, dataUrl: String): Boolean {
        val b64 = dataUrl.substringAfter("base64,", "")
        if (b64.isBlank()) return false
        val bytes = runCatching { Base64.decode(b64, Base64.DEFAULT) }.getOrNull()
            ?: return false
        val mentah = runCatching {
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        }.getOrNull() ?: return false
        return tulis(berkasOtomatis(ctx, id), mentah)
    }

    fun hapusManual(ctx: Context, id: String) {
        runCatching { berkasManual(ctx, id).delete() }
    }

    fun hapusSemua(ctx: Context, id: String) {
        runCatching { berkasManual(ctx, id).delete() }
        runCatching { berkasOtomatis(ctx, id).delete() }
    }

    /** Potong tengah jadi persegi, kecilkan 256px, tulis JPEG. */
    private fun tulis(tujuan: File, mentah: Bitmap): Boolean = runCatching {
        val sisi = minOf(mentah.width, mentah.height)
        val x = (mentah.width - sisi) / 2
        val y = (mentah.height - sisi) / 2
        val persegi = Bitmap.createBitmap(mentah, x, y, sisi, sisi)
        val kecil = if (sisi > 256)
            Bitmap.createScaledBitmap(persegi, 256, 256, true) else persegi
        tujuan.outputStream().use { out ->
            kecil.compress(Bitmap.CompressFormat.JPEG, 85, out)
        }
        true
    }.getOrDefault(false)

    // ---------- Cadangan ----------

    /** Peta avatar semua akun untuk cadangan: id -> {manual, otomatis}. */
    fun untukCadangan(ctx: Context, akun: List<Site>): JSONObject {
        val peta = JSONObject()
        for (a in akun) {
            val isi = JSONObject()
            bacaBase64(berkasManual(ctx, a.id))?.let { isi.put("manual", it) }
            bacaBase64(berkasOtomatis(ctx, a.id))?.let { isi.put("otomatis", it) }
            if (isi.length() > 0) peta.put(a.id, isi)
        }
        return peta
    }

    /** Pulihkan avatar satu akun dari cadangan ke id akun (baru). */
    fun pulihkan(ctx: Context, idBaru: String, isi: JSONObject?) {
        if (isi == null) return
        tulisBase64(berkasManual(ctx, idBaru), isi.optString("manual"))
        tulisBase64(berkasOtomatis(ctx, idBaru), isi.optString("otomatis"))
    }

    private fun bacaBase64(f: File): String? {
        if (!f.exists() || f.length() == 0L) return null
        return runCatching {
            Base64.encodeToString(f.readBytes(), Base64.NO_WRAP)
        }.getOrNull()
    }

    private fun tulisBase64(tujuan: File, b64: String) {
        if (b64.isBlank()) return
        runCatching {
            val bytes = Base64.decode(b64, Base64.DEFAULT)
            val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            if (bmp != null) tulis(tujuan, bmp)
        }
    }
}
