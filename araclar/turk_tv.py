#!/usr/bin/env python3
"""
Türk TV Kanal Tarayıcı
----------------------
- iptv-org'un herkese açık (ücretsiz, resmi kaynaklı) Türkiye listesini indirir
- Her yayın linkini paralel olarak test eder, çalışmayanları eler
- Çalışan kanallarla turk_kanallar.m3u dosyası oluşturur
- İsteğe bağlı: listeyi ev ağında yayınlar ve belirli aralıklarla yeniden tarar,
  böylece TV her zaman güncel/çalışan linkleri alır.

Kullanım:
  python3 turk_tv.py                 # bir kez tara, m3u dosyası yaz
  python3 turk_tv.py --serve         # tara + ağda yayınla + her 6 saatte yeniden tara
  python3 turk_tv.py --serve --port 8080 --interval 3
"""
import argparse
import concurrent.futures as cf
import http.server
import os
import re
import socket
import socketserver
import ssl
import threading
import time
import urllib.parse
import urllib.request

KAYNAKLAR = [
    "https://iptv-org.github.io/iptv/countries/tr.m3u",
    "https://iptv-org.github.io/iptv/languages/tur.m3u",
]
UA = "Mozilla/5.0 (SMART-TV; Linux; Tizen) AppleWebKit/537.36 Chrome/120 Safari/537.36"
BURASI = os.path.dirname(os.path.abspath(__file__))
CIKTI = os.path.join(BURASI, "turk_kanallar.m3u")
CTX = ssl.create_default_context()


# Ücretli (şifreli paket) kanallar: listeye alınmaz
UCRETLI = ["babytv", "disneyjr", "disneyjunior", "disneychannel", "nationalgeographic", "natgeo",
           "bbcfirst", "cartoonnetwork", "kanalddrama", "tivibu", "bein", "ssport", "exxen", "digiturk", "dsmart"]
ENGELLI_SUNUCU = {"saran-live.ercdn.net"}


def anahtar(ad):
    s = re.sub(r"\s*\(.*?\)|\s*\[.*?\]", "", ad).lower()
    s = s.translate(str.maketrans("çğıöşüîâ", "cgiosuia"))
    s = re.sub(r"\b(tv|hd|sd|fhd)\b", "", s)
    return re.sub(r"[^a-z0-9]", "", s)


def ucretli(kanal):
    a = anahtar(kanal["ad"])
    if a == "fx" or any(u in a for u in UCRETLI):
        return True
    return (urllib.parse.urlparse(kanal["url"]).hostname or "") in ENGELLI_SUNUCU


def indir(url, timeout=15, max_bytes=None, headers=None):
    h = {"User-Agent": UA}
    if headers:
        h.update(headers)
    req = urllib.request.Request(url, headers=h)
    with urllib.request.urlopen(req, timeout=timeout, context=CTX) as r:
        data = r.read(max_bytes) if max_bytes else r.read()
        return r.status, data


def m3u_ayristir(metin):
    """#EXTINF satırlarını ve URL'leri (ara #EXTVLCOPT satırlarıyla) çıkarır."""
    kanallar, extinf, opts = [], None, []
    for satir in metin.splitlines():
        satir = satir.strip()
        if satir.startswith("#EXTINF"):
            extinf, opts = satir, []
        elif satir.startswith("#EXTVLCOPT") and extinf:
            opts.append(satir)
        elif satir and not satir.startswith("#") and extinf:
            ad = extinf.rsplit(",", 1)[-1].strip()
            kanallar.append({"extinf": extinf, "opts": opts, "url": satir, "ad": ad})
            extinf = None
    return kanallar


def basliklar(opts):
    h = {}
    for o in opts:
        m = re.match(r"#EXTVLCOPT:http-(referrer|user-agent)=(.*)", o, re.I)
        if m:
            h["Referer" if m.group(1).lower() == "referrer" else "User-Agent"] = m.group(2)
    return h


