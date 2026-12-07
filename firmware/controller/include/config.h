#pragma once
// הגדרות לוח הממשק (ESP32 DevKit). הפינים לפי docs/wiring.md.
// התקשורת לפי docs/interface.md גרסה 3.1.

// --- אולטרסוני HC-SR04 (ECHO דרך מחלק מתח! 5V -> 3.3V) ---
#define PIN_US_TRIG   25
#define PIN_US_ECHO   26

// --- 4 מנועי רטט (כל אחד דרך טרנזיסטור NPN + דיודה, לא ישירות לפין!) ---
#define PIN_MOTOR_FRONT  13
#define PIN_MOTOR_BACK    4
#define PIN_MOTOR_RIGHT  14
#define PIN_MOTOR_LEFT   27

// --- כפתור (לפין ול־GND, עם INPUT_PULLUP) ---
#define PIN_BUTTON 33

// --- הרשת: לוח המצלמה פותח אותה, הלוח הזה מתחבר אליה ---
#define WIFI_SSID   "SmartCane-CAM"
#define WIFI_PASS   "cane1234"
#define BOARD_IP    192, 168, 4, 2     // כתובת קבועה: האפליקציה פונה אליה
#define GATEWAY_IP  192, 168, 4, 1     // לוח המצלמה
#define SUBNET_MASK 255, 255, 255, 0
#define HTTP_PORT   80

// --- עוצמת רטט לכל רמה (0 כבוי, 1 נמוך, 2 בינוני, 3 חזק), באחוזים ---
// ❓ לכייל לפי מה שמורגש ביד.
#define LEVEL_1_PCT  40
#define LEVEL_2_PCT  70
#define LEVEL_3_PCT 100
#define PWM_FREQ_HZ  5000
#define PWM_RES_BITS 8

// --- זמנים (מילישניות) ---
#define SENSOR_PERIOD_MS     100   // קריאת אולטרסוני
#define WATCHDOG_MS         2000   // בלי פנייה מהאפליקציה: מכבים את המנועים
#define BUTTON_DEBOUNCE_MS    30
#define BUTTON_LONG_MS      1000
#define BUTTON_SOS_MS       3000

#define US_MAX_CM  400   // מעבר לזה: "אין מכשול"
#define FW_VERSION "0.3.0"
