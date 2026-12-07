"""מוריד את כל המודלים המוכנים לתיקייה אחת, כדי שיהיו זמינים גם בלי אינטרנט (למשל באולם).

    pip install ultralytics
    python download_models.py                       # לתיקייה vision/models
    python download_models.py --to "C:/AAAopenToClaude/Other/Hackathon/מודלים"

מה יורד:
    yolov8n.pt          כ־6MB    80 סוגים (אדם, רכב...), מהיר
    yolov8s.pt          כ־22MB   אותו דבר, מדויק יותר
    yolov8s-worldv2.pt  כ־26MB   YOLO-World: מזהה לפי מילים ("stairs", "hole")
    + מודל הטקסט של YOLO-World (CLIP), כמה מאות MB, נשמר במטמון של ultralytics

הקבצים לא עולים לגיט (‎*.pt ב־.gitignore). כל אחד מריץ את הסקריפט אצלו.
"""
import argparse
import pathlib
import shutil

MODELS = ["yolov8n.pt", "yolov8s.pt", "yolov8s-worldv2.pt"]


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--to", default=str(pathlib.Path(__file__).parent / "models"))
    args = ap.parse_args()
    dest = pathlib.Path(args.to)
    dest.mkdir(parents=True, exist_ok=True)

    from ultralytics import YOLO, YOLOWorld
    for name in MODELS:
        print(f"⬇️  {name} ...")
        model = YOLOWorld(name) if "world" in name else YOLO(name)   # ultralytics מוריד לבד
        if "world" in name:
            model.set_classes(["stairs", "hole"])   # מכריח הורדה של מודל הטקסט (CLIP) עכשיו
        src = pathlib.Path(name)
        if src.exists() and src.resolve() != (dest / name).resolve():
            shutil.move(str(src), dest / name)
        print(f"✅ {dest / name}")
    print(f"\nהכול ב־{dest}. להרצה: python detect_stream.py --model {dest / 'yolov8n.pt'}")


if __name__ == "__main__":
    main()
