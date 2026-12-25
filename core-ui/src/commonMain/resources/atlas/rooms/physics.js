// Physics that moves: waves, swinging, throwing, fields, lenses and a motor, worked out from the laws themselves. Written for Anotelly.
import { join, at, ball, box, rod, ring, lathe, tube, along } from '../geo.js'
import { V, TAU, part, sl, ch, play, fx, deg, move, there, size, lay, shape, spin, shift, stick, arrow, marble, field, unit } from '../kit.js'

// ---------------- waves ----------------
const WAVES = { rope: 'On a rope (transverse)', sound: 'Sound (longitudinal)', standing: 'Standing wave', ripple: 'Two sources (ripple tank)' }
const BEADS = 48, L = 12
export const speedOf = v => v.f * v.l
function waves(v) {
  const P = []
  if (v.k === 'ripple') {
    P.push(part('water', 'Water surface', field(() => 0, 6, 56), 'gloss', '#3f8fd6', { sys: 'water', open: true }))
    P.push(marble('s1', 'Source 1', .28, '#ffd36b', 'sources'), marble('s2', 'Source 2', .28, '#ffd36b', 'sources'))
  } else for (let i = 0; i < BEADS; i++) for (let j = 0; j < (v.k === 'sound' ? 5 : 1); j++) P.push(marble(`m${i}-${j}`, i === 16 ? 'Marked particle' : 'Particle of the medium', v.k === 'sound' ? .11 : .15, i === 16 ? '#ff9a5c' : '#5a98e0', 'medium', 8))
  if (v.k !== 'ripple') P.push(stick('axis', 'Rest position', '#6b7484', .02, 'axis', { open: true }), stick('wl', 'One wavelength', '#ffd36b', .06, 'marks'))
  if (v.k === 'standing') P.push(marble('n0', 'Node', .24, '#e0675a', 'marks'), marble('n1', 'Node', .24, '#e0675a', 'marks'), marble('n2', 'Node', .24, '#e0675a', 'marks'))
  const info = { 'Water surface': 'Where crest meets crest the waves add up; where crest meets trough they cancel. This is interference.', 'Source 1': 'Dips into the water in step with the other source.', 'Source 2': 'Dips into the water in step with the other source.', 'Particle of the medium': 'Only swings about its own place. The wave carries energy along, not the matter.', 'Marked particle': 'Follow it: it goes up and down (or to and fro) and stays where it is on average.', 'Rest position': 'Where the particles are without a wave.', 'One wavelength': 'The distance from one crest to the next: λ.', Node: 'A point of a standing wave that never moves. Two nodes are half a wavelength apart.' }
  return { parts: P, view: v.k === 'ripple' ? { az: .35, el: .75, radius: 7.4, target: [0, 0, 0] } : { az: 0, el: .1, radius: 6.4, target: [0, 0, 0] }, info }
}
function wavePose(set, v, t) {
  const k = TAU / v.l, w = TAU * v.f, A = v.a
  if (v.k === 'ripple') {
    const d = v.d / 2, h = (x, y) => { const r1 = Math.hypot(x + d, y), r2 = Math.hypot(x - d, y); return A * .45 * (Math.cos(k * r1 - w * t) / Math.sqrt(1 + r1 * .5) + Math.cos(k * r2 - w * t) / Math.sqrt(1 + r2 * .5)) }, top = 57 * 57
    shape(set, 'water', (x, y, z, i) => [x, y, h(x, y) - (i < top ? .08 : 0)])
    move(set, 's1', -d, 0, h(-d, 0) + .2); move(set, 's2', d, 0, h(d, 0) + .2); return
  }
  for (let i = 0; i < BEADS; i++) {
    const x = -L / 2 + L * i / (BEADS - 1), s = v.k === 'standing' ? 2 * A * .6 * Math.sin(k * (x + L / 2)) * Math.cos(w * t) : A * Math.sin(k * x - w * t)
    if (v.k === 'sound') for (let j = 0; j < 5; j++) move(set, `m${i}-${j}`, x + s * Math.min(.35, v.l / 12 / Math.max(A, .1)), 0, (j - 2) * .55)
    else move(set, `m${i}-0`, x, 0, s)
  }
  lay(set, 'axis', [-L / 2, .25, 0], [L / 2, .25, 0]); const z = v.k === 'sound' ? 1.9 : Math.max(A, .3) + .8; lay(set, 'wl', [-v.l / 2, 0, z], [v.l / 2, 0, z])
  if (v.k === 'standing') for (let n = 0; n < 3; n++) { const x = -L / 2 + n * v.l / 2; move(set, 'n' + n, Math.min(x, L / 2), 0, 0); there(set, 'n' + n, x <= L / 2) }
}
const waveText = v => `<h2>v = f · λ = ${fx(speedOf(v), 1)} units a second</h2><p>${{ rope: 'Each particle swings <b>across</b> the direction the wave travels: a transverse wave, like light or a rope.', sound: 'Each particle swings <b>along</b> the direction of travel: crowded and thin places move along. Sound in air is such a wave.', standing: 'A wave and its reflection add up. Some points never move (nodes), others swing fully (antinodes). This is how a guitar string sounds.', ripple: 'Two sources in step make lines of strong and of still water. Move them apart and the pattern grows finer.' }[v.k]}</p><small>Period T = 1 / f = ${fx(1 / v.f)} s.</small>`

