// Maths in space and two machines: surfaces, vectors, sine and cosine, the four-stroke engine and gears. Written for Anotelly.
import { join, at, ball, box, rod, ring, lathe, tube, along } from '../geo.js'
import { V, TAU, part, sl, ch, play, fx, deg, move, there, size, lay, shape, spin, tint, stick, arrow, marble, field, slab, reslab } from '../kit.js'

// ---------------- surfaces ----------------
const SURF = {
  bowl: ['Paraboloid', 'z = a(x² + y²)', (x, y, a) => a * (x * x + y * y) * .2],
  saddle: ['Saddle', 'z = a(x² − y²)', (x, y, a) => a * (x * x - y * y) * .2],
  waves: ['Waves', 'z = a·sin x · cos y', (x, y, a) => a * Math.sin(x) * Math.cos(y)],
  bell: ['Bell (Gaussian)', 'z = 3a·e^(−(x²+y²)/3)', (x, y, a) => 3 * a * Math.exp(-(x * x + y * y) / 3)],
  plane: ['Plane', 'z = a·x + b·y', (x, y, a, b) => a * x * .6 + b * y * .6],
  ripple: ['Ripple', 'z = a·cos(2r) / (1 + r/2)', (x, y, a) => { const r = Math.hypot(x, y); return 2 * a * Math.cos(2 * r) / (1 + r / 2) }],
}
const value = (v, x, y) => SURF[v.k][2](x, y, v.a, v.b ?? .5)
export function gradient(v) { const e = 1e-4; return [(value(v, v.x + e, v.y) - value(v, v.x - e, v.y)) / (2 * e), (value(v, v.x, v.y + e) - value(v, v.x, v.y - e)) / (2 * e)] }
const axes = (l = 5) => [['ax', 'x axis', '#e0675a', [1, 0, 0]], ['ay', 'y axis', '#5fd08a', [0, 1, 0]], ['az', 'z axis', '#5a98e0', [0, 0, 1]]].map(([id, n, c, d]) => part(id, n, join(at(along(rod(.03, 2 * l, 8), V(...d)), 0, 0, 0), at(along(rod(.13, .4, 12, .001), V(...d)), ...d.map(q => q * l))), 'gloss', c, { sys: 'axes' }))
function surface(v) {
  const P = [part('s', `${SURF[v.k][0]}: ${SURF[v.k][1]}`, field((x, y) => value(v, x, y), 4, 56, null, .07), 'gloss', '#5a98e0', { sys: 'surface' }), ...axes(), marble('p', 'Point on the surface', .17, '#ffd36b', 'point'), arrow('g', 'Gradient (steepest way up)', '#ff9a5c', .06, 'point'), arrow('n', 'Normal', '#ffffff', .045, 'point'), stick('d', 'Height above the x–y plane', '#ffd36b', .025, 'point', { open: true })]
  const lines = []; for (let c = -4; c <= 4; c++) for (const dir of [0, 1]) { const pts = Array.from({ length: 33 }, (_, i) => { const q = -4 + i / 4, x = dir ? c : q, y = dir ? q : c; return V(x, y, value(v, x, y) + .02) }); lines.push(tube(pts, .018, 4, 48)) }
  P.push(part('net', 'Lines of equal x and y', join(lines), 'plain', '#dfe9ff', { sys: 'net', open: true }))
  const info = { [P[0].name]: 'Every point (x, y) on the ground has one height z. Cut it open to see a cross-section, a curve.', 'x axis': 'First input.', 'y axis': 'Second input.', 'z axis': 'The value of the function.', 'Point on the surface': 'Move it with the two sliders.', 'Gradient (steepest way up)': '(∂z/∂x, ∂z/∂y): points where the surface rises fastest; its length is the slope. It is zero at a peak, a pit or a saddle point.', Normal: 'The direction at right angles to the surface here.', 'Height above the x–y plane': 'The value z = f(x, y).', 'Lines of equal x and y': 'Each is the curve you get when one input is held still: what a partial derivative measures.' }
  return { parts: P, view: { az: .6, el: .42, radius: 6.2, target: [0, 0, 0] }, info, order: ['net', 'surface'] }
}
function surfacePose(set, v) {
  const z = value(v, v.x, v.y), [gx, gy] = gradient(v), g = Math.hypot(gx, gy), p = [v.x, v.y, z]
  move(set, 'p', ...p); lay(set, 'd', [v.x, v.y, 0], p)
  const k = g > 1e-3 ? Math.min(2, g) / g : 0; lay(set, 'g', p, [v.x + gx * k, v.y + gy * k, z + (gx * gx + gy * gy) * k])
  const n = V(-gx, -gy, 1).normalize().multiplyScalar(1.4); lay(set, 'n', p, [v.x + n.x, v.y + n.y, z + n.z])
}
const surfaceText = v => { const [gx, gy] = gradient(v), z = value(v, v.x, v.y); return `<h2>${SURF[v.k][1]}</h2><p>f(${fx(v.x, 1)}, ${fx(v.y, 1)}) = <b>${fx(z)}</b></p><p>∂z/∂x = <b>${fx(gx)}</b><br>∂z/∂y = <b>${fx(gy)}</b></p><small>${Math.hypot(gx, gy) < .05 ? 'A flat spot: peak, pit or saddle point.' : `The slope is steepest along the orange arrow: ${fx(Math.atan(Math.hypot(gx, gy)) / Math.PI * 180, 0)}°.`}</small>` }

