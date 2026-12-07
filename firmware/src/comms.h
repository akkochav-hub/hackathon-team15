#pragma once
#include <stddef.h>
#include <stdint.h>
#include "sensors.h"
// WiFi + שרת WebSocket לפי ממשק המקל-אפליקציה.
void commsBegin();
void commsLoop();
bool commsConnected();          // יש אפליקציה מחוברת ו־ping טרי
void commsSendSensors(const SensorReadings& r);
void commsSendFrame(const uint8_t* jpeg, size_t len);
void commsSendButton(const char* kind);
void commsSendAlert(const char* kind, int distance_cm);
