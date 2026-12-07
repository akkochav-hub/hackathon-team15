#pragma once
// גודל "תמונה" מדומה. JPEG של 320x240 באיכות בינונית הוא בערך 10-20KB.
#define FRAME_BYTES 15000

// קצב יעד. 0 = מהר ככל האפשר (בודק את הגבול). 2 = הקצב שתכננו.
#define TARGET_FPS 0

// BLE: גודל כל חבילה וההפסקה ביניהן. חבילה גדולה מדי או מהירה מדי עלולה ללכת לאיבוד.
#define BLE_CHUNK 180
#define BLE_GAP_MS 3

// WiFi: ברירת מחדל - ה־ESP32 פותח רשת משלו (כמו המצלמה), בלי נקודה חמה.
#define WIFI_AP_MODE 1
#define AP_SSID "SmartCane-TEST"
#define AP_PASS "cane1234"

// אם WIFI_AP_MODE הוא 0: מתחבר לנקודה חמה. שם הנקודה החמה והסיסמה בקובץ include/secrets.h (לא עולה לגיט):
//   #define WIFI_SSID "my-hotspot"
//   #define WIFI_PASS "password"
#if __has_include("secrets.h")
#include "secrets.h"
#endif
#ifndef WIFI_SSID
#define WIFI_SSID "CHANGE_ME"
#define WIFI_PASS "CHANGE_ME"
#endif
