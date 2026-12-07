const fs = require('node:fs')
const vm = require('node:vm')
const assert = require('node:assert/strict')
let now = 10000, scans = 0
const motor = [], speech = []
const ctx = {
  Date: {now: () => now}, Cane: {front: n => motor.push(n)},
  AndroidVoice: {speak: s => speech.push(s)}, boardLabel: {},
  active: '', fresh: 0, busy: false, inspect: () => scans++
}
vm.runInNewContext(fs.readFileSync(__dirname + '/assets/cane.js', 'utf8'), ctx)
const read = (cm, button = '') => ctx.caneReading([cm, button])
read(151); read(150); read(152); read(79); read(94); read(95); read(165); read(166)
assert.deepEqual(motor, [0,2,2,3,3,2,2,0])
assert.equal(speech.length, 2)
now += 5000
read(null,'long')
assert.equal(scans, 1)
read(null,'short')
assert.match(speech.at(-1), /אין התרעה/)
read(70,'sos')
assert.match(speech.at(-1), /מצוקה/)
ctx.caneReading(null)
assert.equal(motor.at(-1), 0)
console.log('Cane thresholds, hysteresis, speech, button events and disconnect passed')