// ---------------- pendulum and spring ----------------
export const G = { earth: ['Earth', 9.81], moon: ['Moon', 1.62], mars: ['Mars', 3.72], jupiter: ['Jupiter', 24.8] }
export const period = v => v.k === 'spring' ? TAU * Math.sqrt(v.m / v.s) : TAU * Math.sqrt(v.L / G[v.g][1]) * (1 + deg(v.a) ** 2 / 16)
function swing(v) {
  const P = [part('stand', 'Support', join(at(box(3, 1, .25), 0, 0, 4.2)), 'facet', '#6b7484', { sys: 'stand' })]
  if (v.k === 'spring') P.push(part('spring', 'Spring', tube(Array.from({ length: 161 }, (_, i) => V(.35 * Math.cos(i / 16 * TAU), .35 * Math.sin(i / 16 * TAU), i / 160)), .05, 6, 240), 'metal', '#b9c0cc', { sys: 'spring' }), part('weight', 'Mass', box(1.1, 1.1, .9), 'metal', '#c9a15a', { sys: 'weight' }))
  else P.push(stick('rod', 'String', '#dfe5ee', .03, 'string'), part('weight', 'Bob', ball(.25 + .09 * Math.cbrt(v.m), 28), 'metal', '#c9a15a', { sys: 'weight' }))
  P.push(part('ek', 'Energy of motion', box(.5, .5, 1), 'facet', '#5fd08a', { sys: 'energy' }), part('ep', 'Stored energy', box(.5, .5, 1), 'facet', '#e0675a', { sys: 'energy' }))
  const info = { Support: 'Holds the string or spring still.', String: 'Taken as weightless and not stretching.', Bob: 'The swinging mass. Its mass does not change the period of a pendulum.', Mass: 'A heavier mass on the same spring swings more slowly.', Spring: 'Pulls back with a force in proportion to its stretch: F = −k·x (Hooke).', 'Energy of motion': 'Kinetic energy: greatest in the middle, zero at the turning points.', 'Stored energy': 'Potential energy: greatest at the turning points. The two together stay the same.' }
  return { parts: P, view: { az: 0, el: .08, radius: 5, target: [0, 0, .6] }, info }
}
function swingPose(set, v, t) {
  const w = TAU / period(v), c = Math.cos(w * t); let ek
  if (v.k === 'spring') { const z = 1.1 - v.a / 45 * 1.3 * c, len = 4.05 - z - .45; shape(set, 'spring', (x, y, q) => [x, y, 4.07 - q * len]); move(set, 'weight', 0, 0, z); ek = 1 - c * c }
  else { const th = deg(v.a) * c, len = 1 + v.L * 1.5, x = len * Math.sin(th), z = 4.07 - len * Math.cos(th); lay(set, 'rod', [0, 0, 4.07], [x, 0, z]); move(set, 'weight', x, 0, z); ek = 1 - (1 - Math.cos(th)) / Math.max(1e-6, 1 - Math.cos(deg(v.a))) }
  for (const [id, x, e] of [['ek', 3, ek], ['ep', 3.8, 1 - ek]]) shape(set, id, (px, py, pz) => [px + x, py, -1.6 + (pz > 0 ? .03 + 3 * Math.max(0, e) : 0)])
}
const swingText = v => `<h2>Period T = ${fx(period(v))} s</h2><p>${v.k === 'spring' ? `T = 2π · √(m / k). Frequency ${fx(1 / period(v))} Hz.` : `T = 2π · √(L / g), here with g = ${G[v.g][1]} m/s². Mass does not matter; a longer string and weaker gravity make it slower.`}</p><small>Green: energy of motion. Red: stored energy. Without friction their sum never changes.</small>`

