# vision – זיהוי מכשולים

רץ על **מחשב נייד** בדמו (בפייתון). במוצר הסופי זה יעבור לטלפון.

```
ESP32-CAM ──WiFi──▶ מחשב: detect_stream.py ──▶ "מדרגות יורדות לפניך, קרוב" 🔊
```

## התקנה
```
pip install -r requirements.txt
```
בהרצה הראשונה ultralytics מוריד לבד את המודל המוכן `yolov8n.pt`.

## הרצה
| מה | פקודה |
|---|---|
| מהמצלמה של המקל (מחוברים לרשת `SmartCane-CAM`) | `python detect_stream.py` |
| ממצלמה מדומה (`tools/fake_cane/fake_camera.py` רץ) | `python detect_stream.py --source http://localhost:8080/stream` |
| ממצלמת הרשת של המחשב | `python detect_stream.py --source 0` |
| מתיקיית תמונות | `python detect_stream.py --source ../tools/fake_cane/samples` |
| עם מודל שאימנו, והקראה בקול | `python detect_stream.py --model models/best.pt --speak` |

**מה הוא עושה:** כל חצי שנייה לוקח תמונה מהזרם ומזהה. לכל עצם מחשב כיוון (משמאל / לפניך / מימין) והאם הוא קרוב. אחר כך אומר את ההודעה החשובה ביותר: ירידות ובורות קודם, אחר כך רכבים, אחר כך אנשים. על אותה הודעה הוא לא חוזר לפני 4 שניות.

## אימון (ב־Colab, בשביל מדרגות ובורות)
המודל המוכן מזהה כבר **אנשים, רכבים, אופניים, ספסלים**. מדרגות ובורות הוא **לא** מכיר, ובשבילם צריך אימון.
1. להוריד מאגר מ־Roboflow בפורמט YOLOv8 (ראו את רשימת המאגרים בתיקיית החומר).
2. `python train.py --data <path>/data.yaml --epochs 30`
3. להעתיק את `runs/detect/train/weights/best.pt` ל־`models/`.
4. לבדוק: `python evaluate.py --model models/best.pt --images ../tools/fake_cane/samples`

## קבצים
| קובץ | מה עושה |
|---|---|
| `detect_stream.py` | **הלב:** זיהוי מהזרם והחלטה מה להגיד |
| `train.py` | אימון על מאגר |
| `evaluate.py` | מדדי דיוק, או תמונות עם מסגרות |
| `export.py` | ייצוא לטלפון (tflite) |
| `models/` | המודל המאומן הסופי |

## מצב
- `detect_stream.py` נבדק עם מודל מדומה, מול מצלמה מדומה ותיקיית תמונות: הקריאה מהזרם, סדר העדיפויות, הכיוון ומניעת החזרות עובדים.
- **עם YOLO אמיתי הוא עוד לא רץ.** אין כאן ultralytics, אז זה הצעד הראשון אצלכם.
- ההקראה בקול (`--speak`) משתמשת בקולות של Windows. ייתכן שאין קול עברי מותקן. בלי `--speak` ההודעות מודפסות.
