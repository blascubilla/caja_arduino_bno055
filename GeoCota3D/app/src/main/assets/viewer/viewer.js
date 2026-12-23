// GeoCota 3D – visor Three.js.
// API expuesta en window.GeoCota (la llama Kotlin con evaluateJavascript):
//   load(payload) · setExaggeration(v) · setView('orbit'|'top'|'side') · highlight(track, index)
//   clearHighlight() · setMapVisible(bool) · setWaterLevel(h | null)
// Eventos hacia Kotlin (window.Android, @JavascriptInterface):
//   onReady() · onPointSelected(track, index) · onJsError(msg)

import * as THREE from 'three';
import { OrbitControls } from 'three/addons/controls/OrbitControls.js';

const bridge = window.Android || null;
const msgEl = document.getElementById('msg');
const attrEl = document.getElementById('attr');
const emptyEl = document.getElementById('empty');

function showError(text) {
  msgEl.textContent = text;
  msgEl.style.display = 'block';
  if (bridge && bridge.onJsError) bridge.onJsError(String(text));
}
window.addEventListener('error', (e) => showError('Error del visor: ' + e.message));

// ------------------------------------------------------------------ escena
const renderer = new THREE.WebGLRenderer({ antialias: true });
renderer.setPixelRatio(Math.min(window.devicePixelRatio || 1, 2));
renderer.setSize(window.innerWidth, window.innerHeight);
document.body.appendChild(renderer.domElement);

const scene = new THREE.Scene();
scene.background = new THREE.Color(0x0d1117);

const camera = new THREE.PerspectiveCamera(50, window.innerWidth / window.innerHeight, 0.5, 500000);
camera.position.set(400, 400, 400);

const controls = new OrbitControls(camera, renderer.domElement);
controls.enableDamping = true;
controls.dampingFactor = 0.08;
controls.screenSpacePanning = false;          // paneo sobre el plano del suelo, como un mapa
controls.maxPolarAngle = Math.PI / 2;         // no pasar por debajo del suelo
controls.touches = { ONE: THREE.TOUCH.ROTATE, TWO: THREE.TOUCH.DOLLY_PAN };

scene.add(new THREE.HemisphereLight(0xffffff, 0x445566, 1.7));
const sun = new THREE.DirectionalLight(0xffffff, 1.1);
sun.position.set(0.6, 1, 0.4);
scene.add(sun);

const world = new THREE.Group();     // tracks y marcadores (se reconstruye con la exageración)
const ground = new THREE.Group();    // grilla + mapa
const overlay = new THREE.Group();   // agua simulada + punto resaltado
scene.add(ground, world, overlay);

const state = {
  payload: null,
  exaggeration: 5,
  showMap: true,
  water: null,
  highlight: null,          // {track, index}
  view: 'orbit',
  extent: 500,
  center: new THREE.Vector3(),
  bounds: null,             // {minX,maxX,minZ,maxZ}
  pickables: [],
  projected: [],
  framed: false,
  map: { mesh: null, latLonBox: null, loading: false, token: 0 },
};

// ------------------------------------------------------------------ utilidades
const R_EARTH = 6371008.8;
const DEG = Math.PI / 180;

function project(lat, lon) {
  const o = state.payload.origin;
  const x = (lon - o.lon) * DEG * R_EARTH * Math.cos(o.lat * DEG);
  const z = -(lat - o.lat) * DEG * R_EARTH; // norte = −Z
  return [x, z];
}