// ---------------- throwing ----------------
export function flight(v) { const g = G[v.g][1], a = deg(v.a), vx = v.v * Math.cos(a), vz = v.v * Math.sin(a), T = (vz + Math.sqrt(vz * vz + 2 * g * v.h)) / g; return { g, vx, vz, T, range: vx * T, top: v.h + vz * vz / (2 * g) } }
function throwing(v) {
  const F = flight(v), big = Math.max(F.range, F.top * 1.8, 10), k = 10 / big, pts = Array.from({ length: 41 }, (_, i) => { const t = F.T * i / 40; return V(F.vx * t * k - 5, 0, (v.h + F.vz * t - F.g * t * t / 2) * k) })
  const P = [part('ground', 'Ground', at(box(12, 3, .2), 0, 0, -.1), 'facet', '#5f7d4a', { sys: 'ground' }), part('path', 'Path (a parabola)', tube(pts, .045, 7, 80), 'gloss', '#ffd36b', { sys: 'path', open: true }), marble('ball', 'Ball', .24, '#e0675a'), arrow('vx', 'Horizontal velocity', '#5a98e0', .05), arrow('vz', 'Vertical velocity', '#5fd08a', .05)]
  if (v.h > 0) P.push(part('tower', 'Starting height', at(box(.5, .8, v.h * k), -5.3, 0, v.h * k / 2), 'facet', '#8a7f72', { sys: 'ground' }))
  P.push(part('top', 'Highest point', at(ball(.13, 12), F.vx * (F.vz / F.g) * k - 5, 0, F.top * k), 'gloss', '#ffffff', { sys: 'path' }))
  const info = { Ground: 'Where the flight ends.', 'Path (a parabola)': 'Across the ball moves evenly, down it speeds up: together a parabola. Air resistance is left out.', Ball: 'Gravity is the only force on it.', 'Horizontal velocity': 'Stays the same all the way.', 'Vertical velocity': 'Falls by g every second; zero at the top.', 'Starting height': 'The higher the start, the longer the flight.', 'Highest point': 'Here the ball moves only across.' }
  return { parts: P, view: { az: 0, el: .1, radius: 6.2, target: [0, 0, Math.min(3, F.top * k / 2)] }, info, k }
}
function throwPose(set, v) {
  const F = flight(v), k = 10 / Math.max(F.range, F.top * 1.8, 10), q = Math.min(1, v.p) * F.T, p = [F.vx * q * k - 5, 0, (v.h + F.vz * q - F.g * q * q / 2) * k], u = 1.9 / Math.max(v.v, 1)
  move(set, 'ball', ...p); lay(set, 'vx', p, [p[0] + F.vx * u, 0, p[2]]); lay(set, 'vz', p, [p[0], 0, p[2] + (F.vz - F.g * q) * u])
}
const throwText = v => { const F = flight(v); return `<h2>Flies ${fx(F.range, 1)} m</h2><p>Highest point <b>${fx(F.top, 1)} m</b><br>In the air <b>${fx(F.T)} s</b></p><small>On flat ground 45° flies farthest, and angles such as 30° and 60° fly equally far.</small>` }

