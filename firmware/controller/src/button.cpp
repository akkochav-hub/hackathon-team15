#include "button.h"
#include "config.h"
#include <Arduino.h>

static bool stablePressed = false;
static bool lastRaw = false;
static unsigned long lastChange = 0;
static unsigned long pressStart = 0;
static bool sosFired = false;

void buttonBegin() { pinMode(PIN_BUTTON, INPUT_PULLUP); }

ButtonEvent buttonPoll() {
  unsigned long now = millis();
  bool raw = digitalRead(PIN_BUTTON) == LOW;     // לחוץ = מחובר ל־GND
  if (raw != lastRaw) { lastRaw = raw; lastChange = now; }
  if (now - lastChange < BUTTON_DEBOUNCE_MS) return ButtonEvent::None;

  if (raw && !stablePressed) {                   // התחלת לחיצה
    stablePressed = true;
    pressStart = now;
    sosFired = false;
    return ButtonEvent::None;
  }
  if (raw && stablePressed && !sosFired && now - pressStart >= BUTTON_SOS_MS) {
    sosFired = true;                             // מצוקה: מיד, בזמן שעוד מחזיקים
    return ButtonEvent::Sos;
  }
  if (!raw && stablePressed) {                   // שחרור
    stablePressed = false;
    if (sosFired) return ButtonEvent::None;
    unsigned long held = now - pressStart;
    return held >= BUTTON_LONG_MS ? ButtonEvent::Long : ButtonEvent::Short;
  }
  return ButtonEvent::None;
}

const char* buttonEventName(ButtonEvent e) {
  switch (e) {
    case ButtonEvent::Short: return "short";
    case ButtonEvent::Long:  return "long";
    case ButtonEvent::Sos:   return "sos";
    default:                 return "";
  }
}
