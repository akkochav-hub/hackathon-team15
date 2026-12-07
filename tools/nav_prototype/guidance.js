// Live step-by-step guidance for a blind walker.
// Pure logic: no Google Maps, no browser APIs, so it can be tested with simulated walks
// (see test-guidance.mjs). app.js feeds it GPS fixes and turns its events into speech and vibration.
//
// Principles:
// - Only "left / right / straight" (plus clock directions), never north/south.
// - Warn before a turn (30 m) and again at the turn ("now"), with a vibration on the right side.
// - Reassure on long straight stretches, notice a wrong direction, reroute when off the path.
// - On the bus: say when the stop is near (press the stop button) and when to get off.

import { say, actionText, formatTime } from './route-text.js';

// ---------- Geometry (meters and degrees, 0 = north, 90 = east) ----------

const R = 6371000;
const rad = (d) => (d * Math.PI) / 180;
const deg = (r) => (r * 180) / Math.PI;
const clamp = (v, lo, hi) => Math.min(hi, Math.max(lo, v));

export function distance(a, b) {
  const dLat = rad(b.lat - a.lat);
  const dLng = rad(b.lng - a.lng);
  const h = Math.sin(dLat / 2) ** 2 + Math.cos(rad(a.lat)) * Math.cos(rad(b.lat)) * Math.sin(dLng / 2) ** 2;
  return 2 * R * Math.asin(Math.sqrt(h));
}

export function bearing(a, b) {
  const y = Math.sin(rad(b.lng - a.lng)) * Math.cos(rad(b.lat));
  const x = Math.cos(rad(a.lat)) * Math.sin(rad(b.lat))
    - Math.sin(rad(a.lat)) * Math.cos(rad(b.lat)) * Math.cos(rad(b.lng - a.lng));
  return (deg(Math.atan2(y, x)) + 360) % 360;
}

/** How far `target` is from `heading`, in (-180, 180]. Positive = to the right. */
export function angleDiff(target, heading) {
  let d = (target - heading) % 360;
  if (d > 180) d -= 360;
  if (d <= -180) d += 360;
  return d;
}

export function pathLength(path) {
  let total = 0;
  for (let k = 1; k < path.length; k++) total += distance(path[k - 1], path[k]);
  return total;
}

/** The point `meters` along the path (clamped to its ends). */
export function pointAlong(path, meters) {
  if (meters <= 0) return path[0];
  let left = meters;
  for (let k = 1; k < path.length; k++) {
    const seg = distance(path[k - 1], path[k]);
    if (left <= seg && seg > 0) {
      const t = left / seg;
      return {
        lat: path[k - 1].lat + (path[k].lat - path[k - 1].lat) * t,
        lng: path[k - 1].lng + (path[k].lng - path[k - 1].lng) * t,
      };
    }
    left -= seg;
  }
  return path[path.length - 1];
}

/** Closest point of the path to p: distance to it, how far along the path it is, and the path's direction there. */
export function nearestOnPath(p, path) {
  const cos = Math.cos(rad(p.lat));
  const xy = (q) => ({ x: rad(q.lng - p.lng) * cos * R, y: rad(q.lat - p.lat) * R });
  let best = { dist: Infinity, along: 0, segBearing: 0 };
  let before = 0;
  for (let k = 1; k < path.length; k++) {
    const a = xy(path[k - 1]);
    const b = xy(path[k]);
    const dx = b.x - a.x;
    const dy = b.y - a.y;
    const len2 = dx * dx + dy * dy;
    const t = len2 ? clamp(-(a.x * dx + a.y * dy) / len2, 0, 1) : 0;
    const dist = Math.hypot(a.x + t * dx, a.y + t * dy);
    const seg = Math.sqrt(len2);
    if (dist < best.dist) {
      best = { dist, along: before + t * seg, segBearing: bearing(path[k - 1], path[k]) };
    }
    before += seg;
  }
  return best;
}

/** Name a change of direction the way a walker feels it. */
export function classifyTurn(delta) {
  const a = Math.abs(delta);
  const side = delta > 0 ? 'right' : 'left';
  if (a < 25) return 'straight';
  if (a < 60) return `slight_${side}`;
  if (a < 135) return side;
  if (a < 165) return `sharp_${side}`;
  return 'uturn';
}

/** Clock direction: 12 = straight ahead, 3 = right, 6 = behind, 9 = left. */
export function clockOf(delta) {
  const h = Math.round((((delta % 360) + 360) % 360) / 30) % 12;
  return h === 0 ? 12 : h;
}