// ---------------- electric fields ----------------
const CHARGES = { one: ['One positive charge', [[1, 0, 0]]], dipole: ['Positive and negative', [[1, -2.2, 0], [-1, 2.2, 0]]], same: ['Two positive charges', [[1, -2.2, 0], [1, 2.2, 0]]], plates: ['Two charged plates', []] }
function efield(v) {
  const Q = CHARGES[v.k][1], P = [], lines = [], heads = []
  const E = p => { const e = V(0, 0, 0); for (const [q, x, z] of Q) { const d = p.clone().sub(V(x, 0, z)), l = d.length() + 1e-3; e.addScaledVector(d, q / l ** 3) } return e }
  const head = (a, b) => at(along(rod(.13, .36, 9, .005), b.clone().sub(a)), a.x, a.y, a.z)
  if (v.k === 'plates') {
    for (const x of [-2.4, -1.2, 0, 1.2, 2.4]) for (const y of [-1.2, 0, 1.2]) { lines.push(tube([V(x, y, 1.9), V(x, y, 0), V(x, y, -1.9)], .035, 6, 8)); heads.push(head(V(x, y, 0), V(x, y, -1))) }
    P.push(part('pp', 'Positive plate', at(box(7, 4.2, .3), 0, 0, 2.1), 'facet', '#d9483f', { sys: 'charges' }), part('pm', 'Negative plate', at(box(7, 4.2, .3), 0, 0, -2.1), 'facet', '#4c78d9', { sys: 'charges' }))
  } else {
    Q.forEach(([q, x, z], i) => P.push(part('q' + i, q > 0 ? 'Positive charge' : 'Negative charge', at(ball(.55, 32), x, 0, z), 'gloss', q > 0 ? '#e0483f' : '#4c78d9', { sys: 'charges' })))
    const from = Q.filter(c => c[0] > 0)
    for (const [, x, z] of from) for (let i = 0; i < 14; i++) {
      const a = (i + .5) / 14 * TAU, tilt = [0, 1, 2]; for (const s of v.k === 'one' ? tilt : [0, 1]) {
        const phi = s * Math.PI / (v.k === 'one' ? 3 : 2); let p = V(x + .6 * Math.cos(a), .6 * Math.sin(a) * Math.sin(phi), z + .6 * Math.sin(a) * Math.cos(phi))
        if (s && Math.abs(Math.sin(a)) < .2) continue
        const l = [p.clone()]; for (let n = 0; n < 160; n++) { const e = E(p); if (e.length() < 1e-5) break; p = p.clone().addScaledVector(e.normalize(), .14); l.push(p); if (p.length() > 7 || Q.some(c => c[0] < 0 && p.distanceTo(V(c[1], 0, c[2])) < .58)) break }
        const th = l.filter((_, n) => n % 4 === 0 || n === l.length - 1); if (th.length > 3) { lines.push(tube(th, .028, 5, th.length * 2)); const m = Math.floor(th.length * .4); heads.push(head(th[m], th[m + 1])) }
      }
    }
  }
  P.push(part('lines', 'Field lines', join(lines), 'gloss', '#8fd0c0', { sys: 'field', open: true }), part('heads', 'Direction of the field', join(heads), 'gloss', '#f2d56b', { sys: 'field', open: true }), marble('test', 'Small positive test charge', .2, '#ff9a5c', 'test'), arrow('force', 'Force on the test charge', '#ffffff', .06))
  const info = { 'Positive charge': 'Field lines start here.', 'Negative charge': 'Field lines end here.', 'Field lines': 'Show the direction of the force on a positive charge. Close lines mean a strong field.', 'Direction of the field': 'From positive to negative.', 'Small positive test charge': 'Too small to disturb the field. It is used to feel what the field does.', 'Force on the test charge': 'F = q · E: along the field line, longer where the field is strong.', 'Positive plate': 'Between two plates the field is the same everywhere.', 'Negative plate': 'Between two plates the field is the same everywhere.' }
  return { parts: P, view: { az: .25, el: .14, radius: 5.4, target: [0, 0, 0] }, info, order: ['field', 'test'] }
}
function efieldPose(set, v, t) {
  const Q = CHARGES[v.k][1], a = t * .5, p = v.k === 'plates' ? [2.6 * Math.sin(a), 0, 1.5 * Math.sin(a * 1.7)] : [3.6 * Math.cos(a), 0, 2 * Math.sin(a)]; let ex = 0, ez = 0
  if (v.k === 'plates') ez = -.12; else for (const [q, x, z] of Q) { const dx = p[0] - x, dz = p[2] - z, l = Math.hypot(dx, dz) + .2; ex += q * dx / l ** 3; ez += q * dz / l ** 3 }
  const m = Math.hypot(ex, ez), len = Math.min(2, .5 + m * 5); move(set, 'test', ...p); lay(set, 'force', p, m ? [p[0] + ex / m * len, 0, p[2] + ez / m * len] : p)
}
const efieldText = v => `<p>${{ one: 'Around one charge the lines run straight out. Twice as far away the force is a quarter: F ∝ 1/r².', dipole: 'Lines run from the positive to the negative charge. Such a pair is a dipole, as in a water molecule.', same: 'Like charges push apart. Halfway between them the field is zero.', plates: 'A capacitor: straight, equal lines. E = U / d.' }[v.k]}</p>`

