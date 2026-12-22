#!/usr/bin/env python3
"""The evsiu Media server's answers evsiu Home needs, made up, for the emulator check in CI. Usage: demo-server.py PORT [CLIP.mp4]
GET /check/set?previews=1 (or signedout=1, =0) changes how it behaves; GET /check/diag returns what the app reported."""
import http.server
import io
import json
import sys

from PIL import Image, ImageDraw, ImageFilter, ImageFont

# title, two sky colours, ground colour
FILMS = [("Quiet Harbor", (24, 44, 92), (236, 142, 88), (12, 18, 34)), ("The Long Orchard", (52, 96, 84), (232, 214, 150), (18, 34, 22)),
         ("Signal North", (16, 20, 48), (96, 160, 214), (8, 12, 24)), ("Paper Lanterns", (74, 22, 58), (240, 108, 96), (26, 8, 22))]
PEOPLE = ["Ana", "Ben", "Kids"]


def art(n: int) -> bytes:
    _, top, low, ground = FILMS[n % len(FILMS)]
    w, h = 1920, 1080
    g = Image.new("RGB", (1, h))
    for y in range(h):
        k = min(1, y / (h * 0.7))
        g.putpixel((0, y), tuple(int(a + (b - a) * k) for a, b in zip(top, low)))
    im = g.resize((w, h))
    d = ImageDraw.Draw(im)
    d.ellipse((1240, 330, 1500, 590), fill=(255, 236, 206))
    im = im.filter(ImageFilter.GaussianBlur(6))
    d = ImageDraw.Draw(im)
    for layer in range(3):
        shade = tuple(int(c * (2.4 - layer * 0.7)) for c in ground)
        y0 = 620 + layer * 110
        pts = [(0, h)] + [(x, y0 + int(70 * ((x * (layer + 3) // 97 * 37 + n * 13) % 100) / 100)) for x in range(0, w + 1, 120)] + [(w, h)]
        d.polygon(pts, fill=shade)
    out = io.BytesIO()
    im.save(out, "JPEG", quality=90)
    return out.getvalue()


def logo(n: int) -> bytes:
    font = ImageFont.load_default(size=150)
    name = FILMS[n][0].upper()
    box = font.getbbox(name)
    im = Image.new("RGBA", (box[2] + 20, box[3] + 20), (0, 0, 0, 0))
    ImageDraw.Draw(im).text((10, 0), name, font=font, fill=(255, 255, 255, 255))
    out = io.BytesIO()
    im.save(out, "PNG")
    return out.getvalue()


ART = [art(n) for n in range(len(FILMS))]
LOGOS = [logo(n) for n in range(2)]
CLIP = open(sys.argv[2], "rb").read() if len(sys.argv) > 2 else b""
SET = {"previews": "0", "signedout": "0"}
DIAG = []


def title(n: int, progress=None) -> dict:
    t = {"id": f"t{n}", "kind": "movie", "title": FILMS[n][0], "year": 2024 + n % 3, "runtimeMin": 104 + n * 9,
         "backdrop": {"kind": "url", "url": f"/api/img/{n}.jpg"}, "badges": ["4K", "Dolby Vision", "Atmos"]}
    if n < len(LOGOS):
        t["logo"] = {"kind": "url", "url": f"/api/img/logo{n}.png"}
    if progress:
        t["user"] = {"progress": progress}
    return t


class Handler(http.server.BaseHTTPRequestHandler):
    def do_GET(self):
        p, _, q = self.path.partition("?")
        if p == "/check/set":
            SET.update(x.split("=") for x in q.split("&"))
            return self.reply(200, b"ok", "text/plain")
        if p == "/check/diag":
            return self.reply(200, ("\n".join(DIAG)).encode(), "text/plain")
        if SET["signedout"] == "1" and p.startswith("/api/") and not p.startswith("/api/img/"):
            return self.reply(401, b'{"error":"Not signed in","code":"session_ended"}', "application/json")
        if p.startswith("/api/preview/") and SET["previews"] == "1" and CLIP:
            if p.endswith("/status"):
                body = {"ready": True, "kind": "youtube", "url": p[: -len("/status")] + "?t=demo", "startSec": 0, "endSec": 20}
                return self.reply(200, json.dumps(body).encode(), "application/json")
            # as the real one: a fragmented MP4 written while it is made, so no length
            self.send_response(200)
            self.send_header("content-type", "video/mp4")
            self.send_header("content-encoding", "identity")
            self.end_headers()
            self.close_connection = True
            try:
                self.wfile.write(CLIP)
            except OSError:
                pass  # the viewer moved on
            return
        if p.startswith("/api/img/logo"):
            return self.reply(200, LOGOS[int(p[len("/api/img/logo")])], "image/png")
        if p == "/api/home":
            body = {"hero": [title(2), title(3)], "rows": [{"id": "continue", "items": [{"title": title(0, 0.4)}, {"title": title(1, 0.7)}]}]}
        elif p == "/api/profiles":
            body = [{"id": f"p{i}", "name": n} for i, n in enumerate(PEOPLE)]
        elif p.startswith("/api/img/"):
            return self.reply(200, ART[int(p.split("/")[-1].split(".")[0])], "image/jpeg")
        else:
            return self.reply(404, b"{}", "application/json")
        self.reply(200, json.dumps(body).encode(), "application/json")

    def do_POST(self):
        DIAG.append(self.rfile.read(int(self.headers.get("content-length", 0))).decode("utf-8", "replace"))
        self.reply(204, b"", "application/json")

    def reply(self, code, data, kind):
        self.send_response(code)
        self.send_header("content-type", kind)
        self.send_header("content-length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)


http.server.ThreadingHTTPServer(("0.0.0.0", int(sys.argv[1])), Handler).serve_forever()
