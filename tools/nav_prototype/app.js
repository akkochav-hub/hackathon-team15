// Navigation screen: map, live position, walking / bus routes, and live step-by-step guidance.
// Uses the Maps JavaScript API and its Routes library (Route.computeRoutes),
// which replaces the old DirectionsService.
import { describeStep, describeSummary, allSteps, say } from './route-text.js';
import { Guide, normalizeSteps, pointAlong, bearing } from './guidance.js';
import { enableCompass, waitForHeading, compassHeading, keepScreenOn, allowScreenOff } from './sensors.js';

const DEFAULT_CENTER = { lat: 31.7683, lng: 35.2137 }; // Jerusalem, until we know where the user is
const TRANSIT_MODES = ['BUS']; // add 'LIGHT_RAIL' to include the Jerusalem light rail
const KEY_STORAGE = 'GOOGLE_MAPS_API_KEY';

// Demo mode: open the page with ?demo (or ?demo=5 to walk 5x faster).
// The walk along the route is simulated, so guidance can be tried at a desk or on stage.
const params = new URLSearchParams(location.search);
const DEMO_SPEED = params.has('demo') ? Math.max(1, Number(params.get('demo')) || 3) : 0;

const PHONE_VIBRATION = { short: [150], double: [150, 100, 150], triple: [150, 100, 150, 100, 150] };

const $ = (id) => document.getElementById(id);
const form = $('route-form');
const destinationInput = $('destination');
const goButton = $('go');
const statusEl = $('status');

let map;
let AdvancedMarker;
let Circle;
let LatLngBounds;
let userMarker;
let accuracyCircle;
let userPos = null; // { lat, lng }
let lastFix = null; // last GPS fix, with accuracy / speed / heading
let drawn = []; // polylines and markers of the route on the map
let lastSentences = [];

let currentRoute = null;
let currentDestination = '';
let currentMode = 'WALKING';
let guide = null;
let guiding = false;
let rerouting = false;
let demoTimer = null;

function setStatus(message) {
  statusEl.textContent = message;
}

// ---------- API key ----------

async function getApiKey() {
  try {
    const config = await import('./config.js');
    if (config.GOOGLE_MAPS_API_KEY && !config.GOOGLE_MAPS_API_KEY.startsWith('PASTE_')) {
      return config.GOOGLE_MAPS_API_KEY;
    }
  } catch {
    // No config.js: fall back to a key saved in this browser.
  }
  try {
    return localStorage.getItem(KEY_STORAGE);
  } catch {
    return null;
  }
}

function askForKey() {
  const keyForm = $('key-setup');
  keyForm.hidden = false;
  form.hidden = true;
  $('map').hidden = true;
  setStatus('חסר מפתח Google Maps.');
  keyForm.addEventListener('submit', (e) => {
    e.preventDefault();
    try {
      localStorage.setItem(KEY_STORAGE, $('api-key').value.trim());
    } catch {
      setStatus('לא הצלחתי לשמור את המפתח בדפדפן. השתמשו ב־config.js.');
      return;
    }
    location.reload();
  });
}

function loadGoogleMaps(key) {
  return new Promise((resolve, reject) => {
    window.__onGoogleMapsLoaded = resolve;
    // Google calls this when the key is wrong or not allowed for this address.
    window.gm_authFailure = () => {
      setStatus('המפתח של Google Maps לא תקין, או שהכתובת הזאת לא מורשית בהגדרות המפתח.');
    };
    const query = new URLSearchParams({
      key,
      v: 'weekly',
      language: 'he',
      region: 'IL',
      loading: 'async',
      callback: '__onGoogleMapsLoaded',
    });
    const script = document.createElement('script');
    script.src = `https://maps.googleapis.com/maps/api/js?${query}`;
    script.async = true;
    script.onerror = () => reject(new Error('Google Maps could not load (no internet?)'));
    document.head.append(script);
  });
}

// ---------- Map and position ----------