const STOPS = [
  [0.00, [0xd7, 0x19, 0x1c]],  // rojo: más bajo (riesgo de agua)
  [0.25, [0xf4, 0x6d, 0x43]],  // naranja
  [0.50, [0xfe, 0xe0, 0x8b]],  // amarillo
  [0.75, [0x66, 0xbd, 0x63]],  // verde
  [1.00, [0x2b, 0x83, 0xba]],  // azul: más alto (seguro)
];
function ramp(t, out) {
  t = Math.min(1, Math.max(0, t));
  for (let i = 0; i < STOPS.length - 1; i++) {
    const [t0, c0] = STOPS[i];
    const [t1, c1] = STOPS[i + 1];
    if (t <= t1) {
      const f = (t - t0) / (t1 - t0);
      return out.setRGB(
        (c0[0] + (c1[0] - c0[0]) * f) / 255,
        (c0[1] + (c1[1] - c0[1]) * f) / 255,
        (c0[2] + (c1[2] - c0[2]) * f) / 255,
        THREE.SRGBColorSpace,
      );
    }
  }
  const c = STOPS[STOPS.length - 1][1];
  return out.setRGB(c[0] / 255, c[1] / 255, c[2] / 255, THREE.SRGBColorSpace);
}

function scaleMin() { return state.payload.scale.min; }
function scaleRange() { const s = state.payload.scale; return Math.max(s.max - s.min, 0.5); }
function yOf(h) { return (h - scaleMin()) * state.exaggeration; }

function fmtH(h) { return (h >= 0 ? '+' : '') + h.toFixed(2) + ' m'; }
function fmtD(d) { return d >= 1000 ? (d / 1000).toFixed(2) + ' km' : d.toFixed(0) + ' m'; }

function disposeGroup(g, keep) {
  for (let i = g.children.length - 1; i >= 0; i--) {
    const o = g.children[i];
    if (keep && keep.includes(o)) continue;
    o.traverse((c) => {
      if (c.geometry) c.geometry.dispose();
      if (c.material) {
        const mats = Array.isArray(c.material) ? c.material : [c.material];
        mats.forEach((m) => { if (m.map) m.map.dispose(); m.dispose(); });
      }
    });
    g.remove(o);
  }
}

function makeLabel(text, bg) {
  const canvas = document.createElement('canvas');
  const ctx = canvas.getContext('2d');
  const font = 'bold 44px sans-serif';
  ctx.font = font;
  const w = Math.ceil(ctx.measureText(text).width) + 40;
  canvas.width = w; canvas.height = 72;
  ctx.font = font;
  ctx.fillStyle = bg;
  const r = 16;
  ctx.beginPath();
  ctx.moveTo(r, 0); ctx.lineTo(w - r, 0); ctx.quadraticCurveTo(w, 0, w, r);
  ctx.lineTo(w, 72 - r); ctx.quadraticCurveTo(w, 72, w - r, 72);
  ctx.lineTo(r, 72); ctx.quadraticCurveTo(0, 72, 0, 72 - r);
  ctx.lineTo(0, r); ctx.quadraticCurveTo(0, 0, r, 0);
  ctx.fill();
  ctx.fillStyle = '#ffffff';
  ctx.textBaseline = 'middle';
  ctx.fillText(text, 20, 38);
  const tex = new THREE.CanvasTexture(canvas);
  tex.colorSpace = THREE.SRGBColorSpace;
  const mat = new THREE.SpriteMaterial({ map: tex, sizeAttenuation: false, depthTest: false, transparent: true });
  const sprite = new THREE.Sprite(mat);
  const hgt = 0.045;
  sprite.scale.set(hgt * (w / 72), hgt, 1);
  sprite.center.set(0.5, 0);
  sprite.renderOrder = 20;
  return sprite;
}

function makePin(x, z, y, color, text) {
  const g = new THREE.Group();
  const ext = state.extent;
  const stem = ext * 0.05 + scaleRange() * state.exaggeration * 0.25;
  const ball = new THREE.Mesh(
    new THREE.SphereGeometry(Math.max(2, ext / 160), 20, 14),
    new THREE.MeshLambertMaterial({ color }),
  );
  ball.position.set(x, y, z);
  const line = new THREE.Line(
    new THREE.BufferGeometry().setFromPoints([new THREE.Vector3(x, 0, z), new THREE.Vector3(x, y + stem, z)]),
    new THREE.LineBasicMaterial({ color }),
  );
  const label = makeLabel(text, '#' + new THREE.Color(color).getHexString() + 'dd');
  label.position.set(x, y + stem, z);
  g.add(ball, line, label);
  return g;
}

