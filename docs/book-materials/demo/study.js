// The build script embeds the five local JPEG maps here for offline use.
const embedded = /*__MAPS__*/ {};

const width = 360;
const height = 540;
const covers = [...document.querySelectorAll('.face canvas')];
const strips = [];
const coverMaterials = [];
const stripMaterials = [];
const base = [53, 69, 82];
const light = document.querySelector('#light');
const tilt = document.querySelector('#tilt');
const motion = document.querySelector('#motion');

const clamp = (value, min, max) => Math.max(min, Math.min(max, value));

function randomGenerator(seed) {
  return () => {
    seed = (Math.imul(seed, 1664525) + 1013904223) >>> 0;
    return seed / 4294967296;
  };
}

function loadMap(base64) {
  return new Promise((resolve, reject) => {
    const image = new Image();
    image.onload = () => {
      const canvas = document.createElement('canvas');
      canvas.width = canvas.height = 1024;
      const context = canvas.getContext('2d', {willReadFrequently: true});
      context.drawImage(image, 0, 0, 1024, 1024);
      resolve(context.getImageData(0, 0, 1024, 1024).data);
    };
    image.onerror = reject;
    image.src = 'data:image/jpeg;base64,' + base64;
  });
}

// Per-pixel tangent normals, albedo detail and roughness. Kind 0 uses the
// Poly Haven maps, kind 1 uses a shallow regular weave, and kind 2 matte paper.
function makeMaterial(kind, maps, w = width, h = height) {
  const random = randomGenerator(835 + kind);
  const data = new Float32Array(w * h * 4);
  const [color1, color2, normal, roughness, occlusion] = maps || [];
  const luminance = (map, i) =>
    (map[i] * 0.2126 + map[i + 1] * 0.7152 + map[i + 2] * 0.0722) / 255;

  for (let y = 0; y < h; y++) {
    for (let x = 0; x < w; x++) {
      const i = (y * w + x) * 4;
      let nx = 0, ny = 0, tone = 0, gloss = 0;
      if (kind === 0 && maps) {
        // The strip samples at native resolution. Covers use a finer scale.
        const scale = w === 640 ? 1 : 2;
        const u = (x * scale) % 1024, v = (y * scale) % 1024;
        const j = (v * 1024 + u) * 4;
        const left = (v * 1024 + ((u + 1020) % 1024)) * 4;
        const right = (v * 1024 + ((u + 4) % 1024)) * 4;
        const up = (((v + 1020) % 1024) * 1024 + u) * 4;
        const down = (((v + 4) % 1024) * 1024 + u) * 4;
        nx = (normal[j] / 127.5 - 1) * 0.85;
        ny = (normal[j + 1] / 127.5 - 1) * 0.85;
        // High-pass the color to suppress broad wear and folds.
        const center = (luminance(color1, j) + luminance(color2, j)) * 0.5;
        const surrounding = (luminance(color1, left) + luminance(color1, right)
          + luminance(color1, up) + luminance(color1, down)) * 0.25;
        tone = clamp(center - surrounding, -0.16, 0.16) * 72;
        tone += clamp(luminance(occlusion, j) - 0.7, -0.3, 0.3) * 3;
        gloss = luminance(roughness, j);
      } else if (kind === 1) {
        const a = x * 2 * Math.PI / 3.4, b = y * 2 * Math.PI / 3.4;
        const over = ((Math.floor(x / 3.4) + Math.floor(y / 3.4)) & 1) ? 1 : -1;
        nx = Math.cos(a) * (0.14 + 0.045 * over);
        ny = Math.cos(b) * (0.14 - 0.045 * over);
        tone = (Math.sin(a) + Math.sin(b)) * 0.65 + (random() - 0.5) * 0.9;
        gloss = 0.65;
      } else {
        nx = (random() - 0.5) * 0.045;
        ny = (random() - 0.5) * 0.045;
        tone = (random() - 0.5) * 2.2;
        gloss = 0.9;
      }
      data[i] = nx;
      data[i + 1] = ny;
      data[i + 2] = tone;
      data[i + 3] = gloss;
    }
  }
  return data;
}

