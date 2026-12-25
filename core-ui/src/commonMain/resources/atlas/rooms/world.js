// The sky and the Earth: moon phases, seasons, volcanoes, plate borders, contour lines and the water cycle. Written for Anotelly.
import { rnd, join, at, ball, box, rod, ring, lathe, tube, blob, map, along } from '../geo.js'
import { V, TAU, part, sl, ch, play, fx, deg, move, shift, there, size, lay, shape, spin, stick, arrow, marble, field, slab, reslab } from '../kit.js'

/** Half a ball with its flat side, looking to +x. */
const half = (r, n = 16) => blob((x, y, z) => Math.min(r - Math.hypot(x, y, z), x), [-.05, -r * 1.05, -r * 1.05], [r * 1.05, r * 1.05, r * 1.05], n)
const flip = m => map(m, v => V(-v.x, -v.y, v.z))

// ---------------- the Moon ----------------
const MONTH = 29.53
export const phaseName = d => { const a = ((d % MONTH) + MONTH) % MONTH / MONTH; return ['New moon', 'Waxing crescent', 'First quarter', 'Waxing gibbous', 'Full moon', 'Waning gibbous', 'Last quarter', 'Waning crescent'][Math.round(a * 8) % 8] }
function moon() {
  const P = [part('sun', 'Sun (far away, not to scale)', at(ball(2.2, 40), -13, 0, 0), 'gloss', '#ffc23c', { sys: 'sun' }),
    part('day', 'Earth: day side', flip(half(1.5)), 'plain', '#4a9be8', { sys: 'earth' }), part('night', 'Earth: night side', half(1.5), 'plain', '#1f2f55', { sys: 'earth' }),
    part('lit', 'Moon: lit half', flip(half(.62)), 'plain', '#f2efe2', { sys: 'moon' }), part('dark', 'Moon: dark half', half(.62), 'plain', '#4a4c55', { sys: 'moon' }),
    part('orbit', 'Orbit of the Moon', ring(5.5, .025, 120, 5), 'plain', '#6b7484', { sys: 'orbit', open: true }),
    part('seen', 'As seen from Earth', along(rod(1.2, .08, 48), V(0, 1, 0)), 'plain', '#3a3d46', { sys: 'seen' }), part('seenlit', 'Lit part you can see', box(1, .1, 1), 'plain', '#f6f3e4', { sys: 'seen' })]
  // The lit shape is a band of 24 slices: its two edges are moved for each day.
  const n = 25, outline = [...Array(n).keys()].map(i => [1, i / (n - 1) - .5]).concat([...Array(n).keys()].reverse().map(i => [-1, i / (n - 1) - .5]))
  P[P.length - 1] = part('seenlit', 'Lit part you can see', slab(outline, -.08, .02), 'plain', '#f6f3e4', { sys: 'seen' })
  for (let i = 0; i < 3; i++) P.push(arrow('ray' + i, 'Sunlight', '#ffd36b', .035))
  const info = { 'Sun (far away, not to scale)': 'Lights one half of the Earth and one half of the Moon at all times.', 'Earth: day side': 'Faces the Sun.', 'Earth: night side': 'Turned away from the Sun.', 'Moon: lit half': 'The half facing the Sun. Always exactly half of the Moon is lit.', 'Moon: dark half': 'The half turned away from the Sun. It is not the “far side”: it changes through the month.', 'Orbit of the Moon': 'One round in 27.3 days; from new moon to new moon 29.5 days. Tilted 5° to the orbit of the Earth.', 'As seen from Earth': 'The face of the Moon in the sky (northern half of the world).', 'Lit part you can see': 'The part of the lit half that is turned towards us: the phase.', Sunlight: 'Comes almost parallel because the Sun is so far.' }
  return { parts: P, view: { az: 0, el: 1.05, radius: 8.4, target: [-.6, .4, 0] }, info }
}
function moonPose(set, v) {
  const d = v.d, a = d / MONTH * TAU, tilt = v.tilt ? deg(5) * 4 : 0
  // New moon stands towards the Sun (-x). The node of the tilted orbit lies where new and full moon fall in March and September.
  const x = -5.5 * Math.cos(a), y = -5.5 * Math.sin(a), z = Math.sin(a + deg(v.node)) * 5.5 * Math.sin(tilt)
  move(set, 'lit', x - .26, y, z); move(set, 'dark', x + .26, y, z)
  shape(set, 'orbit', (px, py, pz) => { const q = Math.atan2(-py, -px); return [px, py, pz + Math.sin(q + deg(v.node)) * 5.5 * Math.sin(tilt)] })
  const k = Math.cos(a), waxing = d < MONTH / 2, n = 25
  shape(set, 'seenlit', (px, py, pz, i) => { const j = i % (2 * n), q = (j < n ? j : 2 * n - 1 - j) / (n - 1), h = -1.2 + 2.4 * q, w = Math.sqrt(Math.max(0, 1.44 - h * h)), limb = waxing ? w : -w, edge = waxing ? w * k : -w * k; return [(j < n ? limb : edge) + 6.2, i < 2 * n ? -.08 : .02, h + 4] })
  shape(set, 'seen', (px, py, pz) => [px + 6.2, py + .06, pz + 4])
  for (let i = 0; i < 3; i++) { const yy = (i - 1) * 3.4; lay(set, 'ray' + i, [-10, yy, 0], [-7.6, yy, 0]) }
}
const moonText = v => { const d = v.d, a = d / MONTH * TAU, lit = (1 - Math.cos(a)) / 2, z = Math.abs(Math.sin(a + deg(v.node))), isNew = d < 1.2 || d > MONTH - 1.2, isFull = Math.abs(d - MONTH / 2) < 1.2; return `<h2>${phaseName(d)}</h2><p>Day ${fx(d, 1)} of 29.5 · ${Math.round(lit * 100)} % of the face is lit</p><p>${isNew || isFull ? (!v.tilt || z < .2 ? `<b>${isNew ? 'Solar eclipse' : 'Lunar eclipse'}:</b> Sun, ${isNew ? 'Moon and Earth' : 'Earth and Moon'} stand in one line.` : 'No eclipse: the Moon passes above or below the line, because its orbit is tilted.') : 'The phase is not the shadow of the Earth: we see the lit half from the side.'}</p><small>The tilt is drawn four times too large so that it can be seen.</small>` }