// ---------------- lenses ----------------
export function image(v) { const f = v.k === 'concave' ? -2 : 2, u = v.u * 2, q = Math.abs(1 / f - 1 / u) < 1e-6 ? Infinity : 1 / (1 / f - 1 / u); return { f, u, v: q, m: -q / u } }
function lens(v) {
  const convex = v.k !== 'concave', half = []; for (let i = 0; i <= 16; i++) { const r = 2.6 * i / 16, k = (r / 2.6) ** 2; half.push([Math.max(r, .001), convex ? .06 + .42 * (1 - k) : .08 + .34 * k]) }
  const shape2 = [...half.map(([r, h]) => [r, h]), ...half.slice().reverse().map(([r, h]) => [r, -h])]
  const P = [part('lens', convex ? 'Converging (convex) lens' : 'Diverging (concave) lens', along(lathe(shape2, 48), V(1, 0, 0)), 'glass', '#a9d8ff', { sys: 'lens', alpha: .4 }),
    stick('axis', 'Principal axis', '#6b7484', .018, 'axis', { open: true }), part('f1', 'Focal point F', at(ball(.12, 12), -2, 0, 0), 'gloss', '#ffd36b', { sys: 'axis' }), part('f2', 'Focal point F', at(ball(.12, 12), 2, 0, 0), 'gloss', '#ffd36b', { sys: 'axis' }),
    arrow('obj', 'Object', '#5fd08a', .09, 'objects'), arrow('img', 'Image', '#e0675a', .09, 'objects')]
  for (let i = 0; i < 3; i++) P.push(stick('r' + i, 'Light ray', ['#ffd84a', '#ff9a5c', '#8fd0ff'][i], .028, 'rays'), stick('o' + i, 'Light ray', ['#ffd84a', '#ff9a5c', '#8fd0ff'][i], .028, 'rays'), stick('x' + i, 'Ray traced back', ['#ffd84a', '#ff9a5c', '#8fd0ff'][i], .012, 'back'))
  const info = { 'Converging (convex) lens': 'Thicker in the middle. It brings parallel light together at the focal point.', 'Diverging (concave) lens': 'Thinner in the middle. Parallel light spreads as if it came from the focal point.', 'Principal axis': 'The line through the middle of the lens.', 'Focal point F': 'Where rays parallel to the axis meet (or seem to come from).', Object: 'What we look at.', Image: 'Where the rays meet again, or seem to come from. Upside down and real, or upright and virtual.', 'Light ray': 'One ray through the focal point, one parallel to the axis, one through the middle: any two find the image.', 'Ray traced back': 'The eye follows the ray back in a straight line to a virtual image.' }
  return { parts: P, view: { az: 0, el: .06, radius: 7.6, target: [0, 0, 0] }, info }
}
function lensPose(set, v) {
  const q = image(v), h = 1.4, ox = -q.u, real = q.v > 0, vx = Math.max(-11, Math.min(11, q.v)), hi = Math.max(-4, Math.min(4, q.m * h))
  lay(set, 'axis', [-11, 0, 0], [11, 0, 0]); lay(set, 'obj', [ox, 0, 0], [ox, 0, h]); lay(set, 'img', [vx, 0, 0], isFinite(q.v) && Math.abs(q.v) < 30 ? [vx, 0, hi] : [vx, 0, 0])
  // Three rays: parallel to the axis, through the middle, and aimed at the near focal point. Where each meets the lens:
  const zs = [h, 0, q.u === q.f ? 0 : h - h * q.u / (q.u - q.f)]
  zs.forEach((z, i) => {
    const hit = [0, 0, Math.max(-2.5, Math.min(2.5, z))], inside = Math.abs(z) <= 2.6 && !(i === 2 && q.u === q.f), s = i === 1 ? -h / q.u : i === 0 ? -hit[2] / q.f : 0
    lay(set, 'r' + i, [ox, 0, h], inside ? hit : [ox, 0, h]); const end = 9; lay(set, 'o' + i, hit, inside ? [end, 0, hit[2] + s * end] : hit)
    lay(set, 'x' + i, hit, !real && inside ? [Math.max(vx, -11), 0, hit[2] + s * Math.max(vx, -11)] : hit)
  })
}
const lensText = v => { const q = image(v); return !isFinite(q.v) ? '<h2>No image</h2><p>The object stands in the focal point: the rays leave the lens parallel and never meet.</p>' : `<h2>${q.v > 0 ? 'Real, upside down' : 'Virtual, upright'}</h2><p>Image at <b>${fx(Math.abs(q.v / q.f), 2)} f</b> ${q.v > 0 ? 'behind' : 'in front of'} the lens<br>Magnification <b>${fx(Math.abs(q.m))}×</b></p><small>1/f = 1/u + 1/v. ${v.k === 'concave' ? 'A concave lens always gives a small upright image: glasses for short sight.' : v.u > 2 ? 'Beyond 2f: smaller image, as in a camera or the eye.' : v.u > 1 ? 'Between f and 2f: larger image, as in a projector.' : 'Inside f: a magnifying glass.'}</small>` }