// ------------------------------------------------------------------ construcción
function computeBounds() {
  const p = state.payload;
  state.projected = p.tracks.map((t) => t.points.map((q) => project(q[0], q[1])));
  let minX = Infinity, maxX = -Infinity, minZ = Infinity, maxZ = -Infinity;
  state.projected.forEach((pts) => pts.forEach(([x, z]) => {
    if (x < minX) minX = x; if (x > maxX) maxX = x;
    if (z < minZ) minZ = z; if (z > maxZ) maxZ = z;
  }));
  if (!isFinite(minX)) { minX = maxX = minZ = maxZ = 0; }
  state.bounds = { minX, maxX, minZ, maxZ };
  state.extent = Math.max(maxX - minX, maxZ - minZ, 60);
  state.center.set((minX + maxX) / 2, 0, (minZ + maxZ) / 2);
}

function buildTracks() {
  disposeGroup(world);
  state.pickables = [];
  const p = state.payload;
  const min = scaleMin();
  const range = scaleRange();
  const ribbonW = Math.max(3, state.extent / 220);
  const color = new THREE.Color();

  p.tracks.forEach((t, ti) => {
    const pts = state.projected[ti];
    const n = pts.length;
    if (n === 0) return;
    const primary = t.role !== 'secondary';
    const zone = t.role === 'zone';     // mapa de zona: a color, sin pines propios

    const wallPos = new Float32Array(n * 6), wallCol = new Float32Array(n * 6);
    const ribPos = new Float32Array(n * 6), ribCol = new Float32Array(n * 6);
    const linePts = [];
    for (let i = 0; i < n; i++) {
      const [x, z] = pts[i];
      const h = t.points[i][2];
      const y = yOf(h);
      ramp((h - min) / range, color);
      const k = i * 6;
      // Muro: base (plano de la cota mínima) → cota del punto.
      wallPos.set([x, 0, z, x, y, z], k);
      wallCol.set([color.r * 0.35, color.g * 0.35, color.b * 0.35, color.r, color.g, color.b], k);
      // Cinta superior (la "calle"), perpendicular a la dirección de marcha.
      const a = pts[Math.max(0, i - 1)], b = pts[Math.min(n - 1, i + 1)];
      let dx = b[0] - a[0], dz = b[1] - a[1];
      const len = Math.hypot(dx, dz) || 1;
      dx /= len; dz /= len;
      const px = -dz * ribbonW / 2, pz = dx * ribbonW / 2;
      const yr = y + 0.02 * state.exaggeration;
      ribPos.set([x + px, yr, z + pz, x - px, yr, z - pz], k);
      ribCol.set([color.r, color.g, color.b, color.r, color.g, color.b], k);
      linePts.push(new THREE.Vector3(x, yr + 0.05, z));
    }
    const idx = [];
    for (let i = 0; i < n - 1; i++) {
      const a = 2 * i, b = 2 * i + 1, c = 2 * i + 2, d = 2 * i + 3;
      idx.push(a, c, b, b, c, d);
    }
    const mk = (pos, col) => {
      const g = new THREE.BufferGeometry();
      g.setAttribute('position', new THREE.BufferAttribute(pos, 3));
      g.setAttribute('color', new THREE.BufferAttribute(col, 3));
      g.setIndex(idx);
      g.computeVertexNormals();
      return g;
    };
    const wall = new THREE.Mesh(mk(wallPos, wallCol), new THREE.MeshBasicMaterial({
      vertexColors: true, transparent: true, opacity: primary ? 0.55 : 0.22,
      side: THREE.DoubleSide, depthWrite: false,
    }));
    const rib = new THREE.Mesh(mk(ribPos, ribCol), new THREE.MeshBasicMaterial({
      vertexColors: true, side: THREE.DoubleSide, transparent: !primary, opacity: primary ? 1 : 0.7,
    }));
    wall.userData.track = ti; rib.userData.track = ti;
    wall.renderOrder = primary ? 2 : 1;
    world.add(wall, rib);
    state.pickables.push(rib, wall);

    if (!primary || n === 1) {
      const line = new THREE.Line(
        new THREE.BufferGeometry().setFromPoints(linePts),
        new THREE.LineBasicMaterial({ color: primary ? 0xffffff : 0xe6edf3, transparent: true, opacity: 0.8 }),
      );
      world.add(line);
    }

    if (primary && !zone) {
      const mi = t.minIndex, ma = t.maxIndex;
      if (mi >= 0 && mi < n) {
        const [x, z] = pts[mi];
        world.add(makePin(x, z, yOf(t.points[mi][2]), 0xd7191c, 'MÍN ' + fmtH(t.points[mi][2])));
      }
      if (ma >= 0 && ma < n && ma !== mi) {
        const [x, z] = pts[ma];
        world.add(makePin(x, z, yOf(t.points[ma][2]), 0x2b83ba, 'MÁX ' + fmtH(t.points[ma][2])));
      }
      const zi = (t.zeroIndex >= 0 && t.zeroIndex < n) ? t.zeroIndex : 0;
      const [x0, z0] = pts[zi];
      const zero = makePin(x0, z0, yOf(t.points[zi][2]), 0x8b949e, '0 m');
      zero.scale.set(1, 1, 1);
      world.add(zero);
    }
  });

  (p.critical || []).forEach((c) => {
    const [x, z] = project(c.lat, c.lon);
    const color = (typeof c.color === 'number') ? c.color : 0xff7b00;
    const text = (typeof c.color === 'number') ? (c.label || fmtH(c.h)) : '⚠ ' + (c.label || fmtH(c.h));
    world.add(makePin(x, z, yOf(c.h), color, text));
  });

  emptyEl.style.display = p.tracks.some((t) => t.points.length > 0) ? 'none' : 'flex';
  buildWater();
  placeHighlight();
}