async function initMap() {
  const maps = await google.maps.importLibrary('maps');
  ({ Circle } = maps);
  ({ LatLngBounds } = await google.maps.importLibrary('core'));
  ({ AdvancedMarkerElement: AdvancedMarker } = await google.maps.importLibrary('marker'));
  map = new maps.Map($('map'), {
    center: DEFAULT_CENTER,
    zoom: 15,
    mapId: 'DEMO_MAP_ID', // needed for advanced markers; replace with your own map ID later
    disableDefaultUI: true,
    zoomControl: true,
  });
}

function showUser(position, accuracy) {
  const where = { lat: position.lat, lng: position.lng };
  if (!userMarker) {
    const dot = document.createElement('div');
    dot.className = 'me';
    userMarker = new AdvancedMarker({ map, position: where, content: dot, title: 'אתה כאן' });
    accuracyCircle = new Circle({
      map,
      center: where,
      radius: accuracy,
      strokeOpacity: 0,
      fillColor: '#1a73e8',
      fillOpacity: 0.15,
      clickable: false,
    });
    return;
  }
  userMarker.position = where;
  accuracyCircle.setCenter(where);
  accuracyCircle.setRadius(accuracy);
}

function onFix(fix) {
  lastFix = fix;
  userPos = { lat: fix.lat, lng: fix.lng };
  showUser(fix, fix.accuracy);
  if (guiding) {
    map.panTo(userPos);
    handle(guide.update(fix));
  }
}

function startTracking() {
  if (!('geolocation' in navigator)) {
    setStatus('הדפדפן הזה לא תומך במיקום.');
    return;
  }
  setStatus('מאתר את המיקום שלך…');
  let first = true;
  navigator.geolocation.watchPosition(
    (pos) => {
      if (guiding && DEMO_SPEED) return; // the demo walk replaces the real GPS
      const c = pos.coords;
      onFix({ lat: c.latitude, lng: c.longitude, accuracy: c.accuracy, heading: c.heading, speed: c.speed, time: pos.timestamp });
      if (first) {
        first = false;
        map.setCenter(userPos);
        map.setZoom(17);
        setStatus('המיקום נמצא. לאן הולכים?');
      }
    },
    (err) => {
      setStatus(
        err.code === err.PERMISSION_DENIED
          ? 'אין הרשאה למיקום. אשרו גישה למיקום בדפדפן ורעננו את הדף.'
          : 'לא הצלחתי לאתר את המיקום. נסו שוב בחוץ או ליד חלון.',
      );
    },
    { enableHighAccuracy: true, maximumAge: 2000, timeout: 20000 },
  );
}

// ---------- Route ----------

function clearRoute() {
  for (const item of drawn) {
    if (typeof item.setMap === 'function') item.setMap(null);
    else item.map = null;
  }
  drawn = [];
}

async function computeRoute(destination, mode) {
  const { Route } = await google.maps.importLibrary('routes');
  const request = {
    origin: userPos,
    destination, // free text: the API finds the place itself
    travelMode: mode, // 'WALKING' or 'TRANSIT'
    language: 'he',
    region: 'il',
    fields: ['path', 'legs', 'localizedValues'],
  };
  if (mode === 'TRANSIT') {
    request.departureTime = new Date();
    request.transitPreference = {
      allowedTransitModes: TRANSIT_MODES,
      routingPreference: 'LESS_WALKING', // less walking matters more than speed here
    };
  }
  const { routes } = await Route.computeRoutes(request);
  return routes?.[0] ?? null;
}

async function drawRoute(route) {
  clearRoute();
  const polylines = await route.createPolylines(); // bus and walking parts get different styles
  polylines.forEach((p) => p.setMap(map));
  const markers = await route.createWaypointAdvancedMarkers();
  markers.forEach((m) => { m.map = map; });
  drawn = [...polylines, ...markers];

  if (guiding) return; // keep following the user
  const bounds = new LatLngBounds();
  for (const point of route.path || []) bounds.extend({ lat: point.lat, lng: point.lng });
  if (!bounds.isEmpty()) map.fitBounds(bounds, 40);
}

