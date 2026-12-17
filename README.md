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
- Kuota per akun + countdown reset, Smart Switch ke akun sisa kuota
  terbanyak, urutan akun menurut kuota (Pengaturan > Umum).
- Deteksi email akun dari halaman yang sudah login.
- Keep-alive WebView per akun atau global (sesi tidak dijeda di latar).
- Notifikasi akun dengan suara (bisa dimatikan): persetujuan, keputusan
  relay, dan deteksi agent selesai; ketuk notifikasi membuka akunnya.
- Notebook Markdown global, disisipkan ke kolom pesan dari dashboard.
- Shortcut akun: tahan ikon aplikasi untuk akun teratas, atau sematkan
  shortcut akun tertentu ke layar utama dari menu akun.
- Cadangan terenkripsi berkas + WebDAV kini ikut membawa notebook.

Fungsi Diehao asli yang belum bisa di Android ini: chat native protokol
langsung, Computer Use, ekstensi Chrome/Edge, kanal WeChat/QQ, dan
proxy pool sing-box penuh.

Notifikasi v1.3.7 (isi pesan, anti-dobel): notifikasi agent selesai
sekarang berisi cuplikan pesan terakhir agent yang dibaca dari halaman
(judul "nama akun · agent selesai"), bukan teks generik. Tombol Stop
harus terlihat terus >=4 detik lalu hilang stabil >=6 detik baru
dihitung selesai, pesan yang sama tidak diberitahukan ulang dalam
10 menit per akun (persisten, termasuk antar-webview akun yang sama),
dan ID notifikasi stabil per akun+judul sehingga notifikasi baru
mengganti yang lama di bilah, tidak menumpuk. Probe pesan terakhir
belum teruji di halaman Muse asli; bila bacaan kosong, teks generik
dipakai sebagai cadangan (tetap anti-dobel).
Avatar v1.3.4 (perbaikan sidebar profil tidak berubah): bacaan avatar
halaman sekarang dicoba tertunda + retry berkala selama belum ada
avatar (avatar SPA muncul belakangan sesudah page-finish), kandidat
<img> dan background-image, rantai ambil fetch/canvas, avatar manual
dari galeri di-decode sampling + rotasi EXIF dan pilihan akunnya
persisten. Avatar tampil di sidebar penuh dan mini rail; logo Muse
bawaan hanya fallback bila avatar kosong.
Avatar v1.3.3: tiap akun di sidebar tampil avatarnya. Tahan akun ->
"Ganti avatar akun" memilih gambar dari galeri (tersimpan per akun,
terkunci, tidak ditimpa bacaan halaman), "Baca avatar dari halaman"
membaca avatar dari halaman Muse akun yang login, "Hapus avatar
manual" kembali ke avatar halaman/logo bawaan. Logo Muse bawaan
tetap jadi fallback. Avatar ikut cadangan berkas dan cadangan penuh
(WebDAV/terenkripsi). Baca avatar dari halaman belum teruji di
halaman Muse asli.
Tampilan v1.3.2: sidebar bisa dikecilkan jadi rail ikon saja (tombol ‹)
atau disembunyikan total (tombol «) supaya webview full; saat sembunyi,
tombol melayang › di tepi kiri memunculkannya lagi. Pilihan mode
terakhir diingat.
Tampilan v1.3.1: sidebar hanya berisi akun dan tombol Atur; semua
menu lain (+ Tambah Akun, Smart Switch, Cari, Catatan, Grup, Skill,
Cadangan) pindah ke dalam halaman Pengaturan.
Tampilan v1.3.0: struktur dan rasa Diehao asli Liquid Glass terang —
panel kaca melayang di atas latar ambient, radius besar, tepi specular
putih — dengan palet ivory/kobalt desktop Muse Switcher sebagai aksen.
Sidebar kecil kaca berisi logo, nama, dan usage tiap akun; dashboard
langsung menampilkan webview akun terpilih dalam bingkai kaca membulat.
Logo aplikasi memakai logo bawaan repo desktop lucaisgrowing/muse-switcher.

Catatan jujur: selector tombol persetujuan, probe kuota, dan kolom pesan
grup belum teruji di halaman Muse asli; relay hanya bekerja selagi layar
akun terbuka.

## Bangun ulang
Jalankan `bash build-apk.sh`. Kunci tanda tangan ada di `keystore/`
(cadangan di `keystore/backup/`); jangan hapus, kunci yang sama wajib
dipakai untuk pembaruan berikutnya.
