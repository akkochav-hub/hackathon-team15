#pragma once
// הגדרות המקל. הפינים הם placeholder עד שהחומרה תיקבע.

// --- פינים ---
#define PIN_FRONT_TRIG   12
#define PIN_FRONT_ECHO   13
#define PIN_HEAD_TRIG    14
#define PIN_HEAD_ECHO    15
#define PIN_VIBRATION     2
#define PIN_BUTTON        4

// --- ספי אזהרה (ס"מ), ברירת מחדל. האפליקציה יכולה לשנות דרך config ---
#define DEFAULT_FRONT_WARN_CM  120
#define DEFAULT_HEAD_WARN_CM   150
#define DEFAULT_DROP_WARN_CM    15

// --- זמנים (מילישניות) ---
#define SENSORS_PERIOD_MS     100   // כ־10 פעמים בשנייה
#define FRAME_PERIOD_MS       500   // כ־2 פעמים בשנייה
#define PING_TIMEOUT_MS      3000   // בלי ping: מצב עצמאי
#define BUTTON_LONG_MS       1000
#define BUTTON_SOS_MS        3000

// --- תקשורת ---
#define WS_PORT 81
#define MDNS_NAME "cane"           // cane.local
#define PROTO_VERSION 1

// --- רשת: בקובץ secrets.h (לא עולה לגיט). דוגמה:
//   #define WIFI_SSID "my-phone-hotspot"
//   #define WIFI_PASS "password"
