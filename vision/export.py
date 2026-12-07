"""ייצוא המודל לפורמט שרץ בטלפון (או מהר יותר במחשב).

    python export.py --model models/best.pt --format tflite   # אנדרואיד / Flutter
    python export.py --model models/best.pt --format onnx     # מחשב, ריצה מהירה
"""
import argparse

from ultralytics import YOLO


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--model", required=True)
    ap.add_argument("--format", default="tflite", choices=["tflite", "onnx", "coreml"])
    ap.add_argument("--imgsz", type=int, default=320, help="קטן יותר = מהיר יותר בטלפון")
    args = ap.parse_args()
    path = YOLO(args.model).export(format=args.format, imgsz=args.imgsz)
    print(f"נשמר: {path}")


if __name__ == "__main__":
    main()
