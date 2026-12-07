"""זיהוי מכשולים מהמצלמה של המקל – רץ על מחשב נייד.

קורא וידאו מה־ESP32-CAM (או ממצלמה מדומה / מצלמת רשת / תיקיית תמונות),
מריץ YOLO, ומחליט מה להגיד: "אדם לפניך", "רכב מימין, קרוב" וכו'.

הרצה:
    pip install -r requirements.txt
    python detect_stream.py                                   # המצלמה של המקל: http://192.168.4.1/stream
    python detect_stream.py --source http://localhost:8080/stream   # מצלמה מדומה
    python detect_stream.py --source 0                        # מצלמת הרשת של המחשב
    python detect_stream.py --source ../tools/fake_cane/samples   # תיקיית תמונות
    python detect_stream.py --model models/best.pt --speak    # מודל שאימנו + הקראה בקול
    python detect_stream.py --world "stairs,hole,curb"        # + YOLO-World לדברים שהמודל הרגיל לא מכיר
    python detect_stream.py --serve 0                         # בלי כתובת לאפליקציה

מסירה לאפליקציה ISight (docs/interface.md סעיף 3): ההוראה האחרונה זמינה ב־
    http://<המחשב>:8282/detect  ->  {"t":3,"say":"עצור. מדרגות יורדות לפניך","vibe":"stop"}
t עולה בכל הוראה חדשה. vibe הוא שם מצב רטט מהטבלה ב־docs/architecture.md.
הזיהוי לא פונה ללוח הממשק: האפליקציה מחליטה מה להגיד ומה להרטיט.

מקשים בחלון: q ליציאה.
"""

import argparse
import json
import pathlib
import queue
import socket
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

import cv2

# שם מחלקה במודל -> מה אומרים. מחלקות שלא כאן מתעלמים מהן.
# מחלקות COCO (מודל מוכן) + מחלקות מהמאגרים שנאמן עליהם.
LABELS_HE = {
    "person": "אדם",
    "car": "רכב", "bus": "רכב", "truck": "רכב", "motorcycle": "אופנוע",
    "bicycle": "אופניים",
    "bench": "ספסל", "chair": "כיסא", "fire hydrant": "ברז כיבוי",
    "stop sign": "תמרור", "dog": "כלב",
    "stairs": "מדרגות", "upstair": "מדרגות עולות", "downstair": "מדרגות יורדות",
    "hole": "בור", "pole": "עמוד", "fence": "גדר", "bump": "במפר",
    # שמות נפוצים ל־YOLO-World (מה שכותבים ב־--world)
    "staircase": "מדרגות", "downstairs": "מדרגות יורדות", "pothole": "בור",
    "curb": "שפת מדרכה", "step": "מדרגה", "door": "דלת", "wall": "קיר",
    "trash can": "פח", "tree branch": "ענף", "sign": "שלט",
}
# כמה דחוף: מספר נמוך = חשוב יותר
PRIORITY = {"downstair": 0, "downstairs": 0, "hole": 0, "pothole": 0, "curb": 0.5,
            "stairs": 1, "staircase": 1, "step": 1, "upstair": 1, "tree branch": 1.5,
            "car": 2, "bus": 2, "truck": 2, "motorcycle": 2, "bicycle": 2,
            "person": 3}
DEFAULT_PRIORITY = 4
REPEAT_SECONDS = 4      # לא לחזור על אותה הודעה לפני כן

# סוג העצם קובע את ניסוח ההוראה
DROPS = {"downstair", "downstairs", "hole", "pothole", "curb"}
STAIRS_UP = {"stairs", "staircase", "upstair", "step"}
VEHICLES = {"car", "bus", "truck", "motorcycle", "bicycle"}

# נתיב ההליכה: הרצועה האמצעית של התמונה (שבר מהרוחב)
PATH_LEFT, PATH_RIGHT = 0.3, 0.7


def direction(cx, width):
    if cx < width / 3:
        return "משמאל"
    if cx > 2 * width / 3:
        return "מימין"
    return "לפניך"


def in_path(x1, x2, width):
    """האם העצם חוסם את נתיב ההליכה (חופף לרצועה האמצעית)."""
    return x2 > PATH_LEFT * width and x1 < PATH_RIGHT * width


def instruction(label, name, x1, x2, width, close, on_path=True):
    """הופך זיהוי להוראה קצרה שאפשר לפעול לפיה."""
    if not on_path and label not in VEHICLES:      # מוצג רק עם --all
        return f"{name} {direction((x1 + x2) / 2, width)}"
    if label in DROPS:
        return f"עצור. {name} לפניך" if close else f"{name} לפניך, האט"
    if label in STAIRS_UP:
        return f"{name} לפניך"
    if label in VEHICLES:
        return f"זהירות, {name} {direction((x1 + x2) / 2, width)}"
    # מכשול רגיל או אדם: לאן לסטות
    if close:
        return f"עצור. {name} לפניך"
    side = "ימינה" if (x1 + x2) / 2 < width / 2 else "שמאלה"
    return f"{name} לפניך, סטה {side}"


