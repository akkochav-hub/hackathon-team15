#pragma once
#include "sensors.h"
// בודק את המדידות מול הספים ומפעיל רטט מיד, בלי לחכות לטלפון.
// מחזיר סוג אזהרה ("front", "head", "drop") או nullptr.
const char* safetyCheck(const SensorReadings& r);
void safetySetThresholds(int front_cm, int head_cm, int drop_cm);
