#pragma once
// אולטרסוני קדמי. מחזיר ס"מ, או -1 אם אין מדידה תקינה.
void sensorsBegin();
int  sensorsReadFrontCm();   // ממוצע נע של המדידות האחרונות
