#pragma once
// הגדרות הבקר. הפינים לפי טבלת החיווט (ESP32 DevKit).

// --- אולטרסוני HC-SR04 (ECHO דרך מחלק מתח! 5V -> 3.3V) ---
#define PIN_US_TRIG   25
#define PIN_US_ECHO   26

// --- מנועי רטט (כל אחד דרך טרנזיסטור NPN + דיודה, לא ישירות לפין!) ---
#define PIN_MOTOR_LEFT   27
#define PIN_MOTOR_RIGHT  14
#define PIN_MOTOR_FRONT  13

// --- כפתור (לפין ול־GND, עם INPUT_PULLUP) ---
#define PIN_BUTTON 33

// --- ספי אזהרה (ס"מ). האפליקציה יכולה לשנות דרך config ---
#define DEFAULT_WARN_CM      150   // מתחת לזה: אזהרה (רטט קדמי מהבהב)
#define DEFAULT_DANGER_CM     60   // מתחת לזה: רטט קדמי רציף
#define US_MAX_CM            400   // מעבר לזה: "אין מכשול"

// --- זמנים (מילישניות) ---
#define SENSOR_PERIOD_MS     100   // קריאת אולטרסוני
#define SEND_PERIOD_MS       200   // שליחת sensors לטלפון
#define PING_TIMEOUT_MS     3000   // בלי ping: הטלפון נחשב מנותק
#define WARN_REPEAT_MS      1000   // כל כמה זמן לחזור על אזהרה
#define BUTTON_DEBOUNCE_MS    30
#define BUTTON_LONG_MS      1000
#define BUTTON_SOS_MS       3000

// --- רטט ---
#define DEFAULT_INTENSITY     80   // 0-100
#define PWM_FREQ_HZ         5000
#define PWM_RES_BITS           8

// --- BLE (Nordic UART Service: הטלפון רואה "ערוץ טקסט") ---
#define BLE_NAME      "SmartCane"
#define NUS_SERVICE   "6e400001-b5a3-f393-e0a9-e50e24dcca9e"
#define NUS_RX        "6e400002-b5a3-f393-e0a9-e50e24dcca9e"  // טלפון -> מקל (write)
#define NUS_TX        "6e400003-b5a3-f393-e0a9-e50e24dcca9e"  // מקל -> טלפון (notify)
#define PROTO_VERSION 1
#define FW_VERSION    "0.2.0"
