#include "haptics.h"
#include "config.h"
#include <Arduino.h>
#include <string.h>

static const int PINS[3] = {PIN_MOTOR_LEFT, PIN_MOTOR_RIGHT, PIN_MOTOR_FRONT};

// כל דפוס = רצף של זמני הפעלה/כיבוי (ms), מתחיל ב"פועל". 0 בסוף = סיום.
static const uint16_t P_SHORT[]  = {150, 0};
static const uint16_t P_DOUBLE[] = {150, 100, 150, 0};
static const uint16_t P_TRIPLE[] = {120, 80, 120, 80, 120, 0};

struct MotorState {
  const uint16_t* steps = nullptr;
  int step = 0;
  unsigned long stepStart = 0;
  bool continuous = false;
  int duty = 0;
};
static MotorState st[3];

static int toDuty(int intensity) {
  intensity = constrain(intensity, 0, 100);
  return (intensity * ((1 << PWM_RES_BITS) - 1)) / 100;
}

static void writeMotor(int i, int duty) {
#if ESP_ARDUINO_VERSION_MAJOR >= 3
  ledcWrite(PINS[i], duty);
#else
  ledcWrite(i, duty);
#endif
}

void hapticsBegin() {
  for (int i = 0; i < 3; i++) {
#if ESP_ARDUINO_VERSION_MAJOR >= 3
    ledcAttach(PINS[i], PWM_FREQ_HZ, PWM_RES_BITS);
#else
    ledcSetup(i, PWM_FREQ_HZ, PWM_RES_BITS);
    ledcAttachPin(PINS[i], i);
#endif
    writeMotor(i, 0);
  }
}

void hapticsPlay(Motor m, VibePattern p, int intensity) {
  int i = (int)m;
  MotorState& s = st[i];
  s.duty = toDuty(intensity);
  s.continuous = false;
  s.steps = nullptr;
  s.step = 0;
  s.stepStart = millis();
  switch (p) {
    case VibePattern::Short:      s.steps = P_SHORT; break;
    case VibePattern::Double:     s.steps = P_DOUBLE; break;
    case VibePattern::Triple:     s.steps = P_TRIPLE; break;
    case VibePattern::Continuous: s.continuous = true; break;
    case VibePattern::Stop:       break;
  }
  writeMotor(i, (s.steps || s.continuous) ? s.duty : 0);
}

void hapticsPlayAll(VibePattern p, int intensity) {
  for (int i = 0; i < 3; i++) hapticsPlay((Motor)i, p, intensity);
}

void hapticsUpdate() {
  unsigned long now = millis();
  for (int i = 0; i < 3; i++) {
    MotorState& s = st[i];
    if (!s.steps) continue;
    if (now - s.stepStart < s.steps[s.step]) continue;
    s.step++;
    s.stepStart = now;
    if (s.steps[s.step] == 0) {          // סוף הדפוס
      s.steps = nullptr;
      writeMotor(i, 0);
    } else {
      writeMotor(i, (s.step % 2 == 0) ? s.duty : 0);   // זוגי = פועל
    }
  }
}

bool hapticsIsBusy(Motor m) {
  const MotorState& s = st[(int)m];
  return s.steps != nullptr || s.continuous;
}

VibePattern hapticsPatternFromString(const char* s) {
  if (!s) return VibePattern::Short;
  if (!strcmp(s, "double")) return VibePattern::Double;
  if (!strcmp(s, "triple")) return VibePattern::Triple;
  if (!strcmp(s, "continuous")) return VibePattern::Continuous;
  if (!strcmp(s, "stop")) return VibePattern::Stop;
  return VibePattern::Short;
}

bool hapticsMotorFromString(const char* s, Motor* out) {
  if (!s) return false;
  if (!strcmp(s, "left"))  { *out = Motor::Left;  return true; }
  if (!strcmp(s, "right")) { *out = Motor::Right; return true; }
  if (!strcmp(s, "front")) { *out = Motor::Front; return true; }
  return false;
}
