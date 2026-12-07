"""מצלמה מדומה – מתנהגת כמו ה־ESP32-CAM, בלי חומרה.

מזרימה את התמונות שבתיקיית samples בלולאה, באותן כתובות כמו המצלמה האמיתית:
    http://localhost:8080/stream   וידאו רציף (MJPEG)
    http://localhost:8080/capture  תמונה בודדת
    http://localhost:8080/         צפייה בדפדפן

ככה אפשר לפתח ולבדוק את זיהוי המכשולים (vision/detect_stream.py) כבר עכשיו.

הרצה (בלי התקנות, רק Python):
    python fake_camera.py                 # 2 תמונות בשנייה
    python fake_camera.py --fps 5 --port 8080
"""

import argparse
import itertools
import pathlib
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

SAMPLES = pathlib.Path(__file__).parent / "samples"


def load_frames():
    files = sorted(p for p in SAMPLES.glob("*") if p.suffix.lower() in (".jpg", ".jpeg"))
    return [(p.name, p.read_bytes()) for p in files]


class Handler(BaseHTTPRequestHandler):
    frames = []
    fps = 2.0
    _lock = threading.Lock()
    _cycle = None

    @classmethod
    def next_frame(cls):
        with cls._lock:
            return next(cls._cycle)

    def log_message(self, *_):
        pass

    def do_GET(self):
        if self.path.startswith("/stream"):
            self.send_response(200)
            self.send_header("Content-Type", "multipart/x-mixed-replace;boundary=frame")
            self.send_header("Access-Control-Allow-Origin", "*")
            self.end_headers()
            print(f"📹 לקוח התחבר לזרם: {self.client_address[0]}")
            try:
                while True:
                    name, jpeg = self.next_frame()
                    self.wfile.write(b"\r\n--frame\r\nContent-Type: image/jpeg\r\n"
                                     + f"Content-Length: {len(jpeg)}\r\n\r\n".encode() + jpeg)
                    self.wfile.flush()
                    time.sleep(1 / self.fps)
            except (BrokenPipeError, ConnectionResetError, ConnectionAbortedError):
                print("📹 לקוח התנתק")
        elif self.path.startswith("/capture"):
            name, jpeg = self.next_frame()
            self.send_response(200)
            self.send_header("Content-Type", "image/jpeg")
            self.send_header("Content-Length", str(len(jpeg)))
            self.end_headers()
            self.wfile.write(jpeg)
        else:
            page = b"<html><body style='margin:0;background:#000'><img src='/stream' style='width:100%'></body></html>"
            self.send_response(200)
            self.send_header("Content-Type", "text/html")
            self.send_header("Content-Length", str(len(page)))
            self.end_headers()
            self.wfile.write(page)


def main():
    ap = argparse.ArgumentParser(description="מצלמה מדומה")
    ap.add_argument("--port", type=int, default=8080)
    ap.add_argument("--fps", type=float, default=2.0)
    args = ap.parse_args()

    frames = load_frames()
    if not frames:
        print(f"אין תמונות ב־{SAMPLES}. שימו שם קובצי JPG (ראו רשימת הצילום) ונסו שוב.")
        return
    Handler.frames, Handler.fps = frames, args.fps
    Handler._cycle = itertools.cycle(frames)
    print(f"📷 מצלמה מדומה: {len(frames)} תמונות, {args.fps} בשנייה")
    print(f"   זרם: http://localhost:{args.port}/stream")
    ThreadingHTTPServer(("0.0.0.0", args.port), Handler).serve_forever()


if __name__ == "__main__":
    try:
        main()
    except KeyboardInterrupt:
        print("\nביי")
