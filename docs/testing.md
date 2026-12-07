# מדריך בדיקה – שלב אחר שלב

המטרה: לוודא שכל חלק עובד, ולהבין מה הוא עושה. מתחילים בלי חומרה, ומתקדמים לחומרה.
לכל שלב: **פקודה**, ו**מה אמור לקרות**. אם קרה משהו אחר: מעתיקים את השגיאה לקבוצה.

כל הפקודות רצות מטרמינל בתיקיית המאגר (ב־VS Code: ‏Terminal ← New Terminal).

---

## שלב 0: הכנה (פעם אחת לכל מחשב)

| # | פקודה | מה אמור לקרות |
|---|---|---|
| 0.1 | `python --version` | `Python 3.x`. אם נפתחת חנות Microsoft: פייתון לא מותקן. מתקינים Python 3.12 מ־python.org, ומסמנים "Add python.exe to PATH" |
| 0.2 | `python -m pip install -r vision/requirements.txt` | הרבה הורדות (torch כבד, כמה מאות MB). בסוף: `Successfully installed ...` |
| 0.3 | `python -m pip install -r tools/fake_cane/requirements.txt` | `Successfully installed websockets ...` |
| 0.4 | `python vision/download_models.py` | יורדים 3 מודלים ל־`vision/models/`. כל אחד מסומן ✅ |

---

## שלב 1: הזיהוי, בלי חומרה

**1.1 תמונות:** שמים כמה תמונות JPG ב־`tools/fake_cane/samples/` (ראו "רשימת צילום").

**1.2 זיהוי על תיקיית תמונות**
```
python vision/detect_stream.py --source tools/fake_cane/samples --model vision/models/yolov8n.pt
```
**מה אמור לקרות:** נפתח חלון עם כל תמונה למשך שנייה וחצי, מסגרות סביב עצמים, ושני קווים לבנים שמסמנים את נתיב ההליכה. בטרמינל מופיעות הוראות, למשל `🔊 אדם לפניך, סטה שמאלה`.
- מסגרת אדומה: קרוב. כתומה: בדרך. אפורה: לא בדרך, ולכן לא נאמרת.
- אם כתוב "מטושטשת, מדלג" על כל התמונות: מוסיפים `--blur 0`.

**1.3 מצלמה מדומה + זיהוי מהזרם** (שני טרמינלים)
```
python tools/fake_cane/fake_camera.py
```
```
python vision/detect_stream.py --source http://localhost:8080/stream --model vision/models/yolov8n.pt
```
**מה אמור לקרות:** בטרמינל הראשון: `📹 לקוח התחבר לזרם`. בשני: כמו ב־1.2, אבל ברצף. כך עובד הזרם האמיתי מהמצלמה.

**1.4 מדרגות ובורות (YOLO-World)**
```
python vision/detect_stream.py --source tools/fake_cane/samples --model vision/models/yolov8n.pt --world "stairs,hole,curb"
```
**מה אמור לקרות:** על תמונות מדרגות: `🔊 מדרגות לפניך`, או "עצור" כשהן קרובות.

**1.5 איזה מודל הכי טוב**
```
python vision/compare_models.py --images tools/fake_cane/samples
```
**מה אמור לקרות:** טבלה: לכל מודל, כמה זמן לתמונה ומה זוהה. תמונות עם מסגרות ב־`runs/compare/`.

---

## שלב 2: הבקר, בלי חומרה (לצוות האפליקציה)

```
python tools/fake_cane/fake_cane.py --port 8181
```
**מה אמור לקרות:** `🦯 בקר מדומה מאזין בפורט 8181`. כשאפליקציה מתחברת ל־`ws://<IP של המחשב>:8181`, היא מקבלת `hello`, ואז `sensors` כל 0.2 שנייה, ו־`alert` כשה"מכשול" מתקרב. כל `vibrate` שהאפליקציה שולחת מודפס: `📳 רטט: מנוע left, דפוס double`.

---

## שלב 3: המצלמה האמיתית (ESP32-CAM)

| # | מה עושים | מה אמור לקרות |
|---|---|---|
| 3.1 | פותחים את `firmware/camera` ב־VS Code עם PlatformIO, ומעלים ללוח (Upload) | `SUCCESS` |
| 3.2 | פותחים Serial Monitor | `WiFi: SmartCane-CAM / cane1234` ו־`stream: http://192.168.4.1/stream` |
| 3.3 | מחברים את המחשב לרשת `SmartCane-CAM`, ופותחים בדפדפן `http://192.168.4.1` | רואים וידאו חי |
| 3.4 | `python vision/detect_stream.py --model vision/models/yolov8n.pt` | זיהוי חי מהמצלמה האמיתית |

**תקלות נפוצות:**
- `Brownout detector was triggered` ב־Serial: חסר קבל, או שהמתח לא מספיק. ראו `docs/wiring.md`.
- `camera init failed`: כבל המצלמה לא מחובר עד הסוף, או לוח מסוג אחר מ־AI-Thinker.
- וידאו איטי: לשנות ל־`FRAMESIZE_QVGA` ב־`firmware/camera/src/camera.cpp`.

---

## שלב 4: הבקר האמיתי (ESP32 DevKit)

| # | מה עושים | מה אמור לקרות |
|---|---|---|
| 4.1 | חיווט לפי `docs/wiring.md`, **כולל מחלק המתח והטרנזיסטורים** | — |
| 4.2 | פותחים את `firmware/controller` ומעלים | `SUCCESS` |
| 4.3 | Serial Monitor | `[ble] advertising as SmartCane` ו־`SmartCane controller ready`. **בהדלקה: רטט קצר בכל המנועים** |
| 4.4 | יד מול האולטרסוני, פחות מ־150 ס"מ | רטט משולש במנוע הקדמי, חוזר כל שנייה |
| 4.5 | יד במרחק פחות מ־60 ס"מ | רטט קדמי רציף. כשמרחיקים: נעצר |
| 4.6 | לחיצה קצרה / שנייה / 3 שניות על הכפתור | ב־Serial: `button: short` / `long` / `sos`. במצוקה: רטט משולש בכל המנועים |
| 4.7 | בטלפון: אפליקציית **nRF Connect** ← Scan ← `SmartCane` ← Connect | מתחבר |
| 4.8 | ב־nRF Connect: לוחצים על TX (`6e400003...`), ומפעילים התראות | כל 0.2 שנייה מגיעה הודעה `{"type":"sensors",...}` |
| 4.9 | כותבים ל־RX (`6e400002...`) כטקסט: `{"type":"vibrate","motor":"left","pattern":"double"}` ואחריו שורה חדשה | רטט כפול במנוע השמאלי |

---

## שלב 5: הכול ביחד
1. המקל דלוק: הבקר והמצלמה.
2. המחשב מחובר ל־`SmartCane-CAM` ומריץ את `detect_stream.py`.
3. הטלפון מחובר לבקר ב־BLE (האפליקציה, או nRF Connect).
4. הולכים עם המקל מול מכשולים: מכשול קרוב גורם לרטט, ומדרגות או אדם גורמים להוראה בקול מהמחשב.