function buildGrid() {
  disposeGroup(ground, state.map.mesh ? [state.map.mesh] : []);
  const size = Math.pow(10, Math.ceil(Math.log10(state.extent * 1.6)));
  const grid = new THREE.GridHelper(size, 40, 0x30363d, 0x1c2128);
  grid.position.set(state.center.x, -0.1, state.center.z);
  ground.add(grid);
  if (state.map.mesh) state.map.mesh.visible = state.showMap;
}

// ------------------------------------------------------------------ mapa base (teselas XYZ)
function lon2tile(lon, z) { return Math.floor((lon + 180) / 360 * Math.pow(2, z)); }
function lat2tile(lat, z) {
  const r = lat * DEG;
  return Math.floor((1 - Math.log(Math.tan(r) + 1 / Math.cos(r)) / Math.PI) / 2 * Math.pow(2, z));
}
function tile2lon(x, z) { return x / Math.pow(2, z) * 360 - 180; }
function tile2lat(y, z) {
  const n = Math.PI - 2 * Math.PI * y / Math.pow(2, z);
  return Math.atan(0.5 * (Math.exp(n) - Math.exp(-n))) / DEG;
}

function trackLatLonBox() {
  let s = 90, n = -90, w = 180, e = -180;
  state.payload.tracks.forEach((t) => t.points.forEach((q) => {
    if (q[0] < s) s = q[0]; if (q[0] > n) n = q[0];
    if (q[1] < w) w = q[1]; if (q[1] > e) e = q[1];
  }));
  return { s, n, w, e };
}

function boxContains(a, b) { return a && b.s >= a.s && b.n <= a.n && b.w >= a.w && b.e <= a.e; }

