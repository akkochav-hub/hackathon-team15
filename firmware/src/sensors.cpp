#include "sensors.h"
#include "config.h"
#include <Arduino.h>

void sensorsBegin() {
  // TODO: הגדרת פינים ל־HC-SR04 / ToF, ואתחול IMU
}

SensorReadings sensorsRead() {
  // TODO: מדידה אמיתית
  return SensorReadings{-1, -1, -1, 0.0f, -1};
}

bool sensorsIsSteady() {
  // TODO: לפי ה־IMU
  return true;
}
