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

מקשים בחלון: q ליציאה.
"""

import argparse
import pathlib
import queue
import threading
import time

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


def direction(cx, width):
    if cx < width / 3:
        return "משמאל"
    if cx > 2 * width / 3:
        return "מימין"
    return "לפניך"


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
        """detections: רשימה של (label, he_text, priority). אומר את החשוב ביותר שלא נאמר לאחרונה."""
        now = time.monotonic()
        for label, text, _ in sorted(detections, key=lambda d: d[2]):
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


def analyze(result, width, height, min_conf):
    """הופך תוצאת YOLO לרשימת הודעות."""
    out, boxes = [], []
    names = result.names
    for b in result.boxes:
        label = names[int(b.cls)]
        conf = float(b.conf)
        if label not in LABELS_HE or conf < min_conf:
            continue
        x1, y1, x2, y2 = [float(v) for v in b.xyxy[0].tolist()]
        where = direction((x1 + x2) / 2, width)
        close = is_close((x1, y1, x2, y2), height)
        text = f"{LABELS_HE[label]} {where}" + (", קרוב" if close else "")
        prio = PRIORITY.get(label, DEFAULT_PRIORITY) - (0.5 if close else 0)
        out.append((label, text, prio))
        boxes.append((int(x1), int(y1), int(x2), int(y2), f"{label} {conf:.2f}", close))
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
    args = ap.parse_args()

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

    for name, img in frames_from(args.source):
        now = time.monotonic()
        if not is_folder and now - last_run < args.every:
            continue        # מדלגים על תמונות, כדי לא לפגר אחרי הזרם
        last_run = now

        h, w = img.shape[:2]
        t0 = time.monotonic()
        detections, boxes = [], []
        for model in models:            # כמה מודלים על אותה תמונה, ומאחדים את התוצאות
            result = model(img, conf=args.conf, verbose=False)[0]
            d, b = analyze(result, w, h, args.conf)
            detections += d
            boxes += b
        ms = (time.monotonic() - t0) * 1000
        said = announcer.consider(detections)
        print(f"{name}: {len(detections)} עצמים, {ms:.0f}ms" + (f" -> {said}" if said else ""))

        if not args.no_show:
            for x1, y1, x2, y2, text, close in boxes:
                color = (0, 0, 255) if close else (0, 200, 255)
                cv2.rectangle(img, (x1, y1), (x2, y2), color, 2)
                cv2.putText(img, text, (x1, max(15, y1 - 5)), cv2.FONT_HERSHEY_SIMPLEX, 0.5, color, 1)
            cv2.imshow("SmartCane vision", img)
            if cv2.waitKey(1500 if is_folder else 1) & 0xFF == ord("q"):
                break


if __name__ == "__main__":
    main()
