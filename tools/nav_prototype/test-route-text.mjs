// Quick check of the Hebrew sentences, without Google Maps or a browser:
//   node tools/nav_prototype/test-route-text.mjs
import assert from 'node:assert/strict';
import { describeStep, describeSummary, allSteps, stripCardinal, spokenDistance } from './route-text.js';

// Walking step
assert.equal(
  describeStep({ instructions: 'פנה ימינה לרחוב יפו', localizedValues: { distance: '120 מ\'' } }),
  'פנה ימינה לרחוב יפו (120 מ\')',
);
assert.equal(describeStep({}), 'המשך ישר');

// Bus step
const bus = describeStep({
  transitDetails: {
    transitLine: { shortName: '18', vehicle: { name: 'אוטובוס' } },
    headsign: 'הר הצופים',
    departureStop: { name: 'יפו/המלך ג\'ורג\'' },
    arrivalStop: { name: 'האוניברסיטה העברית' },
    stopCount: 7,
  },
});
assert.equal(
  bus,
  'עלה על אוטובוס קו 18 לכיוון הר הצופים בתחנה יפו/המלך ג\'ורג\'. רד אחרי 7 תחנות, בתחנה האוניברסיטה העברית.',
);

// One stop, no vehicle name
assert.match(
  describeStep({ transitDetails: { transitLine: { name: 'קו 5' }, arrivalStop: { name: 'X' }, stopCount: 1 } }),
  /רד אחרי תחנה אחת/,
);

// Summary
assert.equal(describeSummary({ localizedValues: { duration: '25 דקות', distance: '3.1 ק"מ' } }, 'TRANSIT'), 'באוטובוס: 25 דקות, 3.1 ק"מ');
assert.equal(describeSummary({}, 'WALKING'), 'ברגל');

// Steps from several legs, in order
assert.deepEqual(allSteps({ legs: [{ steps: [1, 2] }, { steps: [3] }] }), [1, 2, 3]);
assert.deepEqual(allSteps({}), []);

// No north/south for a blind walker, but street names stay
assert.equal(stripCardinal('יש ללכת צפונה ברחוב יפו'), 'יש ללכת ברחוב יפו');
assert.equal(stripCardinal('יש ללכת צפון-מערבה לכיוון צפון תלפיות'), 'יש ללכת לכיוון צפון תלפיות');
assert.equal(describeStep({ instructions: 'הולך דרומה ברחוב שמאי' }), 'הולך ברחוב שמאי');

// Distances said the way people say them
assert.equal(spokenDistance(27), '25 מטר');
assert.equal(spokenDistance(2), '5 מטר');
assert.equal(spokenDistance(123), '120 מטר');
assert.equal(spokenDistance(380), '400 מטר');
assert.equal(spokenDistance(1260), '1.3 קילומטר');

console.log('route-text: all tests passed');
