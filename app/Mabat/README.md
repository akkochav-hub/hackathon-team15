# מבט 2.9 | Android

אפליקציית הדגמה עצמאית לזיהוי מכשולים ומדרגות, התרעות קוליות בעברית ורטט בטלפון. היא מותקנת בשם מבט עם מזהה il.mabat.demo. אפשר להתקין אותה לצד ISight.

## הדגמה
1. בעלי הרשאת כתיבה יכולים להוריד את Mabat-2.9.apk מטיוטת Mabat 2.9 בעמוד [הגרסאות](https://github.com/akkochav-hub/hackathon-team15/releases). נדרשים Android 8 ומעלה, הרשאת מצלמה ומנוע דיבור התומך בעברית.
2. בהגדרות הפעילו הדגמה בעמידה ולחצו על הפעלה. בדקו כיסא מול מצלמת הטלפון במקום מבוקר. לחיצה על עצירה משחררת את המצלמה.
3. הפעולה ״מה יש סביבי?״ משתמשת בזיהויים מקומיים. אם הוזן מפתח Gemini בהגדרות, לחיצה שולחת תמונה אחת ל־Google. המפתח נשמר בזיכרון התהליך. השתמשו בתמונות שהותר לשתף.
4. אפשר לבחור בהגדרות כתובת JPEG בתצורת HTTP ברשת פרטית, עם תמיכה ב־CORS. המערכת אינה צורכת את נתיבי /detect או /cane של הצוות ואינה מפעילה את מנועי המקל.

הזיהוי ניסיוני. המערכת עלולה לפספס מדרגות, בורות וקירות או להתריע בטעות. אין להסתמך עליה לניווט, לחצייה או להערכת מרחק.

## בנייה ב־Windows
הורידו מאותה טיוטה את Mabat-runtime-2.9.zip. הגדירו JAVA_HOME ל־JDK 17 ואת ANDROID_HOME ל־Android SDK עם platform 35 וכלי build-tools 35.x. הריצו מתוך תיקיית Mabat ב־PowerShell.

~~~powershell
./build.ps1 -RuntimeZip "$HOME/Downloads/Mabat-runtime-2.9.zip"
~~~

הסקריפט בודק את החתימה החישובית של הארכיון ויוצר APK עם מפתח פיתוח מקומי. חתימה שונה מונעת עדכון ישיר של ה־APK המצורף. קובץ ההתקנה המקורי כולל גם server.js ישן שאינו בשימוש והושמט מהבנייה החדשה.

## קוד ותלויות
- Main.java מנהל את WebView, החיישנים, הרטט, הדיבור והגישה ל־Gemini.
- assets/index.html כולל את הממשק, ניתוח התנועה והחלטות ההתרעה. assets/seg.js מריץ סגמנטציה ברקע.
- חבילת הריצה כוללת [TensorFlow.js 4.22](https://github.com/tensorflow/tfjs), [COCO-SSD 2.2.3](https://github.com/tensorflow/tfjs-models/tree/master/coco-ssd) עם SSDLite MobileNet V2, [ONNX Runtime Web 1.17.3](https://github.com/microsoft/onnxruntime), [SegFormer B0 ADE20K](https://huggingface.co/Xenova/segformer-b0-finetuned-ade-512-512) ותמונת הבדיקה Grace Hopper מדוגמאות TensorFlow. לפני הפצה יש לבדוק את רישיונות המודלים, לרבות תנאי NVIDIA לשימוש מחקרי.

SHA-256 של קובץ ההתקנה המקורי

    B3A070651CF8DC1ADE84F2E8A84515809EF12DA499F4A56A6C4AF141307F6729
