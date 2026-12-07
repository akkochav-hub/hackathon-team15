// Phone sensors used during guidance: the compass (which way the user faces)
// and keeping the screen on (Android stops GPS updates for a page when the screen turns off).

let heading = null;
let headingAt = 0;
let listening = false;

function onOrientation(e) {
  let h = null;
  if (typeof e.webkitCompassHeading === 'number') h = e.webkitCompassHeading; // iPhone
  else if (e.absolute && typeof e.alpha === 'number') h = (360 - e.alpha) % 360; // Android
  if (h == null) return;
  heading = (h + (screen.orientation?.angle || 0)) % 360;
  headingAt = Date.now();
}

/** Call from a button tap: iPhone only allows asking for the compass during a tap. */
export async function enableCompass() {
  try {
    if (typeof DeviceOrientationEvent !== 'undefined'
      && typeof DeviceOrientationEvent.requestPermission === 'function') {
      if ((await DeviceOrientationEvent.requestPermission()) !== 'granted') return false;
    }
  } catch {
    return false;
  }
  if (!listening) {
    window.addEventListener('deviceorientationabsolute', onOrientation);
    window.addEventListener('deviceorientation', onOrientation);
    listening = true;
  }
  return true;
}

/** Degrees (0 = north, 90 = east), or null when there is no fresh reading (e.g. a laptop). */
export function compassHeading(maxAgeMs = 3000) {
  return heading != null && Date.now() - headingAt < maxAgeMs ? heading : null;
}

/** Waits a moment for the first compass reading after enableCompass(). */
export async function waitForHeading(timeoutMs = 1000) {
  const until = Date.now() + timeoutMs;
  while (Date.now() < until) {
    const h = compassHeading();
    if (h != null) return h;
    await new Promise((r) => setTimeout(r, 100));
  }
  return null;
}

let wakeLock = null;
let wantAwake = false;

export async function keepScreenOn() {
  wantAwake = true;
  try {
    wakeLock = await navigator.wakeLock?.request('screen');
  } catch {
    wakeLock = null;
  }
}

export function allowScreenOff() {
  wantAwake = false;
  wakeLock?.release().catch(() => {});
  wakeLock = null;
}

// The browser drops the lock when the page is hidden; take it back when it returns.
document.addEventListener('visibilitychange', () => {
  if (wantAwake && document.visibilityState === 'visible') keepScreenOn();
});