// ---------------- the electric motor ----------------
function motor() {
  const coil = tube([V(-1.6, -2, 0), V(-1.6, 0, 0), V(-1.6, 2, 0), V(0, 2.15, 0), V(1.6, 2, 0), V(1.6, 0, 0), V(1.6, -2, 0), V(.35, -2.15, 0)], .12, 10, 90)
  const half = a => { const l = []; for (let i = 0; i <= 14; i++) { const q = a + .2 + i / 14 * (Math.PI - .4); l.push(V(.55 * Math.cos(q), -2.9, .55 * Math.sin(q))) } return tube(l, .16, 8, 30) }
  const P = [part('n', 'North pole of the magnet', at(box(1.4, 3.6, 2.4), -3.5, 0, 0), 'facet', '#d9483f', { sys: 'magnet' }), part('s', 'South pole of the magnet', at(box(1.4, 3.6, 2.4), 3.5, 0, 0), 'facet', '#4c78d9', { sys: 'magnet' }),
    part('coil', 'Coil', coil, 'metal', '#d08a4e', { sys: 'rotor' }), part('c1', 'Commutator (one half)', half(0), 'metal', '#e8c24a', { sys: 'rotor' }), part('c2', 'Commutator (other half)', half(Math.PI), 'metal', '#c99a2a', { sys: 'rotor' }),
    part('axle', 'Axle', at(along(rod(.1, 1.9, 12), V(0, 1, 0)), 0, -3, 0), 'metal', '#9aa3b2', { sys: 'rotor' }),
    part('brush', 'Brushes', join(at(box(.45, .4, .5), -.95, -2.9, 0), at(box(.45, .4, .5), .95, -2.9, 0)), 'facet', '#3a404a', { sys: 'supply' }),
    part('leads', 'Wires to the battery', join(tube([V(-1.1, -2.9, 0), V(-2, -2.9, -.6), V(-1.5, -2.9, -2.6), V(-.5, -2.9, -2.6)], .06, 6, 30), tube([V(1.1, -2.9, 0), V(2, -2.9, -.6), V(1.5, -2.9, -2.6), V(.5, -2.9, -2.6)], .06, 6, 30)), 'metal', '#c9a15a', { sys: 'supply' }),
    part('bat', 'Battery', at(box(1.2, .6, .7), 0, -2.9, -2.6), 'facet', '#4a7d5a', { sys: 'supply' }),
    arrow('b1', 'Magnetic field (north to south)', '#8fd0c0', .04), arrow('b2', 'Magnetic field (north to south)', '#8fd0c0', .04), arrow('f1', 'Force on the coil side', '#ff5a4a', .09), arrow('f2', 'Force on the coil side', '#ff5a4a', .09), arrow('i1', 'Current', '#ffd84a', .06), arrow('i2', 'Current', '#ffd84a', .06)]
  const info = { 'North pole of the magnet': 'The field runs from here to the south pole.', 'South pole of the magnet': 'Takes up the field lines.', Coil: 'A loop of wire. With current in a magnetic field, its two long sides are pushed in opposite directions, so it turns.', 'Commutator (one half)': 'A split ring turning with the coil. It swaps the direction of the current every half turn, so the push keeps turning the same way.', 'Commutator (other half)': 'A split ring turning with the coil. It swaps the direction of the current every half turn.', Axle: 'The coil turns on it; here the motor gives its work away.', Brushes: 'Carbon blocks that press on the commutator and pass the current to it.', 'Wires to the battery': 'Bring the current.', Battery: 'The source of the current. Turn it round and the motor runs backwards.', 'Magnetic field (north to south)': 'The field of the permanent magnet.', 'Force on the coil side': 'F = B · I · l, at right angles to field and current (left-hand rule).', Current: 'Direction of the current in this side of the coil.' }
  return { parts: P, view: { az: .55, el: .32, radius: 5 }, info }
}
function motorPose(set, v) {
  const a = deg(v.a), axis = [0, -1, 0]
  for (const id of ['coil', 'c1', 'c2']) spin(set, id, [0, 0, 0], axis, a)
  const c = Math.cos(a), s = Math.sin(a), p1 = [-1.6 * c, 0, -1.6 * s], p2 = [1.6 * c, 0, 1.6 * s], f = .3 + 1.2 * Math.abs(c)
  // The force on the side by the north pole points up or down with the current; the commutator keeps it so.
  const up = v.dir, left = p1[0] <= 0 ? p1 : p2, right = p1[0] <= 0 ? p2 : p1
  lay(set, 'f1', left, [left[0], 0, left[2] + f * up]); lay(set, 'f2', right, [right[0], 0, right[2] - f * up])
  lay(set, 'i1', [left[0], -.8 * up, left[2] + .28], [left[0], .8 * up, left[2] + .28]); lay(set, 'i2', [right[0], .8 * up, right[2] + .28], [right[0], -.8 * up, right[2] + .28])
  lay(set, 'b1', [-2.7, 1.1, .9], [2.7, 1.1, .9]); lay(set, 'b2', [-2.7, 1.1, -.9], [2.7, 1.1, -.9])
}
const motorText = v => `<h2>Turning ${v.dir > 0 ? 'clockwise' : 'anticlockwise'}</h2><p>The current in the two long sides runs opposite ways, so one is pushed up and the other down: a turning force.</p><p>It is greatest when the coil lies flat in the field and zero when it stands upright; momentum carries it over, and the commutator swaps the current.</p><small>Stronger current, stronger magnet and more turns give more force. Real motors use many coils so the push never drops.</small>`

