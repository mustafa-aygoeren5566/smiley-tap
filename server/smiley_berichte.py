#!/usr/bin/env python3
"""Smiley Tap: nimmt Fehlerberichte der App an (ZIP) und hebt sie 2 Tage auf.
Läuft lokal auf 127.0.0.1:8097, Caddy leitet /api/smiley* hierher."""
import os, time, re, json, sqlite3
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

DIR = "/var/lib/smiley-berichte"
KEY = open("/etc/smiley-berichte.key").read().strip()
MAX_BYTES = 4 * 1024 * 1024          # ein Bericht höchstens 4 MB
MAX_TOTAL = 300 * 1024 * 1024        # alle zusammen höchstens 300 MB
KEEP_S = 2 * 24 * 3600               # 2 Tage
RATE = {}                            # IP -> [Zeitpunkte]

def cleanup():
    now = time.time(); total = 0
    files = sorted((os.path.join(DIR, f) for f in os.listdir(DIR)), key=os.path.getmtime)
    for p in files:
        if now - os.path.getmtime(p) > KEEP_S: os.remove(p)
    for p in sorted((os.path.join(DIR, f) for f in os.listdir(DIR)), key=os.path.getmtime, reverse=True):
        total += os.path.getsize(p)
        if total > MAX_TOTAL: os.remove(p)

LDB = "/var/lib/gbtap/lizenz.db"
KEY_RE = re.compile(r"^GAMEBOOSTERTAP-\d{4}-\d{4}-\d{4}$")

def ldb():
    os.makedirs(os.path.dirname(LDB), exist_ok=True)
    c = sqlite3.connect(LDB, timeout=10)
    c.execute("CREATE TABLE IF NOT EXISTS keys(key TEXT PRIMARY KEY, notiz TEXT, erstellt INTEGER, geraet TEXT, aktiviert INTEGER, gesperrt INTEGER DEFAULT 0)")
    return c

def lizenz(key, geraet):
    key = (key or "").strip().upper(); geraet = re.sub(r"[^A-Za-z0-9]", "", geraet or "")[:64]
    if not KEY_RE.match(key) or not geraet: return {"ok": False, "grund": "ungueltig"}
    c = ldb()
    try:
        r = c.execute("SELECT geraet, aktiviert, gesperrt FROM keys WHERE key=?", (key,)).fetchone()
        if not r: return {"ok": False, "grund": "ungueltig"}
        if r[2]: return {"ok": False, "grund": "gesperrt"}
        if r[0] and r[0] != geraet: return {"ok": False, "grund": "vergeben"}
        akt = r[1]
        if not r[0]:
            akt = int(time.time()); c.execute("UPDATE keys SET geraet=?, aktiviert=? WHERE key=?", (geraet, akt, key)); c.commit()
        return {"ok": True, "aktiviert": akt}
    finally: c.close()

class H(BaseHTTPRequestHandler):
    def reply(self, code, obj):
        b = json.dumps(obj).encode()
        self.send_response(code); self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(b))); self.end_headers(); self.wfile.write(b)

    def do_POST(self):
        if self.path.startswith("/api/smiley/lizenz"):
            ip = self.headers.get("X-Forwarded-For", self.client_address[0]).split(",")[0].strip()
            now = time.time(); k = "L" + ip
            RATE[k] = [t for t in RATE.get(k, []) if now - t < 3600] + [now]
            if len(RATE[k]) > 30: return self.reply(429, {"ok": False, "grund": "zu viele"})
            n = int(self.headers.get("Content-Length", "0"))
            if n <= 0 or n > 2000: return self.reply(400, {"ok": False, "grund": "ungueltig"})
            try: d = json.loads(self.rfile.read(n))
            except Exception: return self.reply(400, {"ok": False, "grund": "ungueltig"})
            return self.reply(200, lizenz(d.get("key"), d.get("geraet")))
        if not self.path.startswith("/api/smiley/bericht"): return self.reply(404, {"ok": False})
        if self.headers.get("X-Smiley-Key", "") != KEY: return self.reply(403, {"ok": False})
        ip = self.headers.get("X-Forwarded-For", self.client_address[0]).split(",")[0].strip()
        now = time.time()
        RATE[ip] = [t for t in RATE.get(ip, []) if now - t < 3600] + [now]
        if len(RATE[ip]) > 60: return self.reply(429, {"ok": False, "grund": "zu viele"})
        n = int(self.headers.get("Content-Length", "0"))
        if n <= 0 or n > MAX_BYTES: return self.reply(413, {"ok": False})
        data = self.rfile.read(n)
        if data[:2] != b"PK": return self.reply(400, {"ok": False})
        dev = re.sub(r"[^A-Za-z0-9_-]", "", self.headers.get("X-Geraet", "unbekannt"))[:40] or "unbekannt"
        name = time.strftime("%Y%m%d-%H%M%S", time.gmtime()) + f"_{dev}_{int(now*1000)%1000:03d}.zip"
        with open(os.path.join(DIR, name), "wb") as f: f.write(data)
        cleanup()
        self.reply(200, {"ok": True})

    def do_GET(self): self.reply(404, {"ok": False})
    def log_message(self, *a): pass

if __name__ == "__main__":
    os.makedirs(DIR, exist_ok=True); cleanup()
    ThreadingHTTPServer(("127.0.0.1", 8097), H).serve_forever()