// ---------------- seasons ----------------
const MONTHS = ['January', 'February', 'March', 'April', 'May', 'June', 'July', 'August', 'September', 'October', 'November', 'December']
export function sunDay(v) { const day = (v.m - .5) * 30.42, dec = Math.asin(Math.sin(deg(v.tilt)) * Math.sin(TAU * (day - 80) / 365)), k = -Math.tan(deg(v.lat)) * Math.tan(dec), hours = k >= 1 ? 0 : k <= -1 ? 24 : 24 / Math.PI * Math.acos(k), noon = 90 - Math.abs(v.lat - dec / Math.PI * 180); return { dec, hours, noon } }
function seasons() {
  const R = rnd(4), land = blob((x, y, z) => { const d = Math.hypot(x, y, z) || 1, q = V(x, y, z).divideScalar(d), n = Math.sin(q.x * 3.1 + 1.2) * Math.cos(q.y * 2.7 - .4) + .6 * Math.sin(q.z * 4.3 + q.x * 2.2) + .35 * Math.sin(q.y * 8 + q.z * 6) - .25; return Math.min(n * .1, .03 - Math.abs(d - 1.5)) }, [-1.6, -1.6, -1.6], [1.6, 1.6, 1.6], 44)
  const P = [part('sun', 'Sun', ball(1.7, 40), 'gloss', '#ffc23c', { sys: 'sun' }), part('orbit', 'Orbit of the Earth', ring(8, .025, 160, 5), 'plain', '#6b7484', { sys: 'orbit', open: true }),
    part('sea', 'Ocean', ball(1.5, 44), 'plain', '#3f78c9', { sys: 'earth' }), part('land', 'Land (shape made up)', land, 'plain', '#6f9a55', { sys: 'earth' }),
    part('axis', 'Axis of the Earth', rod(.05, 4.4, 10), 'gloss', '#ffffff', { sys: 'lines' }), part('equator', 'Equator', ring(1.53, .025, 72, 5), 'gloss', '#ffd36b', { sys: 'lines', open: true }), part('lat', 'Your latitude', ring(1, .035, 72, 5), 'gloss', '#ff5a4a', { sys: 'lines', open: true }), arrow('ray', 'Sunlight', '#ffd36b', .06)]
  const info = { Sun: 'Its light reaches the Earth almost parallel.', 'Orbit of the Earth': 'Nearly a circle. The distance to the Sun changes by only 3 % and does not cause the seasons.', Ocean: 'Covers about 71 % of the Earth.', 'Land (shape made up)': 'Only to show the turning.', 'Axis of the Earth': 'Tilted 23.4° and pointing to the same star all year. This causes the seasons.', Equator: 'Half way between the poles: day and night are always 12 hours.', 'Your latitude': 'The circle you travel on in one day. The part in daylight gives the length of the day.', Sunlight: 'The higher the Sun stands, the more energy falls on each square metre.' }
  return { parts: P, view: { az: 0, el: .5, radius: 10, target: [0, 0, 0] }, info }
}
function seasonPose(set, v) {
  const m = v.m, a = (m - .5 - 3.2) / 12 * TAU, c = [8 * Math.cos(a), 8 * Math.sin(a), 0], tl = deg(v.tilt)
  // The north pole leans towards -y all year; in June the Earth stands at +y, so the north looks at the Sun.
  const axis = [1, 0, 0]
  for (const id of ['sea', 'land', 'axis', 'equator']) spin(set, id, [0, 0, 0], axis, tl, c)
  const la = deg(v.lat), q = Math.cos(tl), s = Math.sin(tl)
  shape(set, 'lat', (x, y, z) => { const r = Math.hypot(x, y) || 1, tube2 = r - 1, px = x / r * (1.55 * Math.cos(la) + tube2), py = y / r * (1.55 * Math.cos(la) + tube2), pz = 1.55 * Math.sin(la) + z; return [c[0] + px, c[1] + py * q - pz * s, c[2] + py * s + pz * q] })
  lay(set, 'ray', [c[0] * .28, c[1] * .28, 0], [c[0] * .76, c[1] * .76, 0])
}
const seasonText = v => { const m = v.m, d = sunDay(v), north = d.dec > deg(4), south = d.dec < deg(-4); return `<h2>${MONTHS[Math.floor(m - 1) % 12]}</h2><p>At ${Math.abs(v.lat)}° ${v.lat < 0 ? 'south' : 'north'}: daylight <b>${fx(d.hours, 1)} h</b>, the noon Sun stands <b>${Math.max(0, Math.round(d.noon))}°</b> high.</p><p>${north ? 'Summer in the north, winter in the south.' : south ? 'Winter in the north, summer in the south.' : 'Spring and autumn: day and night are nearly equal everywhere.'}</p><small>${v.tilt ? 'Set the tilt to 0 and the seasons are gone.' : 'Without tilt every day has 12 hours all year.'}</small>` }

