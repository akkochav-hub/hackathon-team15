#pragma once
#include <stdint.h>
// 4 מנועי רטט לפי בייט אחד (docs/interface.md, סעיף 4):
//   bits 7-6 קדמי, 5-4 אחורי, 3-2 ימני, 1-0 שמאלי. כל מנוע 0 (כבוי) עד 3 (חזק).
// הלוח רק מבצע. המשמעות של כל צירוף נקבעת באפליקציה.

void hapticsBegin();
void hapticsSetByte(uint8_t v);   // מפעיל את המנועים ומחזיק את המצב עד הבייט הבא
uint8_t hapticsByte();            // המצב הנוכחי
void hapticsOff();                // הכול כבוי (= hapticsSetByte(0))
void hapticsStartupBuzz();        // רטט קצר בכל המנועים: "אני דולק"
