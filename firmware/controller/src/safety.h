#pragma once
// אזהרה מקומית: רטט קדמי לפי המרחק, בלי לחכות לטלפון.
//   מתחת ל־warn: רטט משולש, חוזר כל שנייה.
//   מתחת ל־danger: רטט רציף.
// מחזיר true כשנכנסים לאזור אזהרה (כדי לדווח לטלפון פעם אחת).
bool safetyUpdate(int frontCm);
void safetySetThresholds(int warnCm, int dangerCm);
void safetySetIntensity(int intensity);
int  safetyIntensity();