// ---------------- volcano ----------------
function volcano(v) {
  const shield = v.k === 'shield', H = shield ? 2.2 : 4.2, R = shield ? 7 : 5
  const cone = (h0, h1, r0, r1, crater) => lathe([[.42, h0], [r0, h0], [r1, h1], [crater, h1], [.3, h1 - .35], [.42, h0 + .02]], 56)
  const P = [], layers = shield ? [['Old lava flows', '#4a3f3a'], ['Younger lava flows', '#5e4a42'], ['Newest lava flows', '#3b3230']] : [['Layer of lava', '#5a4038'], ['Layer of ash', '#9b8f82'], ['Newest layer of lava', '#46342f']]
  layers.forEach(([n, c], i) => { const k0 = i / 3, k1 = (i + 1) / 3, rr = k => R * (1 - k) + (shield ? 1.3 : .95) * k; P.push(part('l' + i, n, lathe([[.42, H * k0], [rr(k0), H * k0], [rr(k1), H * k1], [.42, H * k1]], 56), 'plain', c, { sys: 'cone' })) })
  P.push(part('ground', 'Crust', lathe([[.42, -2.4], [8, -2.4], [8, -.02], [.42, -.02]], 56), 'plain', '#7d6a4c', { sys: 'ground' }))
  P.push(part('chamber', 'Magma chamber', at(map(ball(1, 36), p => V(p.x * 3.2, p.y * 3.2, p.z * 1.2)), 0, 0, -3.6), 'gloss', '#ff6a2a', { sys: 'magma', inside: '#ff8a3a' }))
  P.push(part('pipe', 'Vent (pipe)', tube([V(0, 0, -2.8), V(.05, 0, -1), V(-.05, 0, H / 2), V(0, 0, H - .2)], .38, 14, 40), 'gloss', '#ff8a2a', { sys: 'magma', inside: '#ffb04a' }))
  P.push(part('crater', 'Crater', at(ring(shield ? 1.3 : .95, .12, 56, 8), 0, 0, H), 'plain', '#2e2724', { sys: 'cone' }))
  for (let i = 0; i < 3; i++) { const a = [2.5, -.4, .7][i], k = [V(Math.cos(a), Math.sin(a), 0)][0], top = shield ? 1.35 : 1; P.push(part('flow' + i, 'Lava flow', tube([V(k.x * top, k.y * top, H + .06), V(k.x * R * .5, k.y * R * .5, H * .5 + .14), V(k.x * R * .92, k.y * R * .92, H * .1 + .14)], shield ? .22 : .16, 8, 30), 'gloss', '#ff5a1f', { sys: 'lava' })) }
  for (let i = 0; i < 30; i++) P.push(marble('b' + i, 'Lava bomb', .14, '#ff7a2a', 'eruption', 8))
  for (let i = 0; i < 16; i++) P.push(marble('a' + i, 'Ash cloud', .55, shield ? '#b9b2ac' : '#8d8a88', 'eruption', 12, { alpha: .6 }))
  const info = { 'Old lava flows': 'Thin, runny basalt that spread far and built a wide, flat shield.', 'Younger lava flows': 'Each eruption adds a new skin on the old.', 'Newest lava flows': 'The rock of the last eruptions.', 'Layer of lava': 'A stratovolcano is built of alternating lava and ash.', 'Layer of ash': 'Fine rock dust that fell after an explosion and hardened.', 'Newest layer of lava': 'The rock of the last eruptions.', Crust: 'The solid outer skin of the Earth.', 'Magma chamber': 'Molten rock collects here, a few kilometres down, until the pressure is high enough.', 'Vent (pipe)': 'The channel the magma rises through.', Crater: 'The bowl at the top, around the mouth of the pipe.', 'Lava flow': 'Magma that has reached the surface is called lava.', 'Lava bomb': 'Lumps thrown out that harden in flight.', 'Ash cloud': 'Gas and fine rock. It can cool the climate for a year.' }
  for (const p of P) if (p.sys === 'eruption') p.whole = true
  return { parts: P, view: { az: .25, el: .24, radius: 8.2, target: [0, 0, 1] }, cut: [0, -1, 0, 0], sliced: true, info, order: ['eruption', 'lava', 'cone', 'ground'] }
}
function volcanoPose(set, v, t) {
  const shield = v.k === 'shield', H = shield ? 2.2 : 4.2, R = rnd(3), on = v.s > 0, s = v.s / 100
  for (let i = 0; i < 30; i++) { const q = (t * (.45 + R() * .2) + R()) % 1, a = R() * TAU, out = (.5 + R() * 2.6) * (shield ? .6 : 1), up = (shield ? 2 : 4) * (.4 + R() * .6) * (.3 + s); move(set, 'b' + i, Math.cos(a) * out * q, Math.sin(a) * out * q, H + up * 4 * q * (1 - q)); there(set, 'b' + i, on && i < 6 + s * 24) }
  for (let i = 0; i < 16; i++) { const q = (t * .09 + i / 16) % 1, a = i * 2.4; move(set, 'a' + i, q * q * 4 + Math.cos(a) * q * 1.3, Math.sin(a) * q * 1.6, H + .5 + q * (shield ? 2.2 : 5) * (.5 + s)); size(set, 'a' + i, on ? (.3 + q * 1.5) * (shield ? .5 : 1) * (.4 + s) : 0) }
  for (let i = 0; i < 3; i++) there(set, 'flow' + i, v.s > i * 25)
}
const volcanoText = v => `<h2>${v.k === 'shield' ? 'Shield volcano' : 'Stratovolcano'}</h2><p>${v.k === 'shield' ? 'Runny lava with little gas flows out quietly and far. Mauna Loa in Hawaii is one.' : 'Sticky lava traps gas until it bursts out. Steep cones such as Fuji and Vesuvius.'}</p><small>The model is cut open to show the chamber and the pipe. Close the cut to see the mountain.</small>`

