#pragma once
// תקשורת BLE עם הטלפון (Nordic UART Service).
// כל הודעה היא שורת JSON שמסתיימת ב־'\n'. הודעה ארוכה מחולקת לכמה חבילות.
void commsBegin();
void commsLoop();                 // מטפל בהודעות שהגיעו מהטלפון
bool commsConnected();            // טלפון מחובר
bool commsAlive();                // מחובר וקיבלנו ping לאחרונה
void commsSendSensors(int frontCm);
void commsSendButton(const char* kind);
void commsSendAlert(const char* kind, int distanceCm);
