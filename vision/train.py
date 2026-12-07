"""אימון YOLO על מאגר מכשולים (מדרגות, בורות...). מומלץ להריץ ב־Colab עם GPU.

הכנה: מורידים מאגר מ־Roboflow בפורמט YOLOv8 (ראו "מאגרי-תמונות-לזיהוי"),
ומקבלים תיקייה עם data.yaml.

הרצה:
    python train.py --data path/to/data.yaml --epochs 30
התוצאה: runs/detect/train/weights/best.pt  -> מעתיקים ל־models/
"""
import argparse

from ultralytics import YOLO


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--data", required=True, help="קובץ data.yaml של המאגר")
    ap.add_argument("--model", default="yolov8n.pt", help="נקודת התחלה: מודל מוכן קטן")
    ap.add_argument("--epochs", type=int, default=30)
    ap.add_argument("--imgsz", type=int, default=640)
    ap.add_argument("--batch", type=int, default=16)
    args = ap.parse_args()

    model = YOLO(args.model)
    model.train(data=args.data, epochs=args.epochs, imgsz=args.imgsz, batch=args.batch)
    print("סיום. המודל הטוב ביותר: runs/detect/train*/weights/best.pt")


if __name__ == "__main__":
    main()