// ---------------- vectors ----------------
export function calc(v) { const a = V(v.ax, v.ay, v.az), b = V(v.bx, v.by, v.bz), c = a.clone().cross(b), la = a.length(), lb = b.length(), dot = a.dot(b); return { a, b, c, la, lb, dot, angle: la && lb ? Math.acos(Math.max(-1, Math.min(1, dot / la / lb))) * 180 / Math.PI : 0, area: c.length() } }
function vectors() {
  const P = [...axes(6), arrow('a', 'Vector a', '#ff9a5c', .09, 'vectors'), arrow('b', 'Vector b', '#c97bd0', .09, 'vectors'), arrow('s', 'Sum a + b', '#ffd36b', .09, 'sum'), arrow('c', 'Cross product a × b', '#4fb3a8', .09, 'cross'), stick('s1', 'b carried to the tip of a', '#c97bd0', .03, 'sum', { open: true }), stick('s2', 'a carried to the tip of b', '#ff9a5c', .03, 'sum', { open: true }), stick('pr', 'Projection of b on a', '#5fd08a', .14, 'projection'), stick('pd', 'Perpendicular to a', '#5fd08a', .02, 'projection', { open: true }), part('par', 'Parallelogram', slab([[0, 0], [1, 0], [1, 1], [0, 1]], -.015, .015), 'glass', '#4fb3a8', { sys: 'cross', alpha: .3 })]
  const info = { 'x axis': 'The direction of i.', 'y axis': 'The direction of j.', 'z axis': 'The direction of k.', 'Vector a': 'Has a length and a direction.', 'Vector b': 'Has a length and a direction.', 'Sum a + b': 'Put b at the tip of a: the sum goes from the start to the end. The diagonal of the parallelogram.', 'Cross product a × b': 'At right angles to both, by the right-hand rule. Its length is the area of the parallelogram.', 'b carried to the tip of a': 'Shows the adding tip to tail.', 'a carried to the tip of b': 'Adding in the other order ends at the same place.', 'Projection of b on a': 'The shadow of b on a. a · b = |a| × this length.', 'Perpendicular to a': 'Drops from the tip of b on a at a right angle.', Parallelogram: 'Spanned by a and b.' }
  return { parts: P, view: { az: .55, el: .35, radius: 6.6, target: [0, 0, .5] }, info, order: ['projection', 'sum', 'cross'] }
}
function vectorPose(set, v) {
  const q = calc(v), o = [0, 0, 0], a = q.a.toArray(), b = q.b.toArray(), s = q.a.clone().add(q.b).toArray(), c = q.c.clone(); if (c.length() > 7) c.setLength(7)
  lay(set, 'a', o, a); lay(set, 'b', o, b); lay(set, 's', o, v.show === 'sum' ? s : o); lay(set, 's1', a, v.show === 'sum' ? s : a); lay(set, 's2', b, v.show === 'sum' ? s : b)
  lay(set, 'c', o, v.show === 'cross' ? c.toArray() : o)
  const pj = q.a.clone().multiplyScalar(q.la ? q.dot / (q.la * q.la) : 0).toArray(); lay(set, 'pr', o, v.show === 'dot' ? pj : o); lay(set, 'pd', b, v.show === 'dot' ? pj : b)
  const n = q.c.clone().normalize().multiplyScalar(.015); shape(set, 'par', (x, y, z, k) => { const j = k % 4, u = j === 1 || j === 2 ? 1 : 0, w = j >= 2 ? 1 : 0, side = k < 4 ? -1 : 1; return [a[0] * u + b[0] * w + n.x * side, a[1] * u + b[1] * w + n.y * side, a[2] * u + b[2] * w + n.z * side] }); there(set, 'par', v.show !== 'dot' && q.area > .01)
}
const vectorText = v => { const q = calc(v), t = x => fx(x, Number.isInteger(x) ? 0 : 2); return `<p>a = (${v.ax}, ${v.ay}, ${v.az}) · |a| = <b>${fx(q.la)}</b><br>b = (${v.bx}, ${v.by}, ${v.bz}) · |b| = <b>${fx(q.lb)}</b></p><p>${v.show === 'sum' ? `a + b = (${v.ax + v.bx}, ${v.ay + v.by}, ${v.az + v.bz})` : v.show === 'dot' ? `a · b = <b>${t(q.dot)}</b><br>angle = <b>${fx(q.angle, 1)}°</b>` : `a × b = (${t(q.c.x)}, ${t(q.c.y)}, ${t(q.c.z)})<br>area = <b>${fx(q.area)}</b>`}</p><small>${q.la && q.lb && Math.abs(q.dot) < 1e-9 ? 'a · b = 0: the vectors are at right angles.' : q.area < 1e-9 ? 'a × b = 0: the vectors lie on one line.' : 'Change the parts of a and b and watch.'}</small>` }