function maybeLoadMap() {
  const p = state.payload;
  if (!state.showMap || !p.tileUrl || p.tracks.every((t) => t.points.length === 0)) return;
  const need = trackLatLonBox();
  if (boxContains(state.map.latLonBox, need) || state.map.loading) return;
  // Margen generoso para no recargar a cada punto en modo en vivo.
  const latM = Math.max((need.n - need.s) * 0.35, 0.004);
  const lonM = Math.max((need.e - need.w) * 0.35, 0.004);
  const box = { s: need.s - latM, n: need.n + latM, w: need.w - lonM, e: need.e + lonM };
  let z = 18, x0, x1, y0, y1;
  for (; z >= 3; z--) {
    x0 = lon2tile(box.w, z); x1 = lon2tile(box.e, z);
    y0 = lat2tile(box.n, z); y1 = lat2tile(box.s, z);
    if ((x1 - x0 + 1) * (y1 - y0 + 1) <= 36) break;
  }
  const cols = x1 - x0 + 1, rows = y1 - y0 + 1;
  const canvas = document.createElement('canvas');
  canvas.width = cols * 256; canvas.height = rows * 256;
  const ctx = canvas.getContext('2d');
  ctx.fillStyle = '#1c2128';
  ctx.fillRect(0, 0, canvas.width, canvas.height);
  const token = ++state.map.token;
  state.map.loading = true;
  let ok = 0;
  const jobs = [];
  for (let ty = y0; ty <= y1; ty++) {
    for (let tx = x0; tx <= x1; tx++) {
      const url = p.tileUrl.replace('{z}', z).replace('{x}', tx).replace('{y}', ty);
      jobs.push(new Promise((resolve) => {
        const img = new Image();
        img.crossOrigin = 'anonymous';
        img.onload = () => { ctx.drawImage(img, (tx - x0) * 256, (ty - y0) * 256); ok++; resolve(); };
        img.onerror = () => resolve();
        img.src = url;
      }));
    }
  }
  Promise.all(jobs).then(() => {
    state.map.loading = false;
    if (token !== state.map.token) return;
    if (ok === 0) {
      attrEl.style.display = 'none';
      return; // sin conexión: queda la grilla
    }
    // Atenuar el mapa para que los colores del track resalten.
    ctx.fillStyle = 'rgba(13,17,23,0.35)';
    ctx.fillRect(0, 0, canvas.width, canvas.height);
    const west = tile2lon(x0, z), east = tile2lon(x1 + 1, z);
    const north = tile2lat(y0, z), south = tile2lat(y1 + 1, z);
    const [xw, zn] = project(north, west);
    const [xe, zs] = project(south, east);
    const tex = new THREE.CanvasTexture(canvas);
    tex.colorSpace = THREE.SRGBColorSpace;
    tex.anisotropy = renderer.capabilities.getMaxAnisotropy();
    const geo = new THREE.PlaneGeometry(xe - xw, zs - zn);
    geo.rotateX(-Math.PI / 2);
    const mesh = new THREE.Mesh(geo, new THREE.MeshBasicMaterial({ map: tex }));
    mesh.position.set((xw + xe) / 2, -0.2, (zn + zs) / 2);
    mesh.renderOrder = -1;
    if (state.map.mesh) {
      ground.remove(state.map.mesh);
      state.map.mesh.geometry.dispose();
      state.map.mesh.material.map.dispose();
      state.map.mesh.material.dispose();
    }
    state.map.mesh = mesh;
    state.map.latLonBox = { s: south, n: north, w: west, e: east };
    mesh.visible = state.showMap;
    ground.add(mesh);
    attrEl.textContent = p.attribution || '';
    attrEl.style.display = state.showMap && p.attribution ? 'block' : 'none';
  });
}

// ------------------------------------------------------------------ agua simulada y resaltado
function buildWater() {
  disposeGroup(overlay, state.hlGroup ? [state.hlGroup] : []);
  if (state.water === null || state.water === undefined || !state.payload) return;
  const size = state.extent * 1.3;
  const geo = new THREE.PlaneGeometry(size, size);
  geo.rotateX(-Math.PI / 2);
  const mesh = new THREE.Mesh(geo, new THREE.MeshBasicMaterial({
    color: 0x1e88e5, transparent: true, opacity: 0.3, depthWrite: false, side: THREE.DoubleSide,
  }));
  mesh.position.set(state.center.x, Math.max(0, yOf(state.water)), state.center.z);
  mesh.renderOrder = 5;
  overlay.add(mesh);
}