function showSteps(route, mode) {
  const summary = describeSummary(route, mode);
  const steps = allSteps(route);
  const sentences = steps.map(describeStep);

  $('summary').textContent = summary;
  const list = $('steps');
  list.replaceChildren(...sentences.map((text) => {
    const li = document.createElement('li');
    li.textContent = text;
    return li;
  }));
  $('route').hidden = false;

  lastSentences = [summary, ...sentences];
  speak([summary, 'לחץ על יוצאים לדרך כדי להתחיל.']);

  // Other modules can listen: document.addEventListener('route', (e) => e.detail.steps ...)
  document.dispatchEvent(new CustomEvent('route', { detail: { route, steps, mode } }));
}

// ---------- Speech and vibration ----------

/** Speak lines in order. interrupt = stop whatever is being said first (for urgent messages). */
function speak(lines, { interrupt = true } = {}) {
  if (!('speechSynthesis' in window)) return;
  if (interrupt) speechSynthesis.cancel();
  for (const line of lines) {
    const u = new SpeechSynthesisUtterance(line);
    u.lang = 'he-IL';
    speechSynthesis.speak(u);
  }
}

/**
 * Vibrate the cane and the phone.
 * The cane connection module only has to listen to 'cane-vibrate' and send e.detail as is:
 *   document.addEventListener('cane-vibrate', (e) => sendToCane(e.detail));
 * e.detail follows docs/interface.md, e.g. {"type":"vibrate","motor":"left","pattern":"double"}.
 */
function vibrate(v) {
  document.dispatchEvent(new CustomEvent('cane-vibrate', { detail: { type: 'vibrate', ...v } }));
  navigator.vibrate?.(PHONE_VIBRATION[v.pattern] || 150);
}

/** Turn guide events into speech, screen text and vibration. */
function handle(events) {
  let interrupt = events.some((e) => e.urgent);
  for (const e of events) {
    if (e.say) {
      $('now-text').textContent = e.say;
      speak([e.say], { interrupt });
      interrupt = false; // the rest of this batch follows in order
    }
    if (e.vibrate) vibrate(e.vibrate);
    if (e.reroute) reroute();
    if (e.done) finishGuidance();
  }
}

// ---------- Live guidance ----------

async function startGuidance() {
  if (!currentRoute) return;
  if (!DEMO_SPEED && !lastFix) {
    setStatus('עדיין מחפש את המיקום שלך. נסו שוב בעוד רגע.');
    return;
  }
  const compassOk = await enableCompass(); // first, while the tap still counts (iPhone asks here)
  keepScreenOn();

  const steps = normalizeSteps(currentRoute);
  guide = new Guide(steps);
  guiding = true;
  form.hidden = true;
  $('route').hidden = true;
  $('guide').hidden = false;
  $('demo-badge').hidden = !DEMO_SPEED;
  setStatus('');
  map.setZoom(18);

  if (DEMO_SPEED) {
    startDemo(steps);
    return;
  }
  const heading = compassOk ? await waitForHeading() : null;
  map.panTo(userPos);
  handle(guide.start(lastFix, heading));
}

function finishGuidance() {
  guiding = false;
  clearInterval(demoTimer);
  allowScreenOff();
  $('guide').hidden = true;
  form.hidden = false;
  $('route').hidden = false;
  setStatus('לאן הולכים עכשיו?');
}

async function reroute() {
  if (rerouting || !lastFix) return;
  rerouting = true;
  try {
    userPos = { lat: lastFix.lat, lng: lastFix.lng };
    const route = await computeRoute(currentDestination, currentMode);
    if (!route) throw new Error('no route');
    currentRoute = route;
    await drawRoute(route);
    guide = new Guide(normalizeSteps(route));
    handle(guide.start(lastFix, compassHeading()).slice(1)); // skip "יוצאים לדרך"
  } catch (err) {
    console.error(err);
    handle([{ say: say.rerouteFailed }]);
  } finally {
    rerouting = false;
  }
}

// ---------- Demo mode ----------

