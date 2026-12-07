"""לוח ממשק מדומה – מתנהג כמו ה־ESP32 לפי interface.md גרסה 3.1, כדי לפתח את האפליקציה בלי חומרה.

מה הוא עושה:
- עונה ל־GET /cane?v=<בייט רטט>, בדיוק כמו הלוח האמיתי:
  {"front_cm":120,"up_cm":null,"button":null}
- המרחק הקדמי מתחלף כל 5 שניות: דרך פנויה, מכשול רחוק, מכשול קרוב.
- לחיצות כפתור מקלידים כאן בחלון: s = קצרה, l = ארוכה, o = מצוקה, ואז Enter.
  הלחיצה נשמרת עד שהאפליקציה קוראת אותה, ואז מתאפסת (כמו בלוח).
- מדפיס כל שינוי ברטט, למשל "📳 3000  קדמי חזק".
- בטיחות כמו בלוח: אם לא הגיעה פנייה 2 שניות, מדפיס שהמנועים כבו.

הרצה (בלי התקנות, פייתון רגיל):
    python fake_cane.py               # פורט 8181 (8080 תפוס ע"י fake_camera.py)
    python fake_cane.py --port 9000    # פורט אחר

באפליקציה כותבים בכתובת הלוח את הכתובת שמודפסת בהפעלה, למשל http://192.168.1.23:8181
הטלפון והמחשב חייבים להיות על אותה רשת WiFi.
"""

import argparse
import json
import socket
import sys
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import parse_qs, urlparse

SCENARIO_SECONDS = 5
SCENARIOS = [  # (שם, front_cm, up_cm). None = אין מכשול בטווח
    ("דרך פנויה", None, None),
    ("מכשול רחוק", 120, None),
    ("מכשול קרוב", 45, None),
]
WATCHDOG_SECONDS = 2.0
RESERVED = {85, 170, 255}  # 1111, 2222, 3333: שמורים למצב מקומי
MOTORS = ["קדמי", "אחורי", "ימני", "שמאלי"]
LEVELS = ["כבוי", "נמוך", "בינוני", "חזק"]
BUTTON_KEYS = {"s": "short", "l": "long", "o": "sos"}

START = time.monotonic()
lock = threading.Lock()
state = {"vibration": 0, "last_request": None, "button": None, "scenario": None}


def to_code(v: int) -> str:
    return f"{(v >> 6) & 3}{(v >> 4) & 3}{(v >> 2) & 3}{v & 3}"


def describe(v: int) -> str:
    if v == 0:
        return "הכול כבוי"
    code = to_code(v)
    return ", ".join(f"{MOTORS[i]} {LEVELS[int(c)]}" for i, c in enumerate(code) if c != "0")


def current_scenario():
    return SCENARIOS[int((time.monotonic() - START) // SCENARIO_SECONDS) % len(SCENARIOS)]


class Handler(BaseHTTPRequestHandler):
    def do_GET(self):
        url = urlparse(self.path)
        if url.path != "/cane":
            self.send_error(404, "Only /cane")
            return

        name, front, up = current_scenario()
        with lock:
            state["last_request"] = time.monotonic()
            v_raw = parse_qs(url.query).get("v", [None])[0]
            if v_raw is not None and v_raw.isdigit() and 0 <= int(v_raw) <= 255:
                v = int(v_raw)
                if v in RESERVED:
                    print(f"⚠️ האפליקציה שלחה {to_code(v)}: קוד שמור למצב מקומי!")
                if v != state["vibration"]:
                    print(f"📳 {to_code(v)}  {describe(v)}")
                    state["vibration"] = v
            elif v_raw is not None:
                print(f"⚠️ v לא תקין: {v_raw!r}. הרטט לא השתנה")
            if name != state["scenario"]:
                state["scenario"] = name
                print(f"🦯 {name}")
            button, state["button"] = state["button"], None

        body = json.dumps({"front_cm": front, "up_cm": up, "button": button}).encode()
        self.send_response(200)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)
        if button:
            print(f"🔘 נמסרה לחיצה: {button}")

    def log_message(self, *args):  # בלי שורת לוג על כל פנייה (5 בשנייה)
        pass


def watchdog():
    """כמו בלוח: 2 שניות בלי פנייה → המנועים כבים."""
    while True:
        time.sleep(0.2)
        with lock:
            last = state["last_request"]
            if last and state["vibration"] and time.monotonic() - last > WATCHDOG_SECONDS:
                print("🛑 אין פנייה 2 שניות: המנועים כבו")
                state["vibration"] = 0


def keyboard():
    """s / l / o ואז Enter = לחיצה קצרה / ארוכה / מצוקה."""
    for line in sys.stdin:
        kind = BUTTON_KEYS.get(line.strip().lower())
        if kind:
            with lock:
                state["button"] = kind
            print(f"🔘 לחיצה {kind}: תימסר בפנייה הבאה")
        elif line.strip():
            print("מקשים: s = קצרה, l = ארוכה, o = מצוקה")


def local_ip() -> str:
    """הכתובת של המחשב ברשת (בלי לשלוח כלום החוצה)."""
    s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    try:
        s.connect(("10.255.255.255", 1))
        return s.getsockname()[0]
    except OSError:
        return "127.0.0.1"
    finally:
        s.close()


def main():
    ap = argparse.ArgumentParser(description="לוח ממשק מדומה (HTTP, ‏interface.md 3.1)")
    ap.add_argument("--port", type=int, default=8181)
    args = ap.parse_args()

    server = ThreadingHTTPServer(("0.0.0.0", args.port), Handler)
    threading.Thread(target=watchdog, daemon=True).start()
    threading.Thread(target=keyboard, daemon=True).start()
    print(f"🦯 לוח מדומה פועל. באפליקציה כותבים: http://{local_ip()}:{args.port}")
    print("   בדיקה בדפדפן במחשב: http://localhost:%d/cane?v=192" % args.port)
    print("   לחיצות: s = קצרה, l = ארוכה, o = מצוקה, ואז Enter")
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        print("\nביי")


if __name__ == "__main__":
    main()
