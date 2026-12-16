# Muse Switcher — versi Android

Versi Android dari gagasan muse-switcher (lucaisgrowing/muse-switcher, MIT),
dibangun ulang untuk Android dengan seluruh antarmuka Bahasa Indonesia.
Basis teknis: Isolat Web (profil WebView terpisah per akun).

## Fitur
- Banyak akun Muse terisolasi: tiap akun satu profil WebView, sesi login
  tidak saling timpa. Login dilakukan sendiri oleh pengguna di tiap akun.
- Ganti akun cepat dari dalam layar akun (tombol Ganti Akun).
- Tambah akun satuan atau bulk banyak akun sekaligus.
- Situs terisolasi kustom tetap bisa ditambah (alamat bebas).
- Proksi per akun (dipasang saat akun dibuka; Android hanya punya satu
  proksi WebView untuk seluruh aplikasi).
- Zona waktu per akun untuk halaman web.
- Catatan kuota per akun (diisi manual; kuota tidak dibaca otomatis).
- Konteks serah-terima: salin konteks akun, atau serahkan ke akun lain.
- Cadangan daftar + pengaturan akun ke berkas (tanpa sesi login), dan impor.
- Cari akun, sematkan akun, urutan akun terakhir dibuka.

## Sengaja tidak dipasang
- Impor/ekspor cookie, persetujuan otomatis, relay persetujuan jarak jauh.
- Grup chat multi-akun dan pantau kuota otomatis: butuh server/relay dan
  pembacaan halaman yang belum teruji; tidak dipura-purakan ada.

## Bangun ulang
Jalankan `bash build-apk.sh`. Kunci tanda tangan ada di `keystore/`
(cadangan di `keystore/backup/`); jangan hapus, kunci yang sama wajib
dipakai untuk pembaruan berikutnya.