// ---------------- plate borders ----------------
const PLATES = { apart: 'Moving apart', under: 'One dives under', crash: 'Continents collide', slide: 'Sliding past' }
const LEFT = (k, q) => ({ apart: [[-9, -1.6], [-.25 - q * 1.6, -1.6], [-.25 - q * 1.6, -.1], [-1.2 - q * 1.4, .35], [-3 - q, .1], [-9, 0]], under: [[-9, -1.6], [0, -1.6], [2 + q * 2.6, -3.2 - q * .8], [2.7 + q * 2.6, -2.2 - q * .8], [.8, -.2], [-9, -.2]], crash: [[-9, -1.8], [.4, -1.8], [1.2, -2.6 - q], [.6 + q * .2, .3 + q * 2.4], [-1.4, .4 + q * 1.1], [-9, .4]], slide: [[-8, -1.6], [0, -1.6], [0, 0], [-2, 0], [-4, 0], [-8, 0]] })[k]
const RIGHT = (k, q) => ({ apart: LEFT('apart', q).map(([x, z]) => [-x, z]), under: [[.8, -.2], [.8 + .8 * (1.9 + q * 2.6) / (2 + q * .8), -1], [.8 + 1.6 * (1.9 + q * 2.6) / (2 + q * .8), -1.8], [9, -1.8], [9, .5], [3.2, .5]], crash: [[1.2, -2.6 - q], [2, -1.8], [9, -1.8], [9, .4], [1.8, .4 + q * 1.1], [.6 + q * .2, .3 + q * 2.4]], slide: [[0, -1.6], [8, -1.6], [8, 0], [4, 0], [2, 0], [0, 0]] })[k]
function plates(v) {
  const k = v.k, slide = k === 'slide', P = []
  P.push(part('left', k === 'under' ? 'Oceanic plate' : k === 'crash' ? 'Continental plate' : slide ? 'One plate' : 'Plate moving left', slab(LEFT(k, 0), -3, slide ? 0 : 3), 'plain', k === 'under' ? '#4a5568' : '#8a6f4e', { sys: 'plates' }))
  P.push(part('right', k === 'under' ? 'Continental plate' : k === 'crash' ? 'The other continent' : slide ? 'The other plate' : 'Plate moving right', slab(RIGHT(k, 0), slide ? 0 : -3, 3), 'plain', '#9b7d55', { sys: 'plates' }))
  P.push(part('mantle', 'Mantle (hot, slowly flowing rock)', at(box(18, 6, 2.2), 0, 0, -5), 'plain', '#c9592f', { sys: 'mantle' }))
  if (k === 'apart') P.push(part('magma', 'Rising magma', slab([[-.25, -3.9], [.25, -3.9], [.25, -.2], [-.25, -.2]], -2.98, 2.98), 'gloss', '#ff6a2a', { sys: 'magma' }), part('sea', 'Ocean', at(box(18, 6, .9), 0, 0, .75), 'glass', '#3f8fd6', { sys: 'water', alpha: .3 }))
  if (k === 'under') { P.push(part('sea', 'Ocean', slab([[-9, -.2], [.8, -.2], [1.6, .5], [-9, .5]], -3, 3), 'glass', '#3f8fd6', { sys: 'water', alpha: .35 }), part('volc', 'Volcano above the diving plate', at(lathe([[.001, 0], [1.1, 0], [.25, 1], [.001, 1]], 32), 5.4, 0, .5), 'plain', '#5a4038', { sys: 'features' }), part('melt', 'Magma rising', tube([V(4.2, 0, -3), V(4.9, 0, -1.6), V(5.4, 0, 1.4)], .16, 8, 30), 'gloss', '#ff6a2a', { sys: 'magma' })) }
  if (slide) P.push(part('road', 'Road across the fault', at(box(7, .7, .12), -3.5, -.4, .07), 'plain', '#3a404a', { sys: 'features' }), part('road2', 'The same road, carried away', at(box(7, .7, .12), 3.5, -.4, .07), 'plain', '#3a404a', { sys: 'features' }))
  P.push(marble('focus', 'Focus of an earthquake', .28, '#ffe08a', 'quake'), arrow('m1', 'Direction of movement', '#ffffff', .1), arrow('m2', 'Direction of movement', '#ffffff', .1))
  const info = { 'Oceanic plate': 'Thin and heavy. Where it meets a continent it sinks back into the mantle.', 'Continental plate': 'Thick and light: it stays on top.', 'The other continent': 'Too light to sink, so both crumple into high mountains, like the Himalayas.', 'One plate': 'Slides past its neighbour; the rock catches and then jumps: an earthquake.', 'The other plate': 'Moves the other way. The San Andreas Fault is such a border.', 'Plate moving left': 'New sea floor forms in the gap, as at the Mid-Atlantic Ridge.', 'Plate moving right': 'New sea floor forms in the gap, as at the Mid-Atlantic Ridge.', 'Mantle (hot, slowly flowing rock)': 'Solid rock that creeps a few centimetres a year and carries the plates.', 'Rising magma': 'Melts because the pressure drops, and hardens into new crust.', Ocean: 'Water above the sea floor.', 'Volcano above the diving plate': 'Water from the sinking plate lets rock melt: a chain of volcanoes, as around the Pacific.', 'Magma rising': 'Molten rock finds its way up.', 'Road across the fault': 'Shows how far the two sides have moved.', 'The same road, carried away': 'The other half of the road.', 'Focus of an earthquake': 'Where the rock breaks. The point above on the surface is the epicentre.', 'Direction of movement': 'Plates move a few centimetres a year, about as fast as fingernails grow.' }
  return { parts: P, view: slide ? { az: .35, el: .75, radius: 8.6, target: [0, 0, -1] } : { az: .1, el: .2, radius: 8.6, target: [0, 0, -1.2] }, info, order: ['water', 'features', 'plates'] }
}
function platePose(set, v, t) {
  const p = Math.min(1, v.q), k = v.k
  if (k === 'slide') { const d = p * 2.4; reslab(set, 'left', LEFT(k, p), -3, 0); shape(set, 'left', (x, y, z) => [x, y - d, z]); reslab(set, 'right', RIGHT(k, p), 0, 3); shape(set, 'right', (x, y, z) => [x, y + d, z]); shift(set, 'road', 0, -d); shift(set, 'road2', 0, d) }
  else { reslab(set, 'left', LEFT(k, p), -3, 3); reslab(set, 'right', RIGHT(k, p), -3, 3) }
  if (k === 'apart') reslab(set, 'magma', [[-.25 - p * 1.55, -3.9], [.25 + p * 1.55, -3.9], [.25 + p * 1.55, -1], [-.25 - p * 1.55, -1]], -2.98, 2.98)
  const quake = (v._play ? Math.sin(t * 7) > .6 : true) && p > .15; there(set, 'focus', quake && k !== 'apart' || k === 'apart' && p > .3)
  const f = { apart: [0, -3.02, -1.2], under: [2.2, -3.02, -1.8], crash: [.9, -3.02, -1.4], slide: [0, 0, -.8] }[k]; move(set, 'focus', ...f)
  if (k === 'slide') { lay(set, 'm1', [-4, 1.5, .5], [-4, -1.5, .5]); lay(set, 'm2', [4, -1.5, .5], [4, 1.5, .5]) } else if (k === 'apart') { lay(set, 'm1', [-3.5, -3.1, 1.6], [-6, -3.1, 1.6]); lay(set, 'm2', [3.5, -3.1, 1.6], [6, -3.1, 1.6]) } else { lay(set, 'm1', [-6.5, -3.1, 1.2], [-4, -3.1, 1.2]); if (k === 'crash') lay(set, 'm2', [6.5, -3.1, 1.2], [4, -3.1, 1.2]); else lay(set, 'm2', [8, -3.1, 1.2], [8, -3.1, 1.2]) }
}
const plateText = v => `<h2>${PLATES[v.k]}</h2><p>${{ apart: 'A <b>divergent</b> border: the plates part, magma fills the gap and new crust forms. Small earthquakes.', under: 'A <b>subduction</b> zone: the heavier ocean floor dives under the continent. Deep trench, volcanoes, the strongest earthquakes.', crash: 'A <b>collision</b>: neither sinks, the crust folds and thickens into mountains. Strong earthquakes, few volcanoes.', slide: 'A <b>transform</b> border: no crust is made or lost. Stress builds up and is released in earthquakes.' }[v.k]}</p><small>Time is squeezed: what you see takes millions of years. Sizes are not to scale.</small>`

