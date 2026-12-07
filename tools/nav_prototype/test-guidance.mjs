// Simulated walks through the guide, without a phone or Google Maps:
//   node tools/nav_prototype/test-guidance.mjs
import assert from 'node:assert/strict';
import {
  Guide, normalizeSteps, distance, bearing, angleDiff, classifyTurn, clockOf, pointAlong,
} from './guidance.js';

// A point `north` / `east` meters away from `p`.
const ORIGIN = { lat: 31.77, lng: 35.2 };
function at(north, east, p = ORIGIN) {
  return {
    lat: p.lat + north / 111320,
    lng: p.lng + east / (111320 * Math.cos((p.lat * Math.PI) / 180)),
  };
}

// Walk along a list of points, one GPS fix every `stepM` meters.
function* walk(points, { stepM = 4, speed = 1.4, accuracy = 5, gpsHeading = true } = {}) {
  let t = 0;
  for (let k = 1; k < points.length; k++) {
    const a = points[k - 1];
    const b = points[k];
    const len = distance(a, b);
    const head = bearing(a, b);
    for (let d = stepM; d < len + stepM; d += stepM) {
      const p = pointAlong([a, b], Math.min(d, len));
      t += (stepM / speed) * 1000;
      yield { ...p, accuracy, speed, heading: gpsHeading ? head : null, time: t };
    }
  }
}

function run(guide, fixes) {
  const events = [];
  for (const fix of fixes) events.push(...guide.update(fix));
  return events;
}
const said = (events) => events.filter((e) => e.say).map((e) => e.say);

// ---------- Geometry ----------
assert.ok(Math.abs(distance(at(0, 0), at(100, 0)) - 100) < 0.5);
assert.ok(Math.abs(bearing(at(0, 0), at(100, 0)) - 0) < 0.5);
assert.ok(Math.abs(bearing(at(0, 0), at(0, 100)) - 90) < 0.5);
assert.equal(angleDiff(90, 0), 90);
assert.equal(angleDiff(0, 90), -90);
assert.equal(angleDiff(350, 10), -20);
assert.equal(classifyTurn(90), 'right');
assert.equal(classifyTurn(-40), 'slight_left');
assert.equal(classifyTurn(175), 'uturn');
assert.equal(clockOf(90), 3);
assert.equal(clockOf(-90), 9);
assert.equal(clockOf(0), 12);
console.log('geometry ok');

// ---------- Route: 120 m ahead, then right for 90 m ----------
const S = at(0, 0);
const M = at(60, 0);
const A = at(120, 0);
const B = at(120, 90);
const lRoute = {
  legs: [{
    steps: [
      { maneuver: 'DEPART', path: [S, M] },
      { maneuver: 'NAME_CHANGE', path: [M, A] }, // same direction, other street name: merged
      { maneuver: 'TURN_RIGHT', path: [A, B] },
    ],
  }],
};

const steps = normalizeSteps(lRoute);
assert.equal(steps.length, 2, 'straight steps are merged');
assert.equal(steps[1].turn, 'right');
assert.ok(Math.abs(steps[0].length - 120) < 1);

// Turn found from the path's shape when Google gives no maneuver.
const noManeuver = normalizeSteps({ legs: [{ steps: [{ path: [S, A] }, { path: [A, at(120, -50)] }] }] });
assert.equal(noManeuver[1].turn, 'left');
console.log('normalizeSteps ok');

// 1) User faces east, path goes north: told to turn left, then guided to the end.
{
  const guide = new Guide(steps);
  const start = said(guide.start(S, 90));
  assert.equal(start[0], 'יוצאים לדרך.');
  assert.equal(start[1], 'הדרך שלך משמאלך, בכיוון שעה 9. הסתובב שמאלה.');
  assert.equal(start[2], 'המשך ישר 120 מטר, ואז פנה ימינה.');

  const events = run(guide, walk([S, A, B]));
  const lines = said(events);
  console.log('  walk:', lines);
  assert.deepEqual(lines, [
    'בעוד 30 מטר, פנה ימינה.',
    'פנה ימינה עכשיו.',
    'המשך ישר 90 מטר, ואז תגיע ליעד.',
    'בעוד 30 מטר, תגיע ליעד.',
    'הגעת ליעד.',
  ]);
  assert.ok(lines.every((l) => !/צפון|דרום|מזרח|מערב/.test(l)), 'never north/south');
  const turnNow = events.find((e) => e.say === 'פנה ימינה עכשיו.');
  assert.deepEqual(turnNow.vibrate, { motor: 'right', pattern: 'double' });
  assert.equal(turnNow.urgent, true);
  assert.deepEqual(events.at(-1).vibrate, { pattern: 'triple' });
  assert.equal(events.at(-1).done, true);
  assert.equal(guide.done, true);
  console.log('1 ok: turn left to start, warned at 30 m, turn now, arrival');
}