/** Which motor of the cane should buzz (see docs/interface.md). undefined = all motors. */
export function motorFor(turn) {
  if (!turn || turn === 'uturn') return undefined;
  if (turn.includes('left')) return 'left';
  if (turn.includes('right')) return 'right';
  return 'front';
}

function vibration(motor, pattern) {
  return motor ? { motor, pattern } : { pattern };
}

// ---------- From Google's route to simple steps ----------

const MANEUVER_TURNS = {
  TURN_LEFT: 'left',
  TURN_RIGHT: 'right',
  TURN_SLIGHT_LEFT: 'slight_left',
  TURN_SLIGHT_RIGHT: 'slight_right',
  TURN_SHARP_LEFT: 'sharp_left',
  TURN_SHARP_RIGHT: 'sharp_right',
  UTURN_LEFT: 'uturn',
  UTURN_RIGHT: 'uturn',
  FORK_LEFT: 'fork_left',
  FORK_RIGHT: 'fork_right',
  RAMP_LEFT: 'slight_left',
  RAMP_RIGHT: 'slight_right',
  ROUNDABOUT_LEFT: 'roundabout_left',
  ROUNDABOUT_RIGHT: 'roundabout_right',
  STRAIGHT: 'straight',
  NAME_CHANGE: 'straight',
  MERGE: 'straight',
  DEPART: 'depart',
};

export function turnFromManeuver(maneuver) {
  return MANEUVER_TURNS[maneuver] ?? null;
}

/** When Google gives no maneuver, work out the turn from the shape of the path. */
function turnFromGeometry(prevPath, path) {
  const inFrom = pointAlong(prevPath, pathLength(prevPath) - 10);
  const inBearing = bearing(inFrom, prevPath[prevPath.length - 1]);
  const outBearing = bearing(path[0], pointAlong(path, 10));
  return classifyTurn(angleDiff(outBearing, inBearing));
}

const num = (v) => (typeof v === 'function' ? v() : v);
const toLatLng = (p) => (p == null ? null : { lat: num(p.lat), lng: num(p.lng) });

/**
 * Turns a Route (from Route.computeRoutes) into steps the guide understands.
 * "Continue straight" steps are merged, so every step ends with something to do.
 */
export function normalizeSteps(route) {
  const raw = (route.legs || []).flatMap((leg) => leg.steps || []);
  const steps = [];
  for (const s of raw) {
    let path = (s.path || []).map(toLatLng);
    if (path.length < 2 && s.startLocation && s.endLocation) {
      path = [toLatLng(s.startLocation), toLatLng(s.endLocation)];
    }
    if (path.length < 2) continue;

    if (s.transitDetails) {
      const t = s.transitDetails;
      steps.push({
        kind: 'transit',
        path,
        length: pathLength(path),
        transit: {
          line: t.transitLine?.shortName || t.transitLine?.name || '',
          vehicle: t.transitLine?.vehicle?.name || 'אוטובוס',
          headsign: t.headsign || '',
          departureTime: t.departureTime || null,
          from: { name: t.departureStop?.name || '', loc: toLatLng(t.departureStop?.location) || path[0] },
          to: { name: t.arrivalStop?.name || '', loc: toLatLng(t.arrivalStop?.location) || path[path.length - 1] },
        },
      });
      continue;
    }

    const prev = steps[steps.length - 1];
    let turn = turnFromManeuver(s.maneuver);
    if (prev?.kind === 'walk') {
      if (turn === null || turn === 'depart') turn = turnFromGeometry(prev.path, path);
      if (turn === 'straight') {
        prev.path = prev.path.concat(path.slice(1));
        prev.length = pathLength(prev.path);
        continue;
      }
    } else {
      turn = 'depart'; // first step, or first step after the bus
    }
    steps.push({ kind: 'walk', path, length: pathLength(path), turn });
  }
  return steps;
}

// ---------- The guide ----------

const SOON_M = 30; // "in 30 meters, turn left"
const MILESTONES = [200, 100]; // "still straight, 100 meters to go" on long stretches
const OFF_ROUTE_FIXES = 3; // GPS fixes in a row off the path before rerouting
const REROUTE_GAP_MS = 20000;
const WRONG_WAY_GAP_MS = 15000;
const BOARD_SPEED = 3; // m/s: faster than walking means we're on the bus
const LEFT_STOP_M = 150; // this far from the departure stop: the bus has left
const PREPARE_M = 500; // warn before the stop
const ALIGHT_M = 80; // get off now

export class Guide {
  /** @param steps output of normalizeSteps() */
  constructor(steps) {
    this.steps = steps;
    this.i = 0;
    this.done = steps.length === 0;
    this.lastPos = null;
    this.course = null; // direction the user is actually walking (from GPS)
    this.needsHeadingCheck = false;
    this.reachedPath = false; // until the user first reaches the path (leaving a building, getting off a bus)
    this.offCount = 0;
    this.wrongCount = 0;
    this.lastRerouteAt = -Infinity;
    this.lastWrongAt = -Infinity;
    this.resetStepFlags();
  }