// ---------------- contour lines ----------------
const gauss = (x, y, cx, cy, s) => Math.exp(-((x - cx) ** 2 + (y - cy) ** 2) / (s * s))
export const LAND = { hill: ['A single hill', (x, y) => 3.2 * gauss(x, y, 0, 0, 2.6)], peaks: ['Two peaks and a saddle', (x, y) => 3.3 * gauss(x, y, -2.1, 0, 1.9) + 2.7 * gauss(x, y, 2.1, .4, 1.8)], valley: ['A river valley', (x, y) => .5 + .2 * (y + 5) * .5 + 2.2 * (1 - Math.exp(-((x - .9 * Math.sin(y * .6)) ** 2) / 3.2))], ridge: ['A ridge and a steep slope', (x, y) => 3 * Math.exp(-((x - .12 * y * y + 1) ** 2) / (x < .12 * y * y - 1 ? 9 : 1.4))], crater: ['A crater', (x, y) => { const r = Math.hypot(x, y); return 2.6 * Math.exp(-((r - 2.4) ** 2) / 1.6) + .3 }] }
const HEIGHT = 100
function contours(f, level, half = 5, n = 80) {
  const out = [], d = 2 * half / n, V2 = (i, j) => f(-half + i * d, -half + j * d) - level
  for (let j = 0; j < n; j++) for (let i = 0; i < n; i++) {
    const c = [[i, j], [i + 1, j], [i + 1, j + 1], [i, j + 1]], s = c.map(([a, b]) => V2(a, b)), pts = []
    for (let k = 0; k < 4; k++) { const a = s[k], b = s[(k + 1) % 4]; if ((a > 0) !== (b > 0)) { const q = a / (a - b), p = c[k], r = c[(k + 1) % 4]; pts.push([-half + (p[0] + (r[0] - p[0]) * q) * d, -half + (p[1] + (r[1] - p[1]) * q) * d]) } }
    for (let k = 0; k + 1 < pts.length; k += 2) out.push([pts[k], pts[k + 1]])
  }
  return out
}
function band(a, b, z, w) { const dx = b[0] - a[0], dy = b[1] - a[1], L = Math.hypot(dx, dy) || 1, ux = dx / L * w / 2, uy = dy / L * w / 2; return { pos: [a[0] - ux + uy, a[1] - uy - ux, z, b[0] + ux + uy, b[1] + uy - ux, z, b[0] + ux - uy, b[1] + uy + ux, z, a[0] - ux - uy, a[1] - uy + ux, z], idx: [0, 1, 2, 0, 2, 3] } }
function terrain(v) {
  const f = LAND[v.k][1], P = [part('land', 'Land', field(f, 5, 72, -.6), 'soft', '#7c9a55', { sys: 'land', inside: '#a5865f' })]
  const lines = [], bold = [], step = v.i / HEIGHT
  // A line is a narrow band of two triangles for each square of the grid it crosses: light enough for a phone.
  for (let n = 1; n * step < 4.4; n++) for (const [a, b] of contours(f, n * step, 5, 64)) (n % 5 ? lines : bold).push(band(a, b, n * step + .025, n % 5 ? .028 : .055))
  if (lines.length) P.push(part('lines', `Contour lines, every ${v.i} m`, join(lines), 'gloss', '#3a2a1a', { sys: 'contours', open: true }))
  if (bold.length) P.push(part('bold', `Index contour, every ${5 * v.i} m`, join(bold), 'gloss', '#1d130a', { sys: 'contours', open: true }))
  if (v.k === 'valley') P.push(part('river', 'River', tube(Array.from({ length: 21 }, (_, i) => { const y = -5 + i / 2, x = .9 * Math.sin(y * .6); return V(x, y, f(x, y) + .03) }), .12, 8, 80), 'gloss', '#3f8fd6', { sys: 'water' }))
  P.push(part('water', 'Water level', box(9.96, 9.96, 1), 'glass', '#3f8fd6', { sys: 'water', alpha: .42 }))
  const info = { Land: 'Cut it open to see the profile: the shape of the ground along a line.', [`Contour lines, every ${v.i} m`]: 'Each line joins points of the same height. Close lines mean a steep slope, wide ones a gentle slope.', [`Index contour, every ${5 * v.i} m`]: 'Every fifth line is drawn thicker and carries the height on a map.', River: 'Contour lines bend into a V that points upstream.', 'Water level': 'Raise it: the shore is always a contour line.' }
  return { parts: P, view: { az: .45, el: .62, radius: 6.6, target: [0, 0, .8] }, info, order: ['water', 'contours'] }
}
const terrainPose = (set, v) => { const h = v.w / HEIGHT; shape(set, 'water', (x, y, z) => [x, y, z > 0 ? h : -.59]); there(set, 'water', v.w > 0) }
const terrainText = v => { const f = LAND[v.k][1]; let top = 0; for (let x = -5; x <= 5; x += .25) for (let y = -5; y <= 5; y += .25) top = Math.max(top, f(x, y)); return `<h2>${LAND[v.k][0]}</h2><p>Highest point <b>${Math.round(top * HEIGHT)} m</b> · a line every <b>${v.i} m</b></p><p>Look from above (More → Look from a side) to see it as a map.</p><small>Cut open to draw a height profile.</small>` }

