"""השוואה בין מודלים על אותן תמונות: מה כל אחד מזהה, וכמה זמן לוקח.

    python compare_models.py --images ../tools/fake_cane/samples
    python compare_models.py --images ../tools/fake_cane/samples --models yolov8n.pt yolov8s.pt models/best.pt \\
        --world "stairs,hole,curb,person,car"

בסוף: טבלה לכל מודל (זמן ממוצע, כמה זוהה מכל סוג), ותמונות עם מסגרות ב־runs/compare/<מודל>/.
"""
import argparse
import collections
import pathlib
import time

import cv2


def load(name, world_classes):
    from ultralytics import YOLO, YOLOWorld
    if "world" in name:
        m = YOLOWorld(name)
        m.set_classes(world_classes)
        return m
    return YOLO(name)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--images", required=True)
    ap.add_argument("--models", nargs="+", default=["yolov8n.pt", "yolov8s.pt"])
    ap.add_argument("--world", default="stairs,hole,curb,person,car",
                    help="אם לא ריק: מוסיף גם את yolov8s-worldv2.pt עם המחלקות האלה")
    ap.add_argument("--conf", type=float, default=0.35)
    args = ap.parse_args()

    files = sorted(p for p in pathlib.Path(args.images).iterdir()
                   if p.suffix.lower() in (".jpg", ".jpeg", ".png"))
    if not files:
        raise SystemExit("אין תמונות בתיקייה")
    names = list(args.models)
    world_classes = [c.strip() for c in args.world.split(",") if c.strip()]
    if world_classes:
        names.append("yolov8s-worldv2.pt")

    summary = []
    for name in names:
        model = load(name, world_classes)
        out = pathlib.Path("runs/compare") / pathlib.Path(name).stem
        out.mkdir(parents=True, exist_ok=True)
        counts, times = collections.Counter(), []
        model(cv2.imread(str(files[0])), verbose=False)   # חימום, כדי שהזמן הראשון לא יעוות
        for f in files:
            img = cv2.imread(str(f))
            t0 = time.monotonic()
            r = model(img, conf=args.conf, verbose=False)[0]
            times.append((time.monotonic() - t0) * 1000)
            for b in r.boxes:
                counts[r.names[int(b.cls)]] += 1
            cv2.imwrite(str(out / f.name), r.plot())
        avg = sum(times) / len(times)
        summary.append((name, avg, counts))
        print(f"\n== {name}: {avg:.0f}ms לתמונה ==")
        for label, n in counts.most_common(10):
            print(f"   {label}: {n}")

    print("\n===== סיכום =====")
    for name, avg, counts in summary:
        top = ", ".join(f"{k}:{v}" for k, v in counts.most_common(5)) or "כלום"
        print(f"{name:28s} {avg:6.0f}ms   {top}")
    print("\nהתמונות עם המסגרות: runs/compare/")


if __name__ == "__main__":
    main()