  get step() {
    return this.steps[this.i];
  }

  resetStepFlags() {
    const length = this.step?.length ?? 0;
    // Milestones longer than the stretch itself would be said right after the first instruction.
    this.flags = {
      soon: false,
      milestones: new Set(MILESTONES.filter((m) => m >= length - 40)),
      boarded: false,
      prepare: false,
    };
  }

  nextAction() {
    const next = this.steps[this.i + 1];
    if (!next) return { kind: 'arrive' };
    if (next.kind === 'transit') return { kind: 'station', name: next.transit.from.name };
    return { kind: 'turn', turn: next.turn };
  }

  walkInstruction(fix) {
    const s = this.step;
    const near = nearestOnPath(fix, s.path);
    const remaining = Math.max(0, s.length - near.along);
    return say.continueFor(remaining, actionText(this.nextAction()));
  }

  stationEvent() {
    const t = this.step.transit;
    return {
      say: say.atStation({
        from: t.from.name,
        vehicle: t.vehicle,
        line: t.line,
        headsign: t.headsign,
        time: t.departureTime ? formatTime(t.departureTime) : null,
      }),
      vibrate: vibration(undefined, 'short'),
    };
  }

  advance(fix) {
    this.i += 1;
    this.course = null;
    this.lastPos = fix;
    this.reachedPath = false;
    this.offCount = 0;
    this.wrongCount = 0;
    this.resetStepFlags();
  }

  /**
   * First announcements when the user presses "start".
   * @param fix current position {lat, lng, ...}
   * @param heading compass direction the user faces (degrees), or null if unknown
   */
  start(fix, heading) {
    if (this.done) return [{ say: say.arrived, done: true }];
    const events = [{ say: say.started }];
    if (this.step.kind === 'transit') return events.concat(this.stationEvent());

    if (heading != null) {
      const s = this.step;
      const ahead = pointAlong(s.path, nearestOnPath(fix, s.path).along + 15);
      const delta = angleDiff(bearing(fix, ahead), heading);
      const kind = classifyTurn(delta);
      events.push({ say: say.orientation(kind, clockOf(delta)), vibrate: vibration(motorFor(kind), 'short') });
    } else {
      events.push({ say: say.startWalking });
      this.needsHeadingCheck = true;
    }
    events.push({ say: this.walkInstruction(fix) });
    return events;
  }

  /** "What now?": repeat the current instruction with the up-to-date distance. */
  repeat(fix) {
    if (this.done) return [{ say: say.arrived }];
    const s = this.step;
    if (s.kind === 'transit') {
      const t = s.transit;
      const riding = this.flags.boarded || distance(fix, t.from.loc) > LEFT_STOP_M;
      return [riding ? { say: say.rideRemaining(t.to.name, distance(fix, t.to.loc)) } : this.stationEvent()];
    }
    return [{ say: this.walkInstruction(fix) }];
  }

  /**
   * Feed one GPS fix. Returns events: { say, urgent?, vibrate?, reroute?, done? }.
   * @param fix {lat, lng, accuracy (m), heading (deg|null), speed (m/s|null), time (ms)}
   */
  update(fix) {
    if (this.done) return [];
    this.updateCourse(fix);
    if (this.step.kind === 'transit') return this.updateTransit(fix);
    return this.updateWalk(fix);
  }

  updateCourse(fix) {
    const gpsHeading = fix.heading != null && !Number.isNaN(fix.heading) && (fix.speed ?? 0) > 0.5;
    if (gpsHeading) {
      this.course = fix.heading;
      this.lastPos = fix;
      return;
    }
    if (!this.lastPos) {
      this.lastPos = fix;
      return;
    }
    // Small GPS jumps while standing still must not count as walking.
    if (distance(this.lastPos, fix) >= Math.max(6, (fix.accuracy ?? 10) * 0.8)) {
      this.course = bearing(this.lastPos, fix);
      this.lastPos = fix;
    }
  }