// ---------------- sine and cosine ----------------
const R0 = 2
function trig(v) {
  const helix = v.k === 'helix', P = [part('circle', 'Unit circle', along(ring(R0, .035, 90, 6), helix ? V(1, 0, 0) : V(0, 1, 0)), 'gloss', '#9aa3b2', { sys: 'circle' }), stick('rad', 'Radius (length 1)', '#ffffff', .05, 'circle'), stick('sin', 'sin θ', '#e0675a', .08, 'values'), stick('cos', 'cos θ', '#5a98e0', .08, 'values'), marble('pt', 'Point P', .17, '#ffd36b', 'circle')]
  const X = a => (helix ? 0 : -3) + a * 1.1
  if (helix) P.push(part('helix', 'Path of P through time', tube(Array.from({ length: 181 }, (_, i) => { const a = i / 180 * 2 * TAU; return V(a * .8, R0 * Math.cos(a), R0 * Math.sin(a)) }), .05, 8, 200), 'gloss', '#ffd36b', { sys: 'curves', open: true }), part('scur', 'Sine curve (shadow on the wall)', tube(Array.from({ length: 121 }, (_, i) => { const a = i / 120 * 2 * TAU; return V(a * .8, -3.2, R0 * Math.sin(a)) }), .04, 6, 160), 'gloss', '#e0675a', { sys: 'curves', open: true }), part('ccur', 'Cosine curve (shadow on the floor)', tube(Array.from({ length: 121 }, (_, i) => { const a = i / 120 * 2 * TAU; return V(a * .8, R0 * Math.cos(a), -3.2) }), .04, 6, 160), 'gloss', '#5a98e0', { sys: 'curves', open: true }))
  else { for (const [id, n, c, f] of [['scur', 'Sine curve', '#e0675a', Math.sin], ['ccur', 'Cosine curve', '#5a98e0', Math.cos]]) P.push(part(id, n, tube(Array.from({ length: 101 }, (_, i) => { const a = i / 100 * TAU; return V(a * 1.1, 0, R0 * f(a)) }), .04, 6, 140), 'gloss', c, { sys: 'curves', open: true })); P.push(marble('sm', 'sin θ on its curve', .13, '#e0675a', 'curves'), marble('cm', 'cos θ on its curve', .13, '#5a98e0', 'curves'), stick('join', 'Same height', '#e0675a', .012, 'curves', { open: true })) }
  P.push(stick('axis', 'Axis of the angle θ', '#6b7484', .02, 'axis', { open: true }))
  const info = { 'Unit circle': 'A circle of radius 1. Every angle gives one point on it.', 'Radius (length 1)': 'Turns anticlockwise by the angle θ.', 'sin θ': 'The height of P above the middle.', 'cos θ': 'How far P is to the side of the middle.', 'Point P': 'P = (cos θ, sin θ). So sin² θ + cos² θ = 1.', 'Path of P through time': 'Going round while moving on: a helix. Seen from the side it is the sine, from above the cosine.', 'Sine curve': 'The height of P drawn against the angle.', 'Cosine curve': 'The same shape as the sine, a quarter turn ahead.', 'Sine curve (shadow on the wall)': 'What the helix looks like from the side.', 'Cosine curve (shadow on the floor)': 'What the helix looks like from above.', 'sin θ on its curve': 'The point of the sine curve at this angle.', 'cos θ on its curve': 'The point of the cosine curve at this angle.', 'Same height': 'P and its point on the sine curve are level.', 'Axis of the angle θ': 'One turn is 2π radians = 360°.' }
  return { parts: P, view: helix ? { az: .7, el: .3, radius: 7, target: [4, -.5, -.3] } : { az: 0, el: .04, radius: 6.6, target: [.8, 0, 0] }, info }
}
function trigPose(set, v) {
  const a = deg(v.a), c = R0 * Math.cos(a), s = R0 * Math.sin(a)
  if (v.k === 'helix') {
    const x = a * .8, o = [x, 0, 0], p = [x, c, s]
    spin(set, 'circle', [0, 0, 0], [1, 0, 0], 0, [x, 0, 0]); lay(set, 'rad', o, p); lay(set, 'cos', o, [x, c, 0]); lay(set, 'sin', [x, c, 0], p); move(set, 'pt', ...p); lay(set, 'axis', [-.5, 0, 0], [2 * TAU * .8 + .6, 0, 0])
  } else {
    const o = [-3, 0, 0], p = [-3 + c, 0, s], q = a > TAU + 1e-6 ? a % TAU : a
    spin(set, 'circle', [0, 0, 0], [0, 1, 0], 0, [-3, 0, 0]); lay(set, 'rad', o, p); lay(set, 'cos', o, [-3 + c, 0, 0]); lay(set, 'sin', [-3 + c, 0, 0], p); move(set, 'pt', ...p)
    move(set, 'sm', q * 1.1, 0, s); move(set, 'cm', q * 1.1, 0, c); lay(set, 'join', p, [q * 1.1, 0, s]); lay(set, 'axis', [-.4, 0, 0], [TAU * 1.1 + .4, 0, 0])
  }
}
const trigText = v => { const a = deg(v.a), d = Math.round(a * 180 / Math.PI) % 360; return `<h2>θ = ${d}° = ${fx(a % TAU / Math.PI)}π</h2><p>sin θ = <b>${fx(Math.sin(a), 3)}</b><br>cos θ = <b>${fx(Math.cos(a), 3)}</b><br>tan θ = <b>${Math.abs(Math.cos(a)) < 1e-3 ? 'no value' : fx(Math.tan(a), 3)}</b></p><small>sin² θ + cos² θ = 1 at every angle.</small>` }