def vibe_for(label, x1, x2, width, close, on_path=True):
    """שם מצב הרטט שמתאים להוראה (docs/architecture.md). None = בלי רטט."""
    if not on_path and label not in VEHICLES:
        return None
    if label in DROPS:
        return "stop" if close else "slow"
    if label in STAIRS_UP or label in VEHICLES:
        return "slow"
    if close:
        return "stop"
    return "veer_right" if (x1 + x2) / 2 < width / 2 else "veer_left"


class DetectServer:
    """כתובת קטנה שהאפליקציה פונה אליה: GET /detect -> ההוראה האחרונה."""

    def __init__(self, port):
        self.state = {"t": 0, "say": None, "vibe": None}
        self.lock = threading.Lock()
        outer = self

        class Handler(BaseHTTPRequestHandler):
            def do_GET(self):
                if self.path.split("?")[0] != "/detect":
                    self.send_error(404, "Only /detect")
                    return
                with outer.lock:
                    body = json.dumps(outer.state, ensure_ascii=False).encode("utf-8")
                self.send_response(200)
                self.send_header("Content-Type", "application/json; charset=utf-8")
                self.send_header("Content-Length", str(len(body)))
                self.end_headers()
                self.wfile.write(body)

            def log_message(self, *args):   # בלי שורה על כל פנייה
                pass

        server = ThreadingHTTPServer(("0.0.0.0", port), Handler)
        threading.Thread(target=server.serve_forever, daemon=True).start()
        print(f"📡 הזיהוי זמין לאפליקציה: http://{local_ip()}:{port}/detect")

    def publish(self, say, vibe):
        with self.lock:
            self.state = {"t": self.state["t"] + 1, "say": say, "vibe": vibe}


def local_ip():
    """הכתובת של המחשב ברשת (בלי לשלוח כלום החוצה)."""
    s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    try:
        s.connect(("10.255.255.255", 1))
        return s.getsockname()[0]
    except OSError:
        return "127.0.0.1"
    finally:
        s.close()


def is_blurry(img, threshold):
    """תמונה מטושטשת (המקל זז מהר): לא שווה לזהות בה."""
    if threshold <= 0:
        return False
    gray = cv2.cvtColor(img, cv2.COLOR_BGR2GRAY)
    return cv2.Laplacian(gray, cv2.CV_64F).var() < threshold


def is_close(box, height):
    """הערכה גסה: עצם שתופס הרבה מהגובה, או שתחתיתו קרובה לתחתית התמונה."""
    x1, y1, x2, y2 = box
    return (y2 - y1) / height > 0.5 or y2 > 0.9 * height


class Announcer:
    """מחליט מה להגיד ומתי, ולא חוזר על עצמו."""

    def __init__(self, speak=False):
        self.last = {}
        self.q = queue.Queue()
        if speak:
            threading.Thread(target=self._speaker, daemon=True).start()
        self.speak = speak

    def _speaker(self):
        import pyttsx3
        engine = pyttsx3.init()
        while True:
            engine.say(self.q.get())
            engine.runAndWait()

    def consider(self, detections):
        """detections: רשימה של (label, he_text, priority, vibe). אומר את החשוב ביותר שלא נאמר לאחרונה."""
        now = time.monotonic()
        for label, text, *_ in sorted(detections, key=lambda d: d[2]):
            if now - self.last.get(text, 0) < REPEAT_SECONDS:
                continue
            self.last[text] = now
            print(f"🔊 {text}")
            if self.speak:
                self.q.put(text)
            return text
        return None


def frames_from(source):
    """מחזיר תמונות אחת אחרי השנייה, מכל סוג מקור."""
    p = pathlib.Path(source)
    if p.is_dir():
        files = sorted(f for f in p.iterdir() if f.suffix.lower() in (".jpg", ".jpeg", ".png"))
        for f in files:
            img = cv2.imread(str(f))
            if img is not None:
                yield f.name, img
        return
    cap = cv2.VideoCapture(int(source) if source.isdigit() else source)
    if not cap.isOpened():
        raise SystemExit(f"לא מצליח לפתוח את המקור: {source}")
    n = 0
    while True:
        ok, img = cap.read()
        if not ok:
            print("הזרם נעצר. מנסה שוב...")
            time.sleep(1)
            cap.release()
            cap = cv2.VideoCapture(int(source) if source.isdigit() else source)
            continue
        n += 1
        yield f"frame {n}", img


