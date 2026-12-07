"""בדיקת דיוק של מודל: על מאגר מתויג, או ויזואלית על התמונות שצילמנו.

    python evaluate.py --model models/best.pt --data path/to/data.yaml     # מדדים (mAP)
    python evaluate.py --model models/best.pt --images ../tools/fake_cane/samples   # שמירת תמונות עם מסגרות
"""
import argparse

from ultralytics import YOLO


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--model", default="yolov8n.pt")
    ap.add_argument("--data", help="data.yaml למדידת דיוק")
    ap.add_argument("--images", help="תיקיית תמונות לבדיקה ויזואלית")
    ap.add_argument("--conf", type=float, default=0.4)
    args = ap.parse_args()

    model = YOLO(args.model)
    if args.data:
        m = model.val(data=args.data)
        print(f"mAP50: {m.box.map50:.3f}   mAP50-95: {m.box.map:.3f}")
    if args.images:
        model.predict(source=args.images, conf=args.conf, save=True)
        print("התמונות עם המסגרות נשמרו ב־runs/detect/predict*")
    if not args.data and not args.images:
        ap.error("צריך --data או --images")


if __name__ == "__main__":
    main()
