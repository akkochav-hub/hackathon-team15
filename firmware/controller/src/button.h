#pragma once
enum class ButtonEvent { None, Short, Long, Sos };
void buttonBegin();
// מחזיר אירוע פעם אחת. Short/Long בשחרור. Sos מיד כשמגיעים ל־3 שניות, בלי לחכות לשחרור.
ButtonEvent buttonPoll();
const char* buttonEventName(ButtonEvent e);
