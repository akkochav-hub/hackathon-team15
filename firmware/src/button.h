#pragma once
enum class ButtonEvent { None, Short, Long, Sos };
void buttonBegin();
ButtonEvent buttonPoll();   // מחזיר אירוע פעם אחת, כשהלחיצה מסתיימת
const char* buttonEventName(ButtonEvent e);
