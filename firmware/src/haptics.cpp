#include "haptics.h"
#include "config.h"
#include <Arduino.h>
#include <string.h>

void hapticsBegin() { pinMode(PIN_VIBRATION, OUTPUT); }

void hapticsPlay(VibePattern p, int intensity) {
  // TODO: דפוסים לא חוסמים (בלי delay), בעוצמה לפי PWM
}

void hapticsUpdate() {
  // TODO: מתקדם בדפוס הנוכחי
}

VibePattern hapticsFromString(const char* s) {
  if (!strcmp(s, "double")) return VibePattern::Double;
  if (!strcmp(s, "triple")) return VibePattern::Triple;
  if (!strcmp(s, "continuous")) return VibePattern::Continuous;
  if (!strcmp(s, "stop")) return VibePattern::Stop;
  return VibePattern::Short;
}