// ---------------- the four-stroke engine ----------------
const CR = 1.1, ROD = 3.4
export const piston = a => CR * Math.cos(a) + Math.sqrt(ROD * ROD - (CR * Math.sin(a)) ** 2)
export const STROKES = [['Intake', 'The inlet valve is open. The piston goes down and draws in air and fuel.', '#6ab8f0'], ['Compression', 'Both valves shut. The piston goes up and presses the mixture into about a tenth of its room; it gets hot.', '#8a7be0'], ['Power', 'The spark fires. The burning gas pushes the piston down hard: the only stroke that gives work.', '#ff7a2a'], ['Exhaust', 'The outlet valve is open. The piston goes up and pushes the burnt gas out.', '#8d9099']]
function engine() {
  const top = CR + ROD + .55
  const wall = lathe([[1.55, 1.9], [1.85, 1.9], [1.85, top + .9], [.001, top + .9], [.001, top + .6], [1.55, top + .6]], 56)
  const P = [part('block', 'Cylinder', wall, 'metal', '#9aa3b2', { sys: 'block', inside: '#c3ccda' }),
    part('piston', 'Piston', lathe([[.001, -.55], [1.5, -.55], [1.5, .5], [.001, .5]], 56), 'metal', '#d9dee8', { sys: 'moving' }),
    part('rings', 'Piston rings', join(at(ring(1.5, .045, 56, 6), 0, 0, .3), at(ring(1.5, .045, 56, 6), 0, 0, .1)), 'metal', '#3a404a', { sys: 'moving' }),
    stick('conrod', 'Connecting rod', '#b9c0cc', .24, 'moving'),
    part('crank', 'Crankshaft', join(at(along(rod(.3, 3.2, 24), V(0, 1, 0)), 0, 0, 0), at(box(.55, .28, CR + .7), 0, -.45, CR / 2 - .1), at(box(.55, .28, CR + .7), 0, .45, CR / 2 - .1), at(along(rod(.22, 1, 18), V(0, 1, 0)), 0, 0, CR)), 'metal', '#8a93a5', { sys: 'moving' }),
    part('fly', 'Flywheel', at(along(lathe([[.3, -.18], [2.1, -.18], [2.1, .18], [1.75, .18], [1.6, .06], [.3, .06]], 56), V(0, 1, 0)), 0, 1.75, 0), 'metal', '#6b7484', { sys: 'moving' }),
    part('mark', 'Timing mark', at(box(.18, .1, .7), 0, 1.98, 1.55), 'facet', '#ffd36b', { sys: 'moving' }),
    part('gas', 'Gas in the cylinder', lathe([[.001, -.5], [1.46, -.5], [1.46, .5], [.001, .5]], 48), 'glass', '#6ab8f0', { sys: 'gas', alpha: .45 }),
    part('plug', 'Spark plug', join(at(rod(.2, .9, 16), 0, 0, top + 1.25), at(rod(.07, .35, 8), 0, 0, top + .55)), 'metal', '#e8e3d5', { sys: 'head' }),
    part('spark', 'Spark', at(ball(.3, 12), 0, 0, top + .3), 'gloss', '#fff27a', { sys: 'head' })]
  for (const [id, n, x, c] of [['in', 'Inlet valve', -.85, '#5a98e0'], ['out', 'Outlet valve', .85, '#e0675a']]) {
    P.push(part(id, n, join(at(rod(.55, .16, 32, .4), x, 0, top + .55), at(rod(.1, 1.7, 12), x, 0, top + 1.45)), 'metal', c, { sys: 'head' }))
    P.push(part('p' + id, id === 'in' ? 'Inlet port' : 'Exhaust port', tube([V(x, 0, top + .75), V(x * 1.7, 0, top + 1.2), V(x * 3.1, 0, top + 1.3)], .42, 14, 30), 'glass', c, { sys: 'head', alpha: .35 }))
  }
  const info = { Cylinder: 'The piston slides inside it. Water or air around it carries heat away.', Piston: 'Pushed down by the burning gas; it turns the push into movement.', 'Piston rings': 'Seal the gap so that gas does not leak past.', 'Connecting rod': 'Joins the piston to the crank and turns up-and-down into round.', Crankshaft: 'Turns two times for one full cycle of four strokes. It drives the wheels.', Flywheel: 'A heavy wheel that keeps the engine turning through the three strokes that give no work.', 'Timing mark': 'Shows where in its turn the crankshaft is.', 'Gas in the cylinder': 'Fuel and air, then burning gas, then exhaust.', 'Spark plug': 'Makes the spark that lights the mixture, just at the top of the compression.', Spark: 'Fires once in every two turns.', 'Inlet valve': 'Opens to let the mixture in.', 'Outlet valve': 'Opens to let the burnt gas out.', 'Inlet port': 'Brings air and fuel.', 'Exhaust port': 'Leads the burnt gas to the silencer.' }
  // The cut opens the cylinder only: what moves inside stays whole.
  for (const p of P) if (p.id !== 'block' && p.id !== 'pin' && p.id !== 'pout') p.whole = true
  return { parts: P, view: { az: .42, el: .12, radius: 5.6, target: [0, 0, 2.5] }, cut: [0, -1, 0, -.02], sliced: true, info, order: ['block', 'gas', 'head'] }
}
function enginePose(set, v) {
  const d = v.a, a = deg(d), h = piston(a), pin = [CR * Math.sin(a), 0, CR * Math.cos(a)], top = CR + ROD + .55, k = Math.floor(d / 180) % 4
  shape(set, 'piston', (x, y, z) => [x, y, z + h]); shape(set, 'rings', (x, y, z) => [x, y, z + h]); lay(set, 'conrod', pin, [0, 0, h - .2])
  spin(set, 'crank', [0, 0, 0], [0, 1, 0], a); spin(set, 'fly', [0, 0, 0], [0, 1, 0], a); spin(set, 'mark', [0, 0, 0], [0, 1, 0], a)
  const gas0 = h + .5, gas1 = top + .58; shape(set, 'gas', (x, y, z) => [x, y, z > 0 ? gas1 : gas0])
  tint(set, 'gas', k === 2 ? (d < 450 ? '#ffd36b' : '#ff7a2a') : STROKES[k][2])
  const lift = s => Math.max(0, Math.sin((d % 720 - s) / 180 * Math.PI)) * (d >= s && d < s + 180 ? .55 : 0)
  shape(set, 'in', (x, y, z) => [x, y, z - lift(0)]); shape(set, 'out', (x, y, z) => [x, y, z - lift(540)]); there(set, 'spark', d > 350 && d < 385)
}
const engineText = v => { const d = v.a, k = Math.floor(d / 180) % 4; return `<h2>${k + 1}. ${STROKES[k][0]}</h2><p>${STROKES[k][1]}</p><small>Crank angle ${Math.round(d)}° of 720°. ${v._play ? 'Shown twenty times slower than it runs.' : 'Intake, compression, power, exhaust.'}</small>` }

