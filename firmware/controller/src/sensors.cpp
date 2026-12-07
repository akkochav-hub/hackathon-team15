#include "sensors.h"
#include "config.h"
#include <Arduino.h>

static const int AVG_N = 4;
static int history[AVG_N];
static int histCount = 0, histPos = 0;

void sensorsBegin() {
  pinMode(PIN_US_TRIG, OUTPUT);
  pinMode(PIN_US_ECHO, INPUT);
  digitalWrite(PIN_US_TRIG, LOW);
}

static int measureOnceCm() {
  digitalWrite(PIN_US_TRIG, LOW);
  delayMicroseconds(2);
  digitalWrite(PIN_US_TRIG, HIGH);
  delayMicroseconds(10);
  digitalWrite(PIN_US_TRIG, LOW);
  // 25ms = כ־4 מטר הלוך ושוב
  unsigned long us = pulseIn(PIN_US_ECHO, HIGH, 25000UL);
  if (us == 0) return -1;              // אין הד: כנראה אין מכשול בטווח
  int cm = (int)(us / 58UL);
  if (cm < 2 || cm > US_MAX_CM) return -1;
  return cm;
}

int sensorsReadFrontCm() {
  int cm = measureOnceCm();
  if (cm < 0) {                        // אין מכשול: מאפסים את ההיסטוריה
    histCount = 0;
    return -1;
  }
  history[histPos] = cm;
  histPos = (histPos + 1) % AVG_N;
  if (histCount < AVG_N) histCount++;
  long sum = 0;
  for (int i = 0; i < histCount; i++) sum += history[i];
  return (int)(sum / histCount);
}