export const SIMS = {
  waves: ['physics', 'Waves', 'Transverse, sound, standing and interference', { title: 'Waves', ctl: v => [ch('k', 'Kind', Object.entries(WAVES)), play('Move'), sl('a', 'Amplitude', .2, 1.4, .05), sl('l', 'Wavelength', 2, 8, .1), sl('f', 'Frequency', .2, 2, .05, x => (+x).toFixed(2) + ' Hz'), ...(v.k === 'ripple' ? [sl('d', 'Gap between sources', 1, 7, .1)] : [])], vals: { k: 'rope', a: .8, l: 5, f: .6, d: 3 }, build: waves, rebuild: ['k'], refit: ['k'], pose: wavePose, say: waveText }],
  swing: ['physics', 'Pendulum and spring', 'Period, energy, gravity on other worlds', { title: 'Swinging', ctl: v => [ch('k', 'Which', [['pendulum', 'Pendulum'], ['spring', 'Spring']]), play('Swing'), sl('a', 'Start swing', 5, 45, 1, x => v.k === 'spring' ? x + '' : x + '°'), sl('m', 'Mass', .2, 5, .1, x => (+x).toFixed(1) + ' kg'), ...(v.k === 'spring' ? [sl('s', 'Spring stiffness', 5, 80, 1, x => x + ' N/m')] : [sl('L', 'Length', .2, 3, .05, x => (+x).toFixed(2) + ' m'), ch('g', 'Gravity', Object.entries(G).map(([k, g]) => [k, g[0]]))])], vals: { k: 'pendulum', a: 25, m: 1, s: 20, L: 1.5, g: 'earth' }, build: swing, rebuild: ['k', 'm'], pose: swingPose, say: swingText }],
  throw: ['physics', 'Throwing', 'Angle, speed and the parabola', { title: 'Throwing', ctl: () => [play('Throw'), sl('a', 'Angle', 0, 90, 1, x => x + '°'), sl('v', 'Speed', 2, 30, .5, x => x + ' m/s'), sl('h', 'Starting height', 0, 20, .5, x => x + ' m'), ch('g', 'Gravity', Object.entries(G).map(([k, g]) => [k, g[0]])), sl('p', 'Moment of the flight', 0, 1, .01, x => Math.round(x * 100) + '%')], vals: { a: 45, v: 15, h: 0, g: 'earth', p: .3 }, build: throwing, rebuild: ['a', 'v', 'h', 'g'], refit: ['h', 'g'], drive: { k: 'p', rate: v => Math.max(.6, flight(v).T / 3) / Math.max(.1, flight(v).T), max: 1, rest: .7 }, pose: throwPose, say: throwText }],
  efield: ['physics', 'Electric field', 'Charges, plates and field lines', { title: 'Electric field', ctl: () => [ch('k', 'Charges', Object.entries(CHARGES).map(([k, c]) => [k, c[0]])), play('Move the test charge')], vals: { k: 'dipole' }, build: efield, rebuild: ['k'], pose: efieldPose, say: efieldText }],
  lens: ['physics', 'Lenses', 'Where the image forms, ray by ray', { title: 'Lenses', ctl: () => [ch('k', 'Lens', [['convex', 'Converging'], ['concave', 'Diverging']]), sl('u', 'Distance of the object', .4, 4, .05, x => (+x).toFixed(2) + ' f')], vals: { k: 'convex', u: 2.5 }, build: lens, rebuild: ['k'], pose: lensPose, say: lensText }],
  motor: ['physics', 'Electric motor', 'Coil, magnet and commutator', { title: 'Electric motor', ctl: () => [play('Run'), ch('dir', 'Battery', [[1, 'This way'], [-1, 'Turned round']]), sl('a', 'Angle of the coil', 0, 360, 2, x => x + '°')], vals: { dir: 1, a: 20 }, build: motor, drive: { k: 'a', rate: v => 126 * v.dir, max: 360 }, pose: motorPose, say: motorText }],
}
