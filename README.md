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
- Proksi dan zona waktu per akun.
- Impor/ekspor cookie per akun (berkas JSON, format Netscape, atau tempel).
- Persetujuan otomatis per akun (saklar, bawaan mati).
- Relay persetujuan jarak jauh: server contoh di `relay/relay.py`, harus
  menyala terus; keputusan setuju/tolak dari halaman relay diterapkan di
  akun yang sedang terbuka.
- Pantau kuota otomatis dari teks halaman akun yang sudah login, dengan
  catatan kuota manual sebagai cadangan.
- Grup chat multi-akun: satu pesan disiarkan ke semua anggota, balasan
  dipanen ke transkrip grup.
- SKILL.md/plugin: skill disisipkan ke kolom pesan, plugin JavaScript
  disuntik ke halaman akun; keduanya bisa dimatikan per item.
- Cadangan WebDAV dan cadangan terenkripsi (AES-256-GCM, kata sandi
  pengguna) berisi akun + cookie + skill.
- Konteks serah-terima antar akun, cari akun, sematkan akun.

Tampilan v1.2.0: sidebar kecil gelap berisi logo, nama, dan usage tiap
akun; dashboard langsung menampilkan webview akun terpilih. Logo aplikasi
memakai logo bawaan repo desktop lucaisgrowing/muse-switcher.

Catatan jujur: selector tombol persetujuan, probe kuota, dan kolom pesan
grup belum teruji di halaman Muse asli; relay hanya bekerja selagi layar
akun terbuka.

## Bangun ulang
Jalankan `bash build-apk.sh`. Kunci tanda tangan ada di `keystore/`
(cadangan di `keystore/backup/`); jangan hapus, kunci yang sama wajib
dipakai untuk pembaruan berikutnya.