  updateWalk(fix) {
    const events = [];
    const s = this.step;
    const near = nearestOnPath(fix, s.path);
    const end = s.path[s.path.length - 1];
    const toEnd = distance(fix, end);
    const remaining = Math.max(0, s.length - near.along);

    // Off the path?
    const tolerance = clamp((fix.accuracy ?? 20) * 1.5, 25, 50);
    if (near.dist > tolerance) {
      const next = this.steps[this.i + 1];
      if (next?.kind === 'walk' && toEnd < 40 && nearestOnPath(fix, next.path).dist <= tolerance) {
        // Already turned (we missed the exact moment): just carry on with the next stretch.
        this.advance(fix);
        return [{ say: this.walkInstruction(fix) }];
      }
      if (this.reachedPath) {
        this.offCount += 1;
        if (this.offCount >= OFF_ROUTE_FIXES && fix.time - this.lastRerouteAt > REROUTE_GAP_MS) {
          this.offCount = 0;
          this.lastRerouteAt = fix.time;
          events.push({ say: say.offRoute, urgent: true, reroute: true, vibrate: vibration(undefined, 'double') });
        }
        return events;
      }
      // Not on the path yet: no rerouting, the instructions already lead towards it.
    } else {
      this.reachedPath = true;
      this.offCount = 0;
    }

    // Walking in the right direction? (not while still riding the bus, not before reaching the path)
    const walkingSpeed = (fix.speed ?? 0) <= BOARD_SPEED;
    if (this.course != null && this.reachedPath && walkingSpeed) {
      const delta = angleDiff(near.segBearing, this.course);
      if (this.needsHeadingCheck) {
        this.needsHeadingCheck = false;
        if (Math.abs(delta) < 45) events.push({ say: say.rightDirection });
        else if (Math.abs(delta) <= 120) {
          const side = delta > 0 ? 'right' : 'left';
          events.push({ say: say.slightlyOff(side), vibrate: vibration(side, 'short') });
        }
      }
      if (Math.abs(delta) > 120) {
        this.wrongCount += 1;
        if (this.wrongCount >= 2 && fix.time - this.lastWrongAt > WRONG_WAY_GAP_MS) {
          this.wrongCount = 0;
          this.lastWrongAt = fix.time;
          events.push({ say: say.wrongWay, urgent: true, vibrate: vibration(undefined, 'double') });
        }
      } else {
        this.wrongCount = 0;
      }
    }

    const action = this.nextAction();
    const nowRadius = clamp((fix.accuracy ?? 10) * 0.5, 8, 15);
    if (toEnd <= nowRadius) return events.concat(this.reachEnd(fix, action));

    if (!this.flags.soon && toEnd <= SOON_M && s.length > SOON_M + 10) {
      this.flags.soon = true;
      const motor = action.kind === 'turn' ? motorFor(action.turn) : undefined;
      events.push({ say: say.soon(toEnd, actionText(action)), vibrate: vibration(motor, 'short') });
      return events;
    }

    for (const m of MILESTONES) {
      if (!this.flags.milestones.has(m) && remaining <= m && remaining > SOON_M + 20) {
        this.flags.milestones.add(m);
        events.push({ say: say.stillStraight(remaining) });
        break;
      }
    }
    return events;
  }

  reachEnd(fix, action) {
    if (action.kind === 'arrive') {
      this.done = true;
      return [{ say: say.arrived, urgent: true, vibrate: vibration(undefined, 'triple'), done: true }];
    }
    if (action.kind === 'station') {
      this.advance(fix);
      return [{ ...this.stationEvent(), urgent: true }];
    }
    const events = [{ say: say.turnNow(action.turn), urgent: true, vibrate: vibration(motorFor(action.turn), 'double') }];
    this.advance(fix);
    events.push({ say: this.walkInstruction(fix) });
    return events;
  }

  updateTransit(fix) {
    const events = [];
    const t = this.step.transit;
    const toStop = distance(fix, t.to.loc);

    if (!this.flags.boarded && (fix.speed ?? 0) > BOARD_SPEED) {
      this.flags.boarded = true;
      events.push({ say: say.onBoard });
    }
    const riding = this.flags.boarded || distance(fix, t.from.loc) > LEFT_STOP_M;
    if (!riding) return events;

    if (!this.flags.prepare && toStop <= PREPARE_M) {
      this.flags.prepare = true;
      events.push({ say: say.prepareToAlight(t.to.name), urgent: true, vibrate: vibration(undefined, 'short') });
    }
    if (toStop > ALIGHT_M) return events;

    events.push({ say: say.alightNow(t.to.name), urgent: true, vibrate: vibration(undefined, 'double') });
    this.advance(fix);
    if (!this.step) {
      this.done = true;
      events.push({ say: say.arrived, vibrate: vibration(undefined, 'triple'), done: true });
    } else if (this.step.kind === 'transit') {
      events.push(this.stationEvent()); // change buses at the same stop
    } else {
      // Just off the bus we don't know which way the user faces: let them start and check.
      this.needsHeadingCheck = true;
      events.push({ say: say.startWalking }, { say: this.walkInstruction(fix) });
    }
    return events;
  }
}