function placeHighlight() {
  if (state.hlGroup) {
    overlay.remove(state.hlGroup);
    state.hlGroup.traverse((c) => {
      if (c.geometry) c.geometry.dispose();
      if (c.material) { if (c.material.map) c.material.map.dispose(); c.material.dispose(); }
    });
    state.hlGroup = null;
  }
  const hl = state.highlight;
  if (!hl || !state.payload) return;
  const t = state.payload.tracks[hl.track];
  if (!t || hl.index < 0 || hl.index >= t.points.length) return;
  const [x, z] = state.projected[hl.track][hl.index];
  const q = t.points[hl.index];
  const y = yOf(q[2]);
  const g = new THREE.Group();
  const ball = new THREE.Mesh(
    new THREE.SphereGeometry(Math.max(2.5, state.extent / 120), 20, 14),
    new THREE.MeshBasicMaterial({ color: 0xffeb3b }),
  );
  ball.position.set(x, y, z);
  const line = new THREE.Line(
    new THREE.BufferGeometry().setFromPoints([new THREE.Vector3(x, 0, z), new THREE.Vector3(x, y, z)]),
    new THREE.LineBasicMaterial({ color: 0xffeb3b }),
  );
  const label = makeLabel(fmtH(q[2]) + ' · ' + fmtD(q[3]), '#000000cc');
  label.position.set(x, y + state.extent * 0.02, z);
  g.add(ball, line, label);
  state.hlGroup = g;
  overlay.add(g);
}

// ------------------------------------------------------------------ cámara
function principalAxisAngle() {
  const pts = state.projected[0] || [];
  if (pts.length < 2) return 0;
  let mx = 0, mz = 0;
  pts.forEach(([x, z]) => { mx += x; mz += z; });
  mx /= pts.length; mz /= pts.length;
  let sxx = 0, szz = 0, sxz = 0;
  pts.forEach(([x, z]) => { const dx = x - mx, dz = z - mz; sxx += dx * dx; szz += dz * dz; sxz += dx * dz; });
  return 0.5 * Math.atan2(2 * sxz, sxx - szz);
}

function viewPose(mode) {
  const c = state.center.clone();
  // En pantallas verticales el FOV horizontal es menor: alejar la cámara en proporción.
  const fit = Math.max(1, 1 / Math.max(camera.aspect, 0.3));
  const ext = state.extent * fit;
  c.y = scaleRange() * state.exaggeration / 2;
  let pos;
  if (mode === 'top') {
    pos = new THREE.Vector3(c.x, c.y + ext * 1.2, c.z + 0.01);
  } else if (mode === 'side') {
    const th = principalAxisAngle();
    // Mirar perpendicular al eje principal del recorrido: se ve el perfil completo.
    pos = new THREE.Vector3(c.x - Math.sin(th) * ext * 1.1, c.y, c.z + Math.cos(th) * ext * 1.1);
  } else {
    pos = new THREE.Vector3(c.x + ext * 0.35, c.y + ext * 0.65, c.z + ext * 0.85);
  }
  return { pos, target: c };
}

let anim = null;
function goTo(mode, animate) {
  state.view = mode;
  const { pos, target } = viewPose(mode);
  if (!animate) {
    camera.position.copy(pos);
    controls.target.copy(target);
    controls.update();
    return;
  }
  anim = {
    t0: performance.now(), dur: 700,
    fromPos: camera.position.clone(), fromTarget: controls.target.clone(),
    toPos: pos, toTarget: target,
  };
}

function stepAnim(now) {
  if (!anim) return;
  let f = (now - anim.t0) / anim.dur;
  if (f >= 1) f = 1;
  const e = f < 0.5 ? 2 * f * f : 1 - Math.pow(-2 * f + 2, 2) / 2;
  camera.position.lerpVectors(anim.fromPos, anim.toPos, e);
  controls.target.lerpVectors(anim.fromTarget, anim.toTarget, e);
  if (f === 1) anim = null;
}

