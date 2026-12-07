// All the Hebrew the app shows and speaks lives here, so the team can fix wording in one place.
// No Google Maps or browser code here, so it can be tested with node (see test-route-text.mjs).

export function formatTime(date) {
  return date.toLocaleTimeString('he-IL', { hour: '2-digit', minute: '2-digit' });
}

// ---------- Distances, rounded the way a person would say them ----------

export function spokenDistance(meters) {
  const m = Math.max(0, meters);
  if (m >= 1000) return `${Math.round(m / 100) / 10} קילומטר`;
  const unit = m < 50 ? 5 : m < 200 ? 10 : 50;
  return `${Math.max(unit, Math.round(m / unit) * unit)} מטר`;
}

// ---------- Turns: always relative to the walker, never north/south ----------

export const TURN_TEXT = {
  straight: 'המשך ישר',
  left: 'פנה שמאלה',
  right: 'פנה ימינה',
  slight_left: 'פנה קלות שמאלה',
  slight_right: 'פנה קלות ימינה',
  sharp_left: 'פנה חדות שמאלה',
  sharp_right: 'פנה חדות ימינה',
  uturn: 'הסתובב לאחור',
  fork_left: 'בפיצול, קח שמאלה',
  fork_right: 'בפיצול, קח ימינה',
  roundabout_left: 'בכיכר, פנה שמאלה',
  roundabout_right: 'בכיכר, פנה ימינה',
};

// Google's text sometimes says "go north". A blind walker can't use that, so we drop it.
const CARDINAL = /\s*(צפון[- ]מזרחה|צפון[- ]מערבה|דרום[- ]מזרחה|דרום[- ]מערבה|צפונה|דרומה|מזרחה|מערבה)/g;

export function stripCardinal(text) {
  return text.replace(CARDINAL, '').replace(/\s{2,}/g, ' ').trim();
}

/** What comes at the end of the current stretch: a turn, a bus stop, or the destination. */
export function actionText(action) {
  if (action.kind === 'arrive') return 'תגיע ליעד';
  if (action.kind === 'station') return `תגיע לתחנה ${action.name}`;
  return TURN_TEXT[action.turn] || TURN_TEXT.straight;
}

// ---------- Live guidance sentences ----------

export const say = {
  started: 'יוצאים לדרך.',
  stopped: 'הניווט הופסק.',
  startWalking: 'התחל ללכת, ואגיד לך אם זה הכיוון הנכון.',
  rightDirection: 'מצוין, אתה בכיוון הנכון.',
  wrongWay: 'אתה הולך בכיוון ההפוך. הסתובב לאחור.',
  offRoute: 'יצאת מהמסלול. מחשב מסלול חדש.',
  rerouteFailed: 'לא הצלחתי לחשב מסלול חדש. נסה שוב בעוד רגע.',
  arrived: 'הגעת ליעד.',
  onBoard: 'נסיעה טובה. אגיד לך מתי לרדת.',

  /** Where the path is compared with where the user faces. `clock` uses clock directions (3 = right). */
  orientation(kind, clock) {
    if (kind === 'straight') return 'הדרך שלך ישר לפניך.';
    if (kind === 'uturn') return 'הדרך שלך מאחוריך. הסתובב לאחור.';
    const right = kind.endsWith('right');
    if (kind.startsWith('slight')) {
      return `הדרך שלך קצת ${right ? 'ימינה' : 'שמאלה'}, בכיוון שעה ${clock}.`;
    }
    return `הדרך שלך ${right ? 'מימינך' : 'משמאלך'}, בכיוון שעה ${clock}. הסתובב ${right ? 'ימינה' : 'שמאלה'}.`;
  },
  slightlyOff(side) {
    return `הדרך קצת ${side === 'right' ? 'ימינה' : 'שמאלה'} ממך.`;
  },
  continueFor(meters, action) {
    return `המשך ישר ${spokenDistance(meters)}, ואז ${action}.`;
  },
  stillStraight(meters) {
    return `ממשיכים ישר, עוד ${spokenDistance(meters)}.`;
  },
  soon(meters, action) {
    return `בעוד ${spokenDistance(meters)}, ${action}.`;
  },
  turnNow(turn) {
    return `${TURN_TEXT[turn] || TURN_TEXT.straight} עכשיו.`;
  },
  atStation({ from, vehicle, line, headsign, time }) {
    let text = `הגעת לתחנה ${from}. חכה ל${vehicle} קו ${line}`;
    if (headsign) text += ` לכיוון ${headsign}`;
    if (time) text += `, שיוצא בשעה ${time}`;
    return text + '.';
  },
  prepareToAlight(stop) {
    return `התחנה שלך מתקרבת: ${stop}. לחץ על כפתור העצירה.`;
  },
  alightNow(stop) {
    return `רד עכשיו, בתחנה ${stop}.`;
  },
  rideRemaining(stop, meters) {
    return `הישאר באוטובוס. התחנה שלך היא ${stop}, עוד ${spokenDistance(meters)}.`;
  },
};

// ---------- Route list shown before starting ----------

function stopsText(count) {
  if (count === 1) return 'אחרי תחנה אחת';
  return `אחרי ${count} תחנות`;
}

/** One sentence for one step of the route (a walking instruction or a bus ride). */
export function describeStep(step) {
  const t = step.transitDetails;
  if (t) {
    const line = t.transitLine?.shortName || t.transitLine?.name || '';
    const vehicle = t.transitLine?.vehicle?.name || 'אוטובוס';
    const parts = [`עלה על ${vehicle} קו ${line}`.trim()];
    if (t.headsign) parts.push(`לכיוון ${t.headsign}`);
    if (t.departureStop?.name) parts.push(`בתחנה ${t.departureStop.name}`);
    if (t.departureTime) parts.push(`בשעה ${formatTime(t.departureTime)}`);
    let text = parts.join(' ') + '.';
    if (t.arrivalStop?.name) {
      text += ` רד ${stopsText(t.stopCount)}, בתחנה ${t.arrivalStop.name}.`;
    }
    return text;
  }

  const instruction = step.instructions ? stripCardinal(step.instructions) : TURN_TEXT.straight;
  const distance = step.localizedValues?.distance;
  return distance ? `${instruction} (${distance})` : instruction;
}

/** Headline for the whole route, e.g. "ברגל: 12 דקות, 900 מ'". */
export function describeSummary(route, mode) {
  const how = mode === 'TRANSIT' ? 'באוטובוס' : 'ברגל';
  const v = route.localizedValues || {};
  const details = [v.duration, v.distance].filter(Boolean).join(', ');
  return details ? `${how}: ${details}` : how;
}

/** All steps of all legs, in order. */
export function allSteps(route) {
  return (route.legs || []).flatMap((leg) => leg.steps || []);
}
