#!/usr/bin/env python3
"""Server relay persetujuan Muse Switcher.

Jalankan di mesin yang menyala terus (mis. VM):
    TOKEN_RELAY=rahasia-anda python3 relay.py 8790

Aplikasi Android mengirim permintaan persetujuan ke POST /minta.
Buka http://alamat-server:8790/?token=rahasia-anda di peramban untuk
memutuskan setuju/tolak; aplikasi mengambil keputusan dari GET /keputusan.
Semua permintaan wajib membawa token (header X-Token-Relay atau ?token=).
Letakkan di belakang HTTPS (reverse proxy) bila diakses dari internet.
"""
import json
import os
import secrets
import sys
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import parse_qs, urlparse

TOKEN = os.environ.get("TOKEN_RELAY", "")
PERMINTAAN = {}  # id -> {akun, rincian, keputusan}


class Penangan(BaseHTTPRequestHandler):
    def log_message(self, *args):
        pass

    def _token_ok(self, query):
        token = self.headers.get("X-Token-Relay") or query.get("token", [""])[0]
        return bool(TOKEN) and secrets.compare_digest(token, TOKEN)

    def _kirim(self, kode, isi, jenis="application/json"):
        data = isi.encode() if isinstance(isi, str) else isi
        self.send_response(kode)
        self.send_header("Content-Type", jenis)
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def do_POST(self):
        parsed = urlparse(self.path)
        query = parse_qs(parsed.query)
        if not self._token_ok(query):
            return self._kirim(401, '{"galat":"token salah"}')
        panjang = int(self.headers.get("Content-Length") or 0)
        body = self.rfile.read(panjang) if panjang else b"{}"
        try:
            data = json.loads(body or b"{}")
        except json.JSONDecodeError:
            data = {}
        if parsed.path == "/minta":
            id_baru = secrets.token_hex(8)
            PERMINTAAN[id_baru] = {
                "akun": str(data.get("akun", ""))[:80],
                "rincian": str(data.get("rincian", ""))[:300],
                "keputusan": "menunggu",
            }
            return self._kirim(200, json.dumps({"id": id_baru}))
        if parsed.path == "/putus":
            id_putus = str(data.get("id", ""))
            keputusan = data.get("keputusan")
            if id_putus in PERMINTAAN and keputusan in ("setuju", "tolak"):
                PERMINTAAN[id_putus]["keputusan"] = keputusan
                return self._kirim(200, '{"ok":true}')
            return self._kirim(404, '{"galat":"tidak ketemu"}')
        return self._kirim(404, '{"galat":"tidak ketemu"}')

    def do_GET(self):
        parsed = urlparse(self.path)
        query = parse_qs(parsed.query)
        if not self._token_ok(query):
            return self._kirim(401, "Token salah", "text/plain; charset=utf-8")
        if parsed.path == "/keputusan":
            id_cari = query.get("id", [""])[0]
            item = PERMINTAAN.get(id_cari)
            keputusan = item["keputusan"] if item else "menunggu"
            return self._kirim(200, json.dumps({"keputusan": keputusan}))
        if parsed.path == "/":
            token = query.get("token", [""])[0]
            baris = []
            for id_item, item in PERMINTAAN.items():
                if item["keputusan"] != "menunggu":
                    continue
                baris.append(
                    f"<div style='border:1px solid #ccc;border-radius:12px;"
                    f"padding:14px;margin:10px 0'><b>{item['akun']}</b>"
                    f"<p>{item['rincian']}</p>"
                    f"<button onclick=\"putus('{id_item}','setuju')\">Setuju</button> "
                    f"<button onclick=\"putus('{id_item}','tolak')\">Tolak</button></div>"
                )
            isi = ("<!doctype html><meta name='viewport' content='width=device-width'>"
                   "<title>Relay Persetujuan Muse Switcher</title>"
                   "<body style='font-family:sans-serif;max-width:560px;margin:24px auto;padding:0 16px'>"
                   "<h2>Permintaan persetujuan</h2>"
                   + ("".join(baris) or "<p>Tidak ada permintaan menunggu.</p>")
                   + f"<script>async function putus(id,keputusan){{"
                     f"await fetch('/putus?token={token}',{{method:'POST',"
                     f"headers:{{'Content-Type':'application/json'}},"
                     f"body:JSON.stringify({{id,keputusan}})}});location.reload();}}</script>")
            return self._kirim(200, isi, "text/html; charset=utf-8")
        return self._kirim(404, '{"galat":"tidak ketemu"}')


if __name__ == "__main__":
    if not TOKEN:
        sys.exit("Isi TOKEN_RELAY dulu, mis. TOKEN_RELAY=rahasia python3 relay.py 8790")
    port = int(sys.argv[1]) if len(sys.argv) > 1 else 8790
    print(f"Relay persetujuan jalan di port {port}")
    ThreadingHTTPServer(("0.0.0.0", port), Penangan).serve_forever()