// ---------------- gears ----------------
const M0 = .2
export const ratio = v => ({ speed: v.t1 / v.t2, turns: (v.idler === 1 ? 1 : -1) })
function gear(t, thick = .5, hole = .22) {
  const r = M0 * t / 2, ro = r + M0 * .95, ri = r - M0 * 1.15, o = []
  for (let i = 0; i < t; i++) for (const [q, rr] of [[-.36, ri], [-.16, ro], [.16, ro], [.36, ri]]) { const a = (i + q) / t * TAU; o.push([rr * Math.cos(a), rr * Math.sin(a)]) }
  return slab(o, -thick / 2, thick / 2)
}
export function centers(v) { const r = t => M0 * t / 2, x1 = 0, x2 = v.idler ? r(v.t1) + 2 * r(v.ti) + r(v.t2) : r(v.t1) + r(v.t2), xi = r(v.t1) + r(v.ti), mid = x2 / 2; return { a: -mid, i: xi - mid, b: x2 - mid } }
function gears(v) {
  const c = centers(v), P = []
  const wheel = (id, name, t, x, col) => { P.push(part(id, name, at(gear(t), x, 0, 0), 'metal', col, { sys: 'wheels' }), part(id + 'h', 'Axle', at(along(rod(.2, .9, 16), V(0, 1, 0)), x, 0, 0), 'metal', '#dfe5ee', { sys: 'axles' }), part(id + 'm', 'Mark on ' + name.toLowerCase(), at(ball(.13, 10), x + M0 * t / 2 - .45, -.3, 0), 'gloss', '#ffffff', { sys: 'axles' })) }
  wheel('a', 'Driving gear', v.t1, c.a, '#e8a94a'); if (v.idler) wheel('i', 'Idler gear', v.ti, c.i, '#9aa3b2'); wheel('b', 'Driven gear', v.t2, c.b, '#5a98e0')
  const info = { 'Driving gear': 'Turned by the motor or the hand.', 'Driven gear': 'Turned by the other. Speed goes down as turning force goes up.', 'Idler gear': 'Sits between: it changes the direction of the last wheel but not the ratio.', Axle: 'Each wheel turns on its own.', 'Mark on driving gear': 'Count its turns.', 'Mark on driven gear': 'Count its turns and compare.', 'Mark on idler gear': 'It turns the other way from its neighbours.' }
  const half = Math.max(c.b - c.a, 4) / 2 + M0 * Math.max(v.t1, v.t2) / 2
  return { parts: P, view: { az: 0, el: .12, radius: half * 1.05, target: [0, 0, 0] }, info, order: ['axles', 'wheels'] }
}
function gearPose(set, v) {
  const c = centers(v), th = deg(v.a)
  // Seen from the front a turn about -y is anticlockwise. Each wheel is set so that a tooth meets a gap.
  const turn = (id, x, a) => { spin(set, id, [x, 0, 0], [0, -1, 0], a); spin(set, id + 'm', [x, 0, 0], [0, -1, 0], a) }
  turn('a', c.a, th)
  if (v.idler) { const ai = Math.PI + Math.PI / v.ti - th * v.t1 / v.ti; turn('i', c.i, ai); turn('b', c.b, Math.PI + Math.PI / v.t2 - (ai) * v.ti / v.t2) }
  else turn('b', c.b, Math.PI + Math.PI / v.t2 - th * v.t1 / v.t2)
}
const gearText = v => { const r = ratio(v); return `<h2>${v.t2} : ${v.t1} = ${fx(v.t2 / v.t1)} : 1</h2><p>While the driving gear turns once, the driven gear turns <b>${fx(r.speed)}</b> times, ${r.turns > 0 ? 'the same way' : 'the other way'}.</p><p>Turning force is multiplied by <b>${fx(v.t2 / v.t1)}</b>.</p><small>${v.t2 > v.t1 ? 'Slower but stronger: a low gear for going uphill.' : v.t2 < v.t1 ? 'Faster but weaker: a high gear for flat roads.' : 'Same speed, same force.'}</small>` }

