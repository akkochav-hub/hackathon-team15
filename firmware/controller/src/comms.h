#pragma once
// תקשורת עם האפליקציה: WiFi + HTTP (docs/interface.md גרסה 3.1, סעיף 1).
//
// הלוח מתחבר לרשת של לוח המצלמה (SmartCane-CAM) בכתובת קבועה 192.168.4.2,
// ועונה ל:
//   GET /cane?v=<בייט רטט 0-255>
//   -> {"front_cm":120,"up_cm":null,"button":null}
// כל פנייה מפעילה את המנועים לפי v ומחזירה מרחקים ואת לחיצת הכפתור האחרונה.

void commsBegin();
void commsLoop();                        // לקרוא בכל סיבוב של loop
void commsSetFrontCm(int cm);            // -1 = אין מכשול בטווח
void commsSetUpCm(int cm);               // -1 = אין מכשול / אין חיישן
void commsPushButton(const char* kind);  // "short" / "long" / "sos". נשמר עד שהאפליקציה קוראת
unsigned long commsLastRequestMs();      // מתי הגיעה הפנייה האחרונה (0 = עוד לא הגיעה)