function render() {
  const angle = +light.value * Math.PI / 180, tiltAngle = +tilt.value * Math.PI / 180;
  // Rotate light and half-vector into the cover's tangent space.
  const lx = Math.sin(angle - tiltAngle) * 0.85, ly = -0.34;
  const lz = Math.cos(angle - tiltAngle) * 0.85;
  const hx = Math.sin(angle * 0.5 - tiltAngle) * 0.9;
  const hz = Math.cos(angle * 0.5 - tiltAngle) * 0.9;
  [...covers, ...strips].forEach((canvas, index) => {
    const kind = index % 3;
    const data = index < 3 ? coverMaterials[kind] : stripMaterials[kind];
    if (!data) return;
    const w = canvas.width, h = canvas.height;
    const context = canvas.getContext('2d');
    const image = context.createImageData(w, h), pixels = image.data;
    for (let y = 0; y < h; y++) {
      for (let x = 0; x < w; x++) {
        const i = (y * w + x) * 4;
        const nx = data[i], ny = data[i + 1], z = 1 / Math.sqrt(1 + nx * nx + ny * ny);
        const diffuse = (nx * lx + ny * ly + lz) * z;
        const field = (x / w - 0.5) * 0.36;
        const specular = Math.pow(Math.max(0, (nx * (hx + field) - ny * 0.13 + hz) * z), kind === 2 ? 12 : 20);
        const broad = Math.pow(Math.max(0, hz + field * hx), 12);
        const shade = (diffuse - lz) * (kind === 2 ? 17 : 43)
          + specular * (kind === 2 ? 8 : 15) + broad * 14;
        const edge = 1 - 0.035 * Math.pow((x / w - 0.5) * 2, 2);
        const value = data[i + 2] + shade;
        pixels[i] = clamp((base[0] + value * 1.12) * edge, 0, 255);
        pixels[i + 1] = clamp((base[1] + value) * edge, 0, 255);
        pixels[i + 2] = clamp((base[2] + value * 0.85) * edge, 0, 255);
        pixels[i + 3] = 255;
      }
    }
    context.putImageData(image, 0, 0);
  });
}

document.querySelectorAll('.sample').forEach((sample, index) => {
  const strip = document.createElement('div');
  strip.className = 'swatch';
  const canvas = document.createElement('canvas');
  canvas.width = 640;
  canvas.height = 112;
  canvas.setAttribute('aria-label', [
    'Book Pattern surface detail', 'Procedural weave surface detail', 'Matte paper surface detail',
  ][index]);
  strip.append(canvas);
  sample.querySelector('.stage').after(strip);
  strips.push(canvas);
});

function update() {
  document.querySelector('#lightValue').value = light.value + '°';
  document.querySelector('#tiltValue').value = tilt.value + '°';
  document.querySelectorAll('.book').forEach(book => {
    book.style.setProperty('--tilt', tilt.value + 'deg');
    book.style.setProperty('--shine', clamp(28 + (+light.value - +tilt.value) * 0.15, 15, 43) + '%');
  });
  render();
}

let animating = false, animationFrame = 0, pendingFrame = 0, start = 0;

function queue() {
  if (!pendingFrame) {
    pendingFrame = requestAnimationFrame(() => {
      pendingFrame = 0;
      update();
    });
  }
}

function tick(now) {
  if (!animating) return;
  if (!start) start = now;
  light.value = Math.round(68 * Math.sin((now - start) / 1450));
  queue();
  animationFrame = requestAnimationFrame(tick);
}

function stop() {
  animating = false;
  cancelAnimationFrame(animationFrame);
  start = 0;
  motion.textContent = 'Animate light';
  motion.setAttribute('aria-pressed', 'false');
}

motion.onclick = () => {
  if (animating) {
    stop();
    return;
  }
  animating = true;
  motion.textContent = 'Pause light';
  motion.setAttribute('aria-pressed', 'true');
  animationFrame = requestAnimationFrame(tick);
};
light.oninput = () => { stop(); queue(); };
tilt.oninput = queue;
document.querySelector('#reset').onclick = () => {
  stop();
  light.value = -32;
  tilt.value = -12;
  queue();
};

for (const kind of [1, 2]) {
  coverMaterials[kind] = makeMaterial(kind);
  stripMaterials[kind] = makeMaterial(kind, null, 640, 112);
}
update();
Promise.all(Object.values(embedded).map(loadMap)).then(maps => {
  coverMaterials[0] = makeMaterial(0, maps);
  stripMaterials[0] = makeMaterial(0, maps, 640, 112);
  queue();
}).catch(() => {
  // A failed local image decode falls back to the procedural weave.
  coverMaterials[0] = makeMaterial(1);
  stripMaterials[0] = makeMaterial(1, null, 640, 112);
  queue();
});