/** Simulated GPS fixes along the route: walking at 1.4 m/s, bus at 9 m/s, times DEMO_SPEED. */
function* demoFixes(steps, speedup) {
  const still = (p) => ({ lat: p.lat, lng: p.lng, accuracy: 5, speed: 0, heading: null });
  for (let k = 0; k < 6; k++) yield still(steps[0].path[0]); // time to listen and turn around
  for (const s of steps) {
    const speed = s.kind === 'transit' ? 9 : 1.4;
    if (s.kind === 'transit') {
      for (let k = 0; k < 6; k++) yield still(s.path[0]); // waiting for the bus
    }
    const perTick = speed * speedup;
    let prev = s.path[0];
    for (let d = perTick; ; d += perTick) {
      const p = pointAlong(s.path, Math.min(d, s.length)); // always lands exactly on the step's end
      yield { lat: p.lat, lng: p.lng, accuracy: 5, speed, heading: bearing(prev, p) };
      prev = p;
      if (d >= s.length) break;
    }
  }
}

function startDemo(steps) {
  const first = steps[0];
  const start = { ...first.path[0], accuracy: 5, speed: 0, heading: null, time: Date.now() };
  // Pretend the user faces 90° to the left of the path, to show the "turn right" orientation.
  const facing = (bearing(first.path[0], pointAlong(first.path, 15)) + 270) % 360;
  lastFix = start;
  userPos = { lat: start.lat, lng: start.lng };
  showUser(start, 5);
  map.panTo(userPos);
  handle(guide.start(start, first.kind === 'walk' ? facing : null));

  const fixes = demoFixes(steps, DEMO_SPEED);
  demoTimer = setInterval(() => {
    const next = fixes.next();
    if (next.done || !guiding) {
      clearInterval(demoTimer);
      return;
    }
    onFix({ ...next.value, time: Date.now() });
  }, 1000);
}

// ---------- Voice input ----------

function setUpVoiceInput() {
  const Recognition = window.SpeechRecognition || window.webkitSpeechRecognition;
  const mic = $('mic');
  if (!Recognition) {
    mic.hidden = true;
    return;
  }
  mic.addEventListener('click', () => {
    const rec = new Recognition();
    rec.lang = 'he-IL';
    rec.interimResults = false;
    rec.onresult = (e) => {
      destinationInput.value = e.results[0][0].transcript;
      form.requestSubmit();
    };
    rec.onerror = () => setStatus('לא שמעתי. נסו שוב.');
    rec.start();
    setStatus('מקשיב… אמרו לאן ללכת.');
  });
}

// ---------- Start ----------

form.addEventListener('submit', async (e) => {
  e.preventDefault();
  const destination = destinationInput.value.trim();
  const mode = form.elements.mode.value;
  if (!userPos) {
    setStatus('עדיין מחפש את המיקום שלך. נסו שוב בעוד רגע.');
    return;
  }
  goButton.disabled = true;
  setStatus('מחשב מסלול…');
  try {
    const route = await computeRoute(destination, mode);
    if (!route) {
      setStatus('לא נמצא מסלול. נסו יעד מדויק יותר, למשל עם שם העיר.');
      return;
    }
    currentRoute = route;
    currentDestination = destination;
    currentMode = mode;
    await drawRoute(route);
    showSteps(route, mode);
    setStatus('המסלול מוכן.');
  } catch (err) {
    console.error(err);
    setStatus('לא הצלחתי לחשב מסלול. בדקו את היעד ואת החיבור לאינטרנט.');
  } finally {
    goButton.disabled = false;
  }
});

$('speak').addEventListener('click', () => speak(lastSentences));
$('start').addEventListener('click', startGuidance);
$('repeat').addEventListener('click', () => {
  if (guide && lastFix) handle(guide.repeat(lastFix).map((e) => ({ ...e, urgent: true })));
});
$('stop').addEventListener('click', () => {
  speak([say.stopped]);
  finishGuidance();
});

async function main() {
  const key = await getApiKey();
  if (!key) {
    askForKey();
    return;
  }
  try {
    await loadGoogleMaps(key);
    await initMap();
  } catch (err) {
    console.error(err);
    setStatus('המפה לא נטענה. בדקו את החיבור לאינטרנט.');
    return;
  }
  setUpVoiceInput();
  startTracking();
}

main();