// ---------------- the water cycle ----------------
function cycle() {
  const hill = (x, y) => -.2 + 4 * gauss(x, y, 4.2, 1, 2.6) - .9 * (x < -1 ? Math.min(1, -1 - x) : 0)
  const P = [part('land', 'Land and mountain', field(hill, 7, 56, -2.2), 'soft', '#6f9a55', { sys: 'land', inside: '#9b7d55' }),
    part('sea', 'Sea', slab([[-6.98, -1.08], [-1.7, -1.08], [-1.4, -.45], [-6.98, -.45]], -6.98, 6.98), 'glass', '#3f8fd6', { sys: 'water', alpha: .6 }),
    part('river', 'River', tube([V(3.4, .4, 3.05), V(2.2, -.6, 1.4), V(.6, -.3, .1), V(-1.6, -.8, -.4)].map(p => V(p.x, p.y, Math.max(p.z, hill(p.x, p.y) + .04))), .16, 8, 60), 'gloss', '#4aa0e8', { sys: 'water' }),
    part('ground', 'Groundwater', tube([V(3.5, -.5, -.8), V(1, -1, -1.6), V(-2.4, -1, -1.3)], .2, 8, 40), 'glass', '#6ac0f0', { sys: 'water', alpha: .7 }),
    part('sun', 'Sun', at(ball(.9, 30), -6, 2, 6.4), 'gloss', '#ffc23c', { sys: 'sky' })]
  for (const [id, x, y, z] of [['c1', -3.5, 0, 5], ['c2', 3.6, .8, 5.6]]) P.push(part(id, id === 'c1' ? 'Cloud over the sea' : 'Cloud over the mountain', join([[0, 0, 0, 1], [1, .2, .1, .75], [-1, -.1, -.1, .7], [.4, -.3, .5, .65], [-.4, .3, .4, .6]].map(([a, b, c, r]) => at(ball(r, 20), x + a, y + b, z + c))), 'soft', id === 'c1' ? '#eef2f7' : '#b9c2d0', { sys: 'sky' }))
  for (let i = 0; i < 22; i++) P.push(marble('v' + i, 'Water vapour', .09, '#cfeaff', 'vapour', 7))
  for (let i = 0; i < 26; i++) P.push(marble('r' + i, 'Rain', .09, '#4aa0e8', 'rain', 7))
  P.push(arrow('a1', 'Evaporation', '#ffd36b', .09), arrow('a2', 'Wind carries the clouds', '#ffffff', .09), arrow('a3', 'Rain falls', '#4aa0e8', .09), arrow('a4', 'Water seeps into the ground', '#6ac0f0', .09))
  const info = { 'Land and mountain': 'Air is forced up the mountain, cools and drops its water on this side.', Sea: 'Holds about 97 % of all water on Earth.', River: 'Carries rain and melted snow back to the sea.', Groundwater: 'Water that has sunk into soil and rock. It feeds wells and springs.', Sun: 'Its heat drives the whole cycle.', 'Cloud over the sea': 'Vapour cools high up and condenses into tiny drops.', 'Cloud over the mountain': 'Grows heavy as it is pushed higher.', 'Water vapour': 'Water as an invisible gas (drawn here so that you can see it).', Rain: 'Precipitation: rain, snow or hail.', Evaporation: 'The Sun turns water into vapour; plants give off vapour too (transpiration).', 'Wind carries the clouds': 'Water moves from over the sea to over the land.', 'Rain falls': 'Drops too heavy to float fall out of the cloud.', 'Water seeps into the ground': 'Infiltration fills the groundwater.' }
  return { parts: P, view: { az: .12, el: .28, radius: 9, target: [0, 0, 1.6] }, info, order: ['vapour', 'rain', 'sky', 'water'] }
}
function cyclePose(set, v, t) {
  const R = rnd(8), on = s => v.s === 'all' || v.s === s
  for (let i = 0; i < 22; i++) { const q = (t * .16 + i / 22) % 1; move(set, 'v' + i, -5.6 + R() * 3.6 + Math.sin(q * 9 + i) * .2, (R() - .5) * 3, -.4 + q * 4.9); there(set, 'v' + i, on('up')) }
  for (let i = 0; i < 26; i++) { const q = (t * .6 + R()) % 1, x = 2.4 + R() * 2.4, y = (R() - .2) * 2; move(set, 'r' + i, x - q * .3, y, 5 - q * 2.4); there(set, 'r' + i, on('rain')) }
  lay(set, 'a1', [-4.6, -2.4, .4], on('up') ? [-4.6, -2.4, 3.2] : [-4.6, -2.4, .4]); lay(set, 'a2', [-2, 0, 6.3], on('wind') ? [1.6, .5, 6.6] : [-2, 0, 6.3]); lay(set, 'a3', [5.6, -.6, 4.8], on('rain') ? [5.6, -.6, 2.6] : [5.6, -.6, 4.8]); lay(set, 'a4', [2.2, -3, 1], on('back') ? [1.6, -3, -1.2] : [2.2, -3, 1])
}
const cycleText = v => `<p>${{ all: '<b>The water cycle:</b> evaporation → clouds (condensation) → wind → rain → rivers and groundwater → sea.', up: '<b>Evaporation and transpiration.</b> The Sun lifts about 1,000 cubic kilometres of water a day.', wind: '<b>Condensation and transport.</b> Rising air cools by about 6.5 °C each kilometre; vapour becomes drops.', rain: '<b>Precipitation.</b> Most falls on the side of the mountain that faces the wind; behind it is a dry “rain shadow”.', back: '<b>Run-off and infiltration.</b> Rivers take days, groundwater can take thousands of years.' }[v.s]}</p><small>The water you drink has been round this cycle countless times.</small>`

