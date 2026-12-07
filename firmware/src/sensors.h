#pragma once
// חיישני מרחק ו־IMU. ערך שלילי = אין מדידה (נשלח כ־null).
struct SensorReadings {
  int front_cm;
  int head_cm;
  int down_cm;
  float tilt_deg;
  int battery;
};
void sensorsBegin();
SensorReadings sensorsRead();
bool sensorsIsSteady();   // המקל יציב מספיק לצילום
