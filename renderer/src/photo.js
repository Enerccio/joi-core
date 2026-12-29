// One photo of a character: the server (BodyCameraImpl) opens this page in a browser without a window and takes the picture it sends.
// request.json, beside the page, says what is on it: {model: url, toggles: [{mesh, key, hides, shown}],
// colors: [{material, hue, saturation, brightness, tint, glow}], clips: [url...],
// sequence: {steps: [{src, ...}], loop, face}, moment: 0..1 (where in the animation), expression, weight,
// photo: {width, height, framing, angle, elevation, background}} (see playSequence and takePhoto of joi-model-viewer.js).
// The picture is posted to "photo" (a JPEG), or what went wrong to "error" (text).
import './generated/joi-model-viewer.js';

// an animation may be minutes long: she is moved on by this much at most
const LONGEST_SECONDS = 12;

const viewer = document.getElementById('viewer');

function once(good, bad) {
  return new Promise((resolve, reject) => {
    viewer.addEventListener(good, event => resolve(event.detail), {once: true});
    viewer.addEventListener(bad, event => reject(new Error(event.detail.message)), {once: true});
  });
}

async function take() {
  const request = await (await fetch('request.json')).json();
  const loaded = once('model-info', 'model-error');
  viewer.setAttribute('src', request.model);
  await loaded;
  viewer.setToggles(JSON.stringify(request.toggles || []));
  viewer.setColors(JSON.stringify(request.colors || []));
  // open, never blinking: a photo with the eyes shut by chance is a bad one
  viewer.setFace({eyes: 'wide', mood: null,
    shown: request.expression ? {expression: request.expression, weight: request.weight, seconds: 60} : null});
  let seconds = 0;
  if (request.sequence) {
    request.clips.forEach((url, index) => viewer.setAttribute('animation-src-' + index, url));
    const started = once('animation-started', 'animation-error');
    viewer.playSequence(request.sequence);
    seconds = Math.min(LONGEST_SECONDS, (await started).duration * request.moment);
  }
  const url = viewer.takePhoto({...request.photo, seconds});
  const answer = await fetch('photo', {method: 'POST', body: await (await fetch(url)).blob()});
  if (!answer.ok) {
    throw new Error('HTTP ' + answer.status);
  }
}

take().catch(error => fetch('error', {method: 'POST', body: String(error && error.message || error)}));