// ------------------------------------------------------------------ selección por toque
const raycaster = new THREE.Raycaster();
const ndc = new THREE.Vector2();
let down = null;
renderer.domElement.addEventListener('pointerdown', (e) => { down = { x: e.clientX, y: e.clientY, t: performance.now() }; });
renderer.domElement.addEventListener('pointerup', (e) => {
  if (!down || !state.payload) return;
  const moved = Math.hypot(e.clientX - down.x, e.clientY - down.y);
  const dt = performance.now() - down.t;
  down = null;
  if (moved > 10 || dt > 450) return;
  const rect = renderer.domElement.getBoundingClientRect();
  ndc.set(((e.clientX - rect.left) / rect.width) * 2 - 1, -((e.clientY - rect.top) / rect.height) * 2 + 1);
  raycaster.setFromCamera(ndc, camera);
  const hit = raycaster.intersectObjects(state.pickables, false)[0];
  if (!hit || !hit.face) return;
  const track = hit.object.userData.track;
  const n = state.payload.tracks[track].points.length;
  // 2 vértices por muestra: el más cercano al punto de impacto.
  const cand = [hit.face.a, hit.face.b, hit.face.c].map((v) => Math.floor(v / 2));
  let best = cand[0], bestD = Infinity;
  cand.forEach((i) => {
    const [x, z] = state.projected[track][Math.min(i, n - 1)];
    const d = Math.hypot(x - hit.point.x, z - hit.point.z);
    if (d < bestD) { bestD = d; best = i; }
  });
  best = Math.min(best, n - 1);
  state.highlight = { track, index: best };
  placeHighlight();
  if (bridge && bridge.onPointSelected) bridge.onPointSelected(track, best);
});

// ------------------------------------------------------------------ API pública
window.GeoCota = {
  load(payload) {
    const firstLoad = !state.payload;
    const prevOrigin = state.payload && state.payload.origin;
    const prevTiles = state.payload && state.payload.tileUrl;
    state.payload = payload;
    if (payload.exaggeration) state.exaggeration = payload.exaggeration;
    if (typeof payload.showMap === 'boolean') state.showMap = payload.showMap;
    if (prevOrigin && (prevOrigin.lat !== payload.origin.lat || prevOrigin.lon !== payload.origin.lon ||
        prevTiles !== payload.tileUrl)) {
      // Cambió el origen de proyección: el mapa cargado ya no está alineado.
      if (state.map.mesh) { ground.remove(state.map.mesh); state.map.mesh = null; }
      state.map.latLonBox = null;
    }
    computeBounds();
    buildGrid();
    buildTracks();
    maybeLoadMap();
    const hasPts = payload.tracks.some((t) => t.points.length > 1);
    if (firstLoad || !payload.keepCamera || (!state.framed && hasPts)) {
      goTo(state.view, false);
      state.framed = hasPts;
    }
  },
  setExaggeration(v) {
    state.exaggeration = Math.max(1, Math.min(50, Number(v) || 1));
    if (!state.payload) return;
    buildTracks();
    const { target } = viewPose(state.view);
    controls.target.y = target.y;
  },
  setView(mode) { if (state.payload) goTo(mode, true); else state.view = mode; },
  highlight(track, index) { state.highlight = { track, index }; placeHighlight(); },
  clearHighlight() { state.highlight = null; placeHighlight(); },
  setMapVisible(b) {
    state.showMap = !!b;
    if (state.map.mesh) state.map.mesh.visible = state.showMap;
    attrEl.style.display = state.showMap && state.map.mesh && state.payload && state.payload.attribution ? 'block' : 'none';
    if (state.showMap && state.payload) maybeLoadMap();
  },
  setWaterLevel(h) {
    state.water = (h === null || h === undefined || Number.isNaN(Number(h))) ? null : Number(h);
    buildWater();
  },
};

// ------------------------------------------------------------------ bucle
window.addEventListener('resize', () => {
  camera.aspect = window.innerWidth / Math.max(1, window.innerHeight);
  camera.updateProjectionMatrix();
  renderer.setSize(window.innerWidth, window.innerHeight);
});

renderer.setAnimationLoop((now) => {
  stepAnim(now);
  controls.update();
  renderer.render(scene, camera);
});

if (bridge && bridge.onReady) bridge.onReady();
window.dispatchEvent(new Event('geocota-ready'));