export const SIMS = {
  moon: ['space', 'Moon phases', 'Why the Moon changes, and eclipses', { title: 'Moon phases and eclipses', ctl: () => [play('Let a month pass'), sl('d', 'Day of the month', 0, 29.5, .1, x => (+x).toFixed(1)), ch('tilt', 'Tilt of the orbit', [[1, 'As it is'], [0, 'None']]), sl('node', 'Time of the year', 0, 180, 5, x => x + '°')], vals: { d: 3.7, tilt: 1, node: 90 }, build: moon, drive: { k: 'd', rate: 2, max: MONTH }, pose: moonPose, say: moonText, live: true }],
  seasons: ['space', 'Seasons', 'Tilt, day length and the noon Sun', { title: 'Seasons', ctl: () => [play('Let a year pass'), sl('m', 'Month', 1, 12, .5, x => MONTHS[Math.floor(x - 1) % 12]), sl('lat', 'Latitude', -90, 90, 1, x => Math.abs(x) + '° ' + (x < 0 ? 'S' : 'N')), sl('tilt', 'Tilt of the axis', 0, 45, .1, x => (+x).toFixed(1) + '°')], vals: { m: 6, lat: 28, tilt: 23.4 }, build: seasons, drive: { k: 'm', rate: 1.2, min: 1, max: 13 }, pose: seasonPose, say: seasonText, live: true }],
  volcano: ['earth', 'Volcano', 'Look inside and let it erupt', { title: 'Volcano', ctl: () => [ch('k', 'Kind', [['strato', 'Stratovolcano'], ['shield', 'Shield volcano']]), play('Erupt'), sl('s', 'Strength', 0, 100, 1, x => x + '%')], vals: { k: 'strato', s: 60 }, build: volcano, rebuild: ['k'], pose: volcanoPose, say: volcanoText }],
  plates: ['earth', 'Plate borders', 'Ridges, trenches, mountains, faults', { title: 'Plate borders', ctl: () => [ch('k', 'Border', Object.entries(PLATES)), play('Let time run'), sl('q', 'Time passed', 0, 1, .01, x => Math.round(x * 40) + ' million years')], vals: { k: 'under', q: .5 }, build: plates, rebuild: ['k'], refit: ['k'], drive: { k: 'q', rate: .09, max: 1, rest: 2 }, pose: platePose, say: plateText }],
  terrain: ['earth', 'Contour lines', 'Turn a landscape into a map', { title: 'Contour lines', ctl: () => [ch('k', 'Landform', Object.entries(LAND).map(([k, l]) => [k, l[0]])), sl('i', 'Contour interval', 10, 80, 10, x => x + ' m'), sl('w', 'Water level', 0, 300, 5, x => x + ' m')], vals: { k: 'peaks', i: 30, w: 0 }, build: terrain, rebuild: ['k', 'i'], pose: terrainPose, say: terrainText }],
  watercycle: ['earth', 'Water cycle', 'From the sea to the clouds and back', { title: 'Water cycle', ctl: () => [play('Run'), ch('s', 'Show', [['all', 'Everything'], ['up', 'Evaporation'], ['wind', 'Clouds'], ['rain', 'Rain'], ['back', 'Way back']])], vals: { s: 'all' }, build: cycle, pose: cyclePose, say: cycleText }],
}