// 2) No compass: "start walking", then confirmed once moving the right way.
{
  const guide = new Guide(steps);
  assert.equal(said(guide.start(S, null))[1], 'התחל ללכת, ואגיד לך אם זה הכיוון הנכון.');
  const lines = said(run(guide, walk([S, at(20, 0)], { gpsHeading: false })));
  assert.deepEqual(lines, ['מצוין, אתה בכיוון הנכון.']);
  console.log('2 ok: no compass -> checked after a few steps');
}

// 3) Walking the wrong way along the path.
{
  const guide = new Guide(steps);
  guide.start(M, 0);
  const lines = said(run(guide, walk([M, at(30, 0)])));
  assert.ok(lines.includes('אתה הולך בכיוון ההפוך. הסתובב לאחור.'), lines);
  console.log('3 ok: wrong way noticed');
}

// 4) Leaving the path: reroute.
{
  const guide = new Guide(steps);
  guide.start(M, 0);
  const events = run(guide, walk([M, at(60, 60)]));
  const reroute = events.find((e) => e.reroute);
  assert.ok(reroute, 'asks for a new route');
  assert.equal(reroute.say, 'יצאת מהמסלול. מחשב מסלול חדש.');
  assert.equal(events.filter((e) => e.reroute).length, 1, 'only once (no spam)');
  console.log('4 ok: off route -> one reroute');
}

// 5) Starting 35 m away from the path (inside a building): no false "off route".
{
  const guide = new Guide(steps);
  const inside = at(10, -35);
  guide.start(inside, 0);
  const events = run(guide, walk([inside, at(10, 0), A]));
  assert.ok(!events.some((e) => e.reroute), 'no reroute before reaching the path');
  console.log('5 ok: approaching the path is not "off route"');
}

// 6) Long straight stretch: reassurance.
{
  const long = normalizeSteps({ legs: [{ steps: [{ maneuver: 'DEPART', path: [S, at(320, 0)] }] }] });
  const guide = new Guide(long);
  guide.start(S, 0);
  const lines = said(run(guide, walk([S, at(320, 0)])));
  assert.deepEqual(lines.slice(0, 2), ['ממשיכים ישר, עוד 200 מטר.', 'ממשיכים ישר, עוד 100 מטר.']);
  console.log('6 ok: milestones on a long stretch');
}

// 7) Bus: walk to the stop, wait, ride, get off, walk to the destination.
{
  const P = at(100, 0); // bus stop
  const Q = at(100, 2000); // stop where we get off
  const D = at(160, 2000); // destination
  const busRoute = {
    legs: [{
      steps: [
        { maneuver: 'DEPART', path: [S, P] },
        {
          path: [P, Q],
          transitDetails: {
            transitLine: { shortName: '18', vehicle: { name: 'אוטובוס' } },
            headsign: 'הר הצופים',
            departureStop: { name: 'יפו', location: P },
            arrivalStop: { name: 'האוניברסיטה', location: Q },
            stopCount: 6,
          },
        },
        { maneuver: 'DEPART', path: [Q, D] },
      ],
    }],
  };
  const busSteps = normalizeSteps(busRoute);
  assert.deepEqual(busSteps.map((s) => s.kind), ['walk', 'transit', 'walk']);

  const guide = new Guide(busSteps);
  const start = said(guide.start(S, 0));
  assert.equal(start[2], 'המשך ישר 100 מטר, ואז תגיע לתחנה יפו.');

  const events = [
    ...run(guide, walk([S, P])),
    ...run(guide, [0, 1, 2].map((k) => ({ ...P, speed: 0, heading: null, accuracy: 5, time: 1e6 + k * 1000 }))),
    ...run(guide, walk([P, Q], { stepM: 30, speed: 9 })),
    ...run(guide, walk([Q, D])),
  ];
  const lines = said(events);
  console.log('  bus:', lines);
  const expected = [
    'בעוד 30 מטר, תגיע לתחנה יפו.',
    'הגעת לתחנה יפו. חכה לאוטובוס קו 18 לכיוון הר הצופים.',
    'נסיעה טובה. אגיד לך מתי לרדת.',
    'התחנה שלך מתקרבת: האוניברסיטה. לחץ על כפתור העצירה.',
    'רד עכשיו, בתחנה האוניברסיטה.',
    'התחל ללכת, ואגיד לך אם זה הכיוון הנכון.',
  ];
  let from = 0;
  for (const line of expected) {
    const k = lines.indexOf(line, from);
    assert.ok(k >= 0, `missing in order: ${line}`);
    from = k + 1;
  }
  assert.ok(!events.some((e) => e.reroute), 'no reroute when getting off the bus');
  assert.equal(lines.at(-1), 'הגעת ליעד.');
  assert.equal(guide.done, true);
  console.log('7 ok: bus ride with stop warning and get-off');
}

// 8) "What now?" repeats with the current distance.
{
  const guide = new Guide(steps);
  guide.start(S, 0);
  run(guide, walk([S, at(50, 0)]));
  assert.equal(said(guide.repeat(at(50, 0)))[0], 'המשך ישר 70 מטר, ואז פנה ימינה.');
  console.log('8 ok: repeat');
}

console.log('guidance: all tests passed');