def test_et(kanal):
    """Link gerçekten yayın veriyor mu? m3u8 ise içeriğini ve ilk segmenti/alt listeyi kontrol eder."""
    url, h = kanal["url"], basliklar(kanal["opts"])
    try:
        durum, veri = indir(url, timeout=10, max_bytes=200_000, headers=h)
        if durum != 200 or not veri:
            return False
        metin = veri[:200_000].decode("utf-8", "ignore")
        if "#EXTM3U" not in metin:
            # m3u8 değilse (ör. doğrudan ts/mp4) veri gelmesi yeterli
            return not metin.lstrip().startswith("<")
        # İlk alt liste / segmenti de dene
        for s in metin.splitlines():
            s = s.strip()
            if s and not s.startswith("#"):
                alt = urllib.parse.urljoin(url, s)
                d2, v2 = indir(alt, timeout=10, max_bytes=2048, headers=h)
                return d2 == 200 and bool(v2)
        return False
    except Exception:
        return False


def tara(isci=32):
    print(f"[{time.strftime('%H:%M:%S')}] Kaynaklar indiriliyor...")
    tum, goruldu = [], set()
    for k in KAYNAKLAR:
        try:
            _, veri = indir(k)
            for kn in m3u_ayristir(veri.decode("utf-8", "ignore")):
                if kn["url"] not in goruldu and not ucretli(kn):
                    goruldu.add(kn["url"])
                    tum.append(kn)
        except Exception as e:
            print(f"  ! {k} alınamadı: {e}")
    print(f"  {len(tum)} link bulundu, test ediliyor...")

    with cf.ThreadPoolExecutor(isci) as ex:
        sonuc = list(ex.map(test_et, tum))
    calisan = [k for k, ok in zip(tum, sonuc) if ok]

    # Aynı isimli kanaldan yalnızca ilk çalışanı tut, alfabetik sırala
    tekil, adlar = [], set()
    for k in calisan:
        anahtar = re.sub(r"\s*\(.*?\)|\s*\[.*?\]", "", k["ad"]).lower()
        if anahtar not in adlar:
            adlar.add(anahtar)
            tekil.append(k)
    tekil.sort(key=lambda k: k["ad"].lower())

    gecici = CIKTI + ".tmp"
    with open(gecici, "w", encoding="utf-8") as f:
        f.write("#EXTM3U\n")
        for k in tekil:
            f.write(k["extinf"] + "\n")
            for o in k["opts"]:
                f.write(o + "\n")
            f.write(k["url"] + "\n")
    os.replace(gecici, CIKTI)
    print(f"  ✓ {len(tekil)} çalışan kanal -> {CIKTI}")
    return tekil


def yerel_ip():
    s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    try:
        s.connect(("8.8.8.8", 80))
        return s.getsockname()[0]
    finally:
        s.close()


def sun(port, aralik_saat):
    os.chdir(BURASI)

    class H(http.server.SimpleHTTPRequestHandler):
        extensions_map = {**http.server.SimpleHTTPRequestHandler.extensions_map,
                          ".m3u": "audio/x-mpegurl"}

        def log_message(self, *a):
            pass

    socketserver.TCPServer.allow_reuse_address = True
    srv = socketserver.ThreadingTCPServer(("0.0.0.0", port), H)
    threading.Thread(target=srv.serve_forever, daemon=True).start()
    print(f"\n📺 TV'ye girilecek liste adresi:  http://{yerel_ip()}:{port}/turk_kanallar.m3u\n")
    while True:
        time.sleep(aralik_saat * 3600)
        try:
            tara()
        except Exception as e:
            print("Tarama hatası:", e)


if __name__ == "__main__":
    p = argparse.ArgumentParser(description="Türk TV kanal link tarayıcı")
    p.add_argument("--serve", action="store_true", help="Listeyi ağda yayınla ve periyodik tara")
    p.add_argument("--port", type=int, default=8080)
    p.add_argument("--interval", type=float, default=6, help="Yeniden tarama aralığı (saat)")
    a = p.parse_args()
    tara()
    if a.serve:
        sun(a.port, a.interval)
