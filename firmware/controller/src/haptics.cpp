#include "haptics.h"
#include "config.h"
#include <Arduino.h>

// הסדר כמו בבייט: קדמי, אחורי, ימני, שמאלי.
static const int PINS[4]   = {PIN_MOTOR_FRONT, PIN_MOTOR_BACK, PIN_MOTOR_RIGHT, PIN_MOTOR_LEFT};
static const int SHIFTS[4] = {6, 4, 2, 0};
static const int LEVEL_PCT[4] = {0, LEVEL_1_PCT, LEVEL_2_PCT, LEVEL_3_PCT};

static uint8_t current = 0;

static int pctToDuty(int pct) {
  pct = constrain(pct, 0, 100);
  return (pct * ((1 << PWM_RES_BITS) - 1)) / 100;
}

static void writeMotor(int i, int duty) {
#if ESP_ARDUINO_VERSION_MAJOR >= 3
  ledcWrite(PINS[i], duty);
#else
  ledcWrite(i, duty);
#endif
}

void hapticsBegin() {
  for (int i = 0; i < 4; i++) {
#if ESP_ARDUINO_VERSION_MAJOR >= 3
    ledcAttach(PINS[i], PWM_FREQ_HZ, PWM_RES_BITS);
#else
    ledcSetup(i, PWM_FREQ_HZ, PWM_RES_BITS);
    ledcAttachPin(PINS[i], i);
#endif
    writeMotor(i, 0);
  }
  current = 0;
}

void hapticsSetByte(uint8_t v) {
  for (int i = 0; i < 4; i++) {
    int level = (v >> SHIFTS[i]) & 3;
    writeMotor(i, pctToDuty(LEVEL_PCT[level]));
  }
  current = v;
}

uint8_t hapticsByte() { return current; }

void hapticsOff() { hapticsSetByte(0); }

void hapticsStartupBuzz() {
  hapticsSetByte(0xAA);   // 2222: כל המנועים בינוני
  delay(150);
  hapticsOff();
}