export const SIMS = {
  surface: ['maths', 'Surfaces', 'z = f(x, y), slopes and sections', { title: 'Surfaces', ctl: v => [ch('k', 'Function', Object.entries(SURF).map(([k, s]) => [k, s[0]])), sl('a', 'a', -1.5, 1.5, .1, x => (+x).toFixed(1)), ...(v.k === 'plane' ? [sl('b', 'b', -1.5, 1.5, .1, x => (+x).toFixed(1))] : []), sl('x', 'x of the point', -4, 4, .1, x => (+x).toFixed(1)), sl('y', 'y of the point', -4, 4, .1, x => (+x).toFixed(1))], vals: { k: 'saddle', a: 1, b: .5, x: 2, y: 1 }, build: surface, rebuild: ['k', 'a', 'b'], pose: surfacePose, say: surfaceText }],
  vectors: ['maths', 'Vectors', 'Add, dot and cross in space', { title: 'Vectors', ctl: () => [ch('show', 'Show', [['sum', 'Sum'], ['dot', 'Dot product'], ['cross', 'Cross product']]), ...['ax', 'ay', 'az', 'bx', 'by', 'bz'].map(k => sl(k, `${k[1]} of ${k[0]}`, -4, 4, 1))], vals: { show: 'sum', ax: 3, ay: 1, az: 0, bx: 0, by: 2, bz: 3 }, build: vectors, pose: vectorPose, say: vectorText }],
  trig: ['maths', 'Sine and cosine', 'The circle that draws the waves', { title: 'Sine and cosine', ctl: v => [ch('k', 'Look', [['flat', 'Circle and curves'], ['helix', 'In space (helix)']]), play('Turn'), sl('a', 'Angle θ', 0, v.k === 'helix' ? 720 : 360, 1, x => Math.round(x) + '°')], vals: { k: 'flat', a: 40 }, build: trig, rebuild: ['k'], refit: ['k'], drive: { k: 'a', rate: 40, max: v => v.k === 'helix' ? 720 : 360 }, pose: trigPose, say: trigText, live: true }],
  engine: ['machines', 'Four-stroke engine', 'Piston, valves and spark, stroke by stroke', { title: 'Four-stroke engine', ctl: () => [play('Run'), sl('a', 'Crank angle', 0, 720, 5, x => Math.round(x) + '°'), sl('rpm', 'Turns a minute', 100, 900, 50)], vals: { a: 90, rpm: 300 }, build: engine, drive: { k: 'a', rate: v => v.rpm * .3, max: 720 }, pose: enginePose, say: engineText, live: true }],
  gears: ['machines', 'Gears', 'Teeth, ratios and turning force', { title: 'Gears', ctl: v => [play('Turn'), sl('t1', 'Teeth of the driving gear', 8, 40, 1), sl('t2', 'Teeth of the driven gear', 8, 40, 1), ch('idler', 'Idler gear between', [[0, 'No'], [1, 'Yes']]), ...(v.idler ? [sl('ti', 'Teeth of the idler', 8, 30, 1)] : []), sl('a', 'Turn by hand', 0, 720, 3, x => Math.round(x % 360) + '°')], vals: { t1: 12, t2: 30, idler: 0, ti: 14, a: 0 }, build: gears, rebuild: ['t1', 't2', 'idler', 'ti'], refit: ['t1', 't2', 'idler', 'ti'], drive: { k: 'a', rate: 46, max: v => 360 * v.t2 * (v.idler ? v.ti : 1) }, pose: gearPose, say: gearText }],
}