def analyze(result, width, height, min_conf, path_only=True):
    """הופך תוצאת YOLO לרשימת הוראות. path_only: להתעלם ממה שלא בנתיב ההליכה."""
    out, boxes = [], []
    names = result.names
    for b in result.boxes:
        label = names[int(b.cls)]
        conf = float(b.conf)
        if label not in LABELS_HE or conf < min_conf:
            continue
        x1, y1, x2, y2 = [float(v) for v in b.xyxy[0].tolist()]
        close = is_close((x1, y1, x2, y2), height)
        on_path = in_path(x1, x2, width)
        boxes.append((int(x1), int(y1), int(x2), int(y2), f"{label} {conf:.2f}", close, on_path))
        # רכבים מדווחים גם מהצד (הם זזים). כל השאר: רק אם בדרך.
        if path_only and not on_path and label not in VEHICLES:
            continue
        text = instruction(label, LABELS_HE[label], x1, x2, width, close, on_path)
        prio = PRIORITY.get(label, DEFAULT_PRIORITY) - (0.5 if close else 0)
        out.append((label, text, prio, vibe_for(label, x1, x2, width, close, on_path)))
    return out, boxes


def main():
    ap = argparse.ArgumentParser(description="זיהוי מכשולים מהמצלמה של המקל")
    ap.add_argument("--source", default="http://192.168.4.1/stream")
    ap.add_argument("--model", default="yolov8n.pt", help="מודל מוכן, או best.pt שאימנו")
    ap.add_argument("--world", default="",
                    help='מודל נוסף, YOLO-World, שמזהה מה שכותבים לו. למשל: "stairs,hole,curb"')
    ap.add_argument("--world-model", default="yolov8s-worldv2.pt")
    ap.add_argument("--conf", type=float, default=0.4)
    ap.add_argument("--every", type=float, default=0.5, help="כל כמה שניות לזהות")
    ap.add_argument("--speak", action="store_true", help="להקריא בקול (pyttsx3)")
    ap.add_argument("--no-show", action="store_true", help="בלי חלון תצוגה")
    ap.add_argument("--all", action="store_true", help="לדווח גם על מה שלא בנתיב ההליכה")
    ap.add_argument("--blur", type=float, default=60,
                    help="סף טשטוש: תמונה מתחתיו נזרקת. 0 = לא לסנן")
    ap.add_argument("--serve", type=int, default=8282,
                    help="פורט לכתובת /detect שהאפליקציה פונה אליה. 0 = בלי")
    args = ap.parse_args()
    server = DetectServer(args.serve) if args.serve else None

    from ultralytics import YOLO
    models = [YOLO(args.model)]
    if args.world:
        from ultralytics import YOLOWorld
        world = YOLOWorld(args.world_model)
        world.set_classes([c.strip() for c in args.world.split(",") if c.strip()])
        models.append(world)
    announcer = Announcer(speak=args.speak)
    is_folder = pathlib.Path(args.source).is_dir()
    last_run = 0.0
    boxes = []          # המסגרות מהזיהוי האחרון: נשארות על המסך עד הזיהוי הבא

    for name, img in frames_from(args.source):
        now = time.monotonic()
        h, w = img.shape[:2]

        # הזיהוי רץ רק כל --every שניות. התצוגה מתעדכנת בכל תמונה,
        # כדי שהחלון ימשיך להגיב (אחרת Windows מסמן אותו "Not Responding").
        if is_folder or now - last_run >= args.every:
            last_run = now
            if is_blurry(img, args.blur):
                print(f"{name}: מטושטשת, מדלג")
            else:
                t0 = time.monotonic()
                detections, boxes = [], []
                for model in models:            # כמה מודלים על אותה תמונה, ומאחדים את התוצאות
                    result = model(img, conf=args.conf, verbose=False)[0]
                    d, b = analyze(result, w, h, args.conf, path_only=not args.all)
                    detections += d
                    boxes += b
                ms = (time.monotonic() - t0) * 1000
                said = announcer.consider(detections)
                if said and server:
                    vibe = next((d[3] for d in detections if d[1] == said), None)
                    server.publish(said, vibe)
                print(f"{name}: {len(detections)} עצמים, {ms:.0f}ms" + (f" -> {said}" if said else ""))

        if not args.no_show:
            x_l, x_r = int(PATH_LEFT * w), int(PATH_RIGHT * w)
            cv2.line(img, (x_l, 0), (x_l, h), (255, 255, 255), 1)    # גבולות נתיב ההליכה
            cv2.line(img, (x_r, 0), (x_r, h), (255, 255, 255), 1)
            for x1, y1, x2, y2, text, close, on_path in boxes:
                color = (0, 0, 255) if close else (0, 200, 255) if on_path else (160, 160, 160)
                cv2.rectangle(img, (x1, y1), (x2, y2), color, 2)
                cv2.putText(img, text, (x1, max(15, y1 - 5)), cv2.FONT_HERSHEY_SIMPLEX, 0.5, color, 1)
            cv2.imshow("SmartCane vision", img)
            if cv2.waitKey(1500 if is_folder else 1) & 0xFF == ord("q"):
                break

if __name__ == "__main__":
    main()
