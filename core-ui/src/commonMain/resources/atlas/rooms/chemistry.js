// Chemistry that moves: reactions, the periodic table as columns, the three states and a cell that makes current. Written for Anotelly.
import { rnd, join, at, ball, box, rod, lathe, tube } from '../geo.js'
import { V, TAU, part, sl, ch, play, fx, move, there, lay, marble, stick, shape } from '../kit.js'
import { ELEM } from './science.js'

// ---------------- reactions ----------------
const at3 = (x, y, z) => [x, y, z]
/** atoms: [element, place before, place after]; before and after: bonds as pairs of atom numbers. */
function burnHydrogen() {
  const atoms = [['H', at3(-4.4, 0, 1.6), at3(2.6, 0, 2.35)], ['H', at3(-3.65, 0, 1.6), at3(3.95, 0, 2.35)], ['H', at3(-4.4, 0, -1.6), at3(2.6, 0, -1.55)], ['H', at3(-3.65, 0, -1.6), at3(3.95, 0, -1.55)], ['O', at3(-1.95, 0, -.55), at3(3.28, 0, 1.75)], ['O', at3(-1.95, 0, .55), at3(3.28, 0, -2.15)]]
  return { atoms, before: [[0, 1], [2, 3], [4, 5, 2]], after: [[4, 0], [4, 1], [5, 2], [5, 3]] }
}
function burnMethane() {
  const c = [-3.6, 0, 0], h = [[.62, .62, .62], [-.62, -.62, .62], [-.62, .62, -.62], [.62, -.62, -.62]].map(q => [c[0] + q[0], q[1], q[2]])
  const atoms = [['C', c, [3.4, 0, 0]], ['H', h[0], [2.6, 0, 3]], ['H', h[1], [3.95, 0, 3]], ['H', h[2], [2.6, 0, -2.2]], ['H', h[3], [3.95, 0, -2.2]], ['O', [-.9, 0, 1.3], [2.2, 0, 0]], ['O', [.3, 0, 1.3], [4.6, 0, 0]], ['O', [-.9, 0, -1.3], [3.28, 0, 2.4]], ['O', [.3, 0, -1.3], [3.28, 0, -2.8]]]
  return { atoms, before: [[0, 1], [0, 2], [0, 3], [0, 4], [5, 6, 2], [7, 8, 2]], after: [[0, 5, 2], [0, 6, 2], [7, 1], [7, 2], [8, 3], [8, 4]] }
}
function haber() {
  const atoms = [['N', [-3.8, 0, 0], [2.9, 0, 1.6]], ['N', [-2.7, 0, 0], [2.9, 0, -1.6]]]
  const ends = [[2.05, .35, 1.2], [3.75, .35, 1.2], [2.9, -.75, 1.2], [2.05, .35, -2], [3.75, .35, -2], [2.9, -.75, -2]]
  const start = [[-1.2, 0, 2], [-.45, 0, 2], [-1.2, 0, 0], [-.45, 0, 0], [-1.2, 0, -2], [-.45, 0, -2]]
  start.forEach((s, i) => atoms.push(['H', s, ends[i]]))
  return { atoms, before: [[0, 1, 3], [2, 3], [4, 5], [6, 7]], after: [[0, 2], [0, 3], [0, 4], [1, 5], [1, 6], [1, 7]] }
}
function salt() {
  const atoms = [['Na', [-4, 0, 1.8], [2.4, 0, 1.3]], ['Na', [-4, 0, -1.8], [4.9, 0, -1.3]], ['Cl', [-1.2, 0, 1], [4.9, 0, 1.3]], ['Cl', [-1.2, 0, -1], [2.4, 0, -1.3]]]
  return { atoms, before: [[2, 3]], after: [], electrons: [[0, 2], [1, 3]] }
}
export const REACT = {
  hydrogen: ['Hydrogen burns', '2 H₂ + O₂ → 2 H₂O', burnHydrogen, 'Releases 572 kJ for two moles of water. The only product is water, so hydrogen is a clean fuel.'],
  methane: ['Methane burns', 'CH₄ + 2 O₂ → CO₂ + 2 H₂O', burnMethane, 'Natural gas in a cooker. Releases 890 kJ per mole of methane.'],
  ammonia: ['Ammonia is made', 'N₂ + 3 H₂ ⇌ 2 NH₃', haber, 'The Haber–Bosch process: iron catalyst, about 450 °C and 200 bar. The triple bond of nitrogen is very hard to break.'],
  salt: ['Salt is formed', '2 Na + Cl₂ → 2 NaCl', salt, 'Sodium gives one electron to chlorine. The ions then attract each other: an ionic bond.'],
}
const smooth = x => { x = Math.max(0, Math.min(1, x)); return x * x * (3 - 2 * x) }
function reaction(v) {
  const R = REACT[v.r][2](), P = [], rad = e => ELEM[e][2] * .5 + .12
  R.atoms.forEach(([e], i) => P.push(part('a' + i, `${ELEM[e][0]} atom`, ball(rad(e), 24), 'gloss', ELEM[e][1], { sys: 'atoms' })))
  for (const [list, key, name] of [[R.before, 'b', 'Old bond'], [R.after, 'n', 'New bond']]) list.forEach(([i, j, order = 1], q) => { for (let s = 0; s < order; s++) P.push(stick(`${key}${q}-${s}`, name, key === 'b' ? '#c9ced8' : '#ffd36b', order > 1 ? .055 : .09, 'bonds')) })
  R.electrons?.forEach((_, k) => P.push(marble('el' + k, 'Electron', .14, '#4c9be8', 'electrons', 14)))
  const info = { ...Object.fromEntries([...new Set(R.atoms.map(a => a[0]))].map(e => [`${ELEM[e][0]} atom`, `${ELEM[e][0]} (${e}). The same atom is there before and after: it only changes partners.`])), 'Old bond': 'A bond in the substances that react. Breaking it needs energy.', 'New bond': 'A bond in the products. Forming it gives out energy.', Electron: 'Moves from the metal to the non-metal and leaves two charged ions behind.' }
  return { parts: P, view: { az: 0, el: .12, radius: 5.4, target: [0, 0, 0] }, order: ['electrons', 'bonds', 'atoms'], info }
}
function reactionPose(set, v) {
  const R = REACT[v.r][2](), q = Math.min(1, v.p)
  // Old bonds break, atoms travel on curved ways of their own, new bonds form.
  const near = smooth(q / .3), go = smooth((q - .36) / .5), at4 = R.atoms.map(([, a, b], i) => { const lift = Math.sin(go * Math.PI) * (i % 2 ? .9 : -.9); const from = [a[0] + near * .7, a[1], a[2] * (1 - near * .18)]; return [from[0] + (b[0] - from[0]) * go, from[1] + (b[1] - from[1]) * go + lift, from[2] + (b[2] - from[2]) * go] })
  R.atoms.forEach((_, i) => move(set, 'a' + i, ...at4[i]))
  const bonds = (list, key, on) => list.forEach(([i, j, order = 1], k) => { const d = V(...at4[j]).sub(V(...at4[i])), side = V(0, 0, 1).cross(d); if (side.lengthSq() < 1e-4) side.set(1, 0, 0); side.normalize().multiplyScalar(.2); for (let s = 0; s < order; s++) { const f = s - (order - 1) / 2, a = [at4[i][0] + side.x * f, at4[i][1] + side.y * f, at4[i][2] + side.z * f], b = [at4[j][0] + side.x * f, at4[j][1] + side.y * f, at4[j][2] + side.z * f]; lay(set, `${key}${k}-${s}`, a, on ? b : a) } })
  bonds(R.before, 'b', q < .38); bonds(R.after, 'n', q > .82)
  R.electrons?.forEach(([from, to], k) => { const s = smooth((q - .18) / .22), a = V(...at4[from]).add(V(.95, 0, .2)), b = V(...at4[to]).add(V(-.75, 0, .2)); a.lerp(b, s); move(set, 'el' + k, a.x, a.y, a.z + Math.sin(s * Math.PI)) })
}
const reactionText = v => { const [, eq, make, text] = REACT[v.r], R = make(), count = {}; for (const [e] of R.atoms) count[e] = (count[e] ?? 0) + 1; return `<h2>${eq}</h2><p>${text}</p><small>On both sides: ${Object.entries(count).map(([e, n]) => `${n} ${e}`).join(', ')}. Atoms are not made or lost, only joined anew.</small>` }

// ---------------- periodic table ----------------
const SYM = 'H He Li Be B C N O F Ne Na Mg Al Si P S Cl Ar K Ca Sc Ti V Cr Mn Fe Co Ni Cu Zn Ga Ge As Se Br Kr Rb Sr Y Zr Nb Mo Tc Ru Rh Pd Ag Cd In Sn Sb Te I Xe'.split(' ')
const ENAME = 'Hydrogen Helium Lithium Beryllium Boron Carbon Nitrogen Oxygen Fluorine Neon Sodium Magnesium Aluminium Silicon Phosphorus Sulfur Chlorine Argon Potassium Calcium Scandium Titanium Vanadium Chromium Manganese Iron Cobalt Nickel Copper Zinc Gallium Germanium Arsenic Selenium Bromine Krypton Rubidium Strontium Yttrium Zirconium Niobium Molybdenum Technetium Ruthenium Rhodium Palladium Silver Cadmium Indium Tin Antimony Tellurium Iodine Xenon'.split(' ')
const nums = s => s.split(' ').map(Number)
const MASS = nums('1.008 4.003 6.94 9.012 10.81 12.011 14.007 15.999 18.998 20.18 22.99 24.305 26.982 28.085 30.974 32.06 35.45 39.95 39.098 40.078 44.956 47.867 50.942 51.996 54.938 55.845 58.933 58.693 63.546 65.38 69.723 72.63 74.922 78.971 79.904 83.798 85.468 87.62 88.906 91.224 92.906 95.95 97 101.07 102.91 106.42 107.87 112.41 114.82 118.71 121.76 127.6 126.9 131.29')
export const PROPS = {
  en: ['Electronegativity', '', nums('2.2 0 0.98 1.57 2.04 2.55 3.04 3.44 3.98 0 0.93 1.31 1.61 1.9 2.19 2.58 3.16 0 0.82 1 1.36 1.54 1.63 1.66 1.55 1.83 1.88 1.91 1.9 1.65 1.81 2.01 2.18 2.55 2.96 3 0.82 0.95 1.22 1.33 1.6 2.16 1.9 2.2 2.28 2.2 1.93 1.69 1.78 1.96 2.05 2.1 2.66 2.6'), 'How strongly an atom pulls on the electrons of a bond. It grows to the right and upwards; fluorine pulls hardest.'],
  r: ['Atomic radius', ' pm', nums('31 28 128 96 84 76 71 66 57 58 166 141 121 111 107 105 102 106 203 176 170 160 153 139 139 132 126 124 132 122 122 120 119 120 120 116 220 195 190 175 164 154 147 146 142 139 145 144 142 139 139 138 139 140'), 'Atoms grow downwards (a new shell) and shrink to the right (a stronger nucleus pulls the shells in).'],
  ie: ['First ionisation energy', ' kJ/mol', nums('1312 2372 520 900 801 1086 1402 1314 1681 2081 496 738 578 787 1012 1000 1251 1521 419 590 633 659 651 653 717 762 760 737 745 906 579 762 947 941 1140 1351 403 550 600 640 652 684 702 710 720 804 731 868 558 709 834 869 1008 1170'), 'Energy to take one electron away. High for noble gases, low for the alkali metals on the left.'],
  mp: ['Melting point', ' °C', nums('-259 -272 181 1287 2076 3550 -210 -219 -220 -249 98 650 660 1414 44 115 -102 -189 64 842 1541 1668 1910 1907 1246 1538 1495 1455 1085 420 30 938 817 221 -7 -157 39 777 1526 1855 2477 2623 2157 2334 1964 1555 962 321 157 232 631 450 114 -112'), 'Metals in the middle of the table hold their atoms together most strongly.'],
  m: ['Atomic mass', ' u', MASS, 'Rises almost steadily with the number of protons.'],
}
const col = z => z === 1 ? 0 : z === 2 ? 17 : z <= 4 ? z - 3 : z <= 10 ? z + 7 : z <= 12 ? z - 11 : z <= 18 ? z - 1 : z <= 36 ? z - 19 : z - 37
const row = z => z <= 2 ? 0 : z <= 10 ? 1 : z <= 18 ? 2 : z <= 36 ? 3 : 4
const family = z => [2, 10, 18, 36, 54].includes(z) ? ['Noble gas', '#8a7be0'] : [3, 11, 19, 37].includes(z) ? ['Alkali metal', '#e0675a'] : [4, 12, 20, 38].includes(z) ? ['Alkaline earth metal', '#e8a94a'] : [9, 17, 35, 53].includes(z) ? ['Halogen', '#4fb3a8'] : [5, 14, 32, 33, 51, 52].includes(z) ? ['Metalloid', '#a8b06a'] : [1, 6, 7, 8, 15, 16, 34].includes(z) ? ['Non-metal', '#7cc46a'] : [13, 31, 49, 50].includes(z) ? ['Metal', '#9aa9bd'] : ['Transition metal', '#5a98e0']
const height = (k, z) => { const [, , l] = PROPS[k], x = l[z - 1]; if (k === 'en' && !x) return .08; const lo = k === 'mp' ? -273 : 0, hi = Math.max(...l); return .15 + (x - lo) / (hi - lo) * 5 }
function table(v) {
  const P = [], info = {}
  SYM.forEach((s, i) => {
    const z = i + 1, [fam, c] = family(z), name = `${s} · ${ENAME[i]}`
    P.push(part('e' + z, name, at(box(.86, .86, 1), (col(z) - 8.5), (2 - row(z)), .5), 'facet', c, { sys: fam }))
    info[name] = `Element ${z}, ${fam.toLowerCase()}. Mass ${MASS[i]} u. ` + Object.entries(PROPS).filter(([k]) => k !== 'm').map(([k, [n, u, l]]) => `${n} ${k === 'en' && !l[i] ? 'none' : l[i] + u}`).join(', ') + '.'
  })
  return { parts: P, view: { az: -.12, el: .85, radius: 8.6, target: [0, 0, .8] }, info, order: ['Noble gas', 'Halogen', 'Non-metal', 'Metalloid', 'Metal', 'Transition metal', 'Alkaline earth metal', 'Alkali metal'] }
}
const tablePose = (set, v) => SYM.forEach((_, i) => { const h = height(v.by, i + 1); shape(set, 'e' + (i + 1), (x, y, z) => [x, y, z > .5 ? h : 0]) })
const tableText = v => { const [n, u, l, t] = PROPS[v.by], best = l.indexOf(Math.max(...l)); return `<p><b>${n}</b><br>${t}</p><p>Highest here: <b>${ENAME[best]}</b> (${l[best]}${u})</p><small>The height of a column is the value; the colour is the family. Tap a column for all values. Elements 1 to 54.</small>` }

// ---------------- solid, liquid, gas ----------------
export const MATTER = { water: ['Water', 0, 100, '#4a9be0', -100, 250], oxygen: ['Oxygen', -219, -183, '#e0663f', -250, -100], iron: ['Iron', 1538, 2862, '#b9b2a8', 500, 3500] }
const N = 4, COUNT = N * N * N, HALF = 3
export const stateOf = v => { const [, mp, bp] = MATTER[v.m]; return v.T < mp ? 0 : v.T < bp ? 1 : 2 }
function matter(v) {
  const P = [], c = MATTER[v.m][3], E = []
  for (let i = 0; i < COUNT; i++) P.push(marble('m' + i, 'Particle', .33, c, 'particles', 14))
  for (const a of [-HALF, HALF]) for (const b of [-HALF, HALF]) E.push(at(box(2 * HALF, .06, .06), 0, a, b), at(box(.06, 2 * HALF, .06), a, 0, b), at(box(.06, .06, 2 * HALF), a, b, 0))
  P.push(part('cont', 'Container', join(E), 'plain', '#9aa3b2', { sys: 'container', open: true }))
  return { parts: P, view: { az: .5, el: .22, radius: 4.6, target: [0, 0, 0] }, info: { Particle: 'An atom or molecule. It never stands still: the warmer, the faster it moves.', Container: 'Holds the sample. In a gas the particles hit the walls; that is pressure.' } }
}
const fold = (x, h) => { const p = 4 * h, q = (((x + h) % p) + p) % p; return (q < 2 * h ? q : p - q) - h }
function matterPose(set, v, t) {
  const s = stateOf(v), [, mp, bp, , lo] = MATTER[v.m], R = rnd(5), heat = Math.max(0, (v.T - lo) / (bp - lo))
  for (let i = 0; i < COUNT; i++) {
    const g = [i % N, (i / N | 0) % N, i / (N * N) | 0], a = R() * TAU, b = R() * TAU, c = R() * TAU, u = [R() * 2 - 1, R() * 2 - 1, R() * 2 - 1]
    let p
    if (s === 0) { const k = .03 + .12 * Math.max(0, (v.T - lo) / (mp - lo)); p = [(g[0] - 1.5) * .72 + k * Math.sin(t * 9 + a), (g[1] - 1.5) * .72 + k * Math.sin(t * 10 + b), -HALF + .4 + g[2] * .72 + k * Math.sin(t * 11 + c)] }
    else if (s === 1) { const k = .35 + .3 * (v.T - mp) / (bp - mp); p = [(g[0] - 1.5) * 1.35 + k * Math.sin(t * 1.7 + a) + .2 * Math.sin(t * 4 + b), (g[1] - 1.5) * 1.35 + k * Math.sin(t * 1.4 + b) + .2 * Math.sin(t * 5 + c), -HALF + .4 + g[2] * .62 + .5 * k * Math.sin(t * 2 + c)] }
    else { const k = 1.4 + 2.2 * Math.min(2, heat - 1); p = u.map((x, d) => fold(x * (HALF - .4) + Math.sin([a, b, c][d]) * t * k * 2, HALF - .35)) }
    move(set, 'm' + i, ...p)
  }
}
const matterText = v => { const [n, mp, bp] = MATTER[v.m], s = stateOf(v); return `<h2>${s === 0 ? 'Solid' : s === 1 ? 'Liquid' : 'Gas'}</h2><p>${['The particles sit in fixed places and only shake. The solid keeps its shape and volume.', 'The particles stay close but slide past each other. A liquid keeps its volume and takes the shape of its vessel.', 'The particles fly freely and fill the whole container. A gas can be pressed together.'][s]}</p><small>${n} melts at ${mp} °C and boils at ${bp} °C (at normal pressure).</small>` }

// ---------------- the Daniell cell ----------------
const WIRE = [[-3, 0, 1.6], [-3, 0, 3.6], [-.8, 0, 3.6], [.8, 0, 3.6], [3, 0, 3.6], [3, 0, 1.6]]
const BRIDGE = [[-1.9, 0, -.6], [-1.9, 0, 1.9], [0, 0, 2.3], [1.9, 0, 1.9], [1.9, 0, -.6]]
function along(pts, u) { const L = pts.slice(1).map((p, i) => Math.hypot(p[0] - pts[i][0], p[1] - pts[i][1], p[2] - pts[i][2])), all = L.reduce((a, b) => a + b, 0); let d = (((u % 1) + 1) % 1) * all; for (let i = 0; i < L.length; i++) { if (d <= L[i] || i === L.length - 1) { const k = d / L[i]; return pts[i].map((x, q) => x + (pts[i + 1][q] - x) * k) } d -= L[i] } }
export const volts = v => 1.10 - .0592 / 2 * Math.log10(v.zn / v.cu)
function cell(v) {
  const beaker = x => at(lathe([[1.75, -2.4], [1.9, -2.4], [1.9, 1], [1.75, 1], [1.75, -2.25], [.01, -2.25], [.01, -2.4]], 48), x, 0, 0), liquid = x => at(rod(1.72, 2.6, 40), x, 0, -.92)
  const P = [part('bzn', 'Beaker', join(beaker(-2.7), beaker(2.7)), 'glass', '#bfe0ff', { sys: 'glass', alpha: .28, open: true }),
    part('lzn', 'Zinc sulfate solution', liquid(-2.7), 'glass', '#c9d4e8', { sys: 'solutions', alpha: .3 }), part('lcu', 'Copper sulfate solution', liquid(2.7), 'glass', '#2f8fe0', { sys: 'solutions', alpha: .42 }),
    part('zn', 'Zinc electrode (anode, −)', at(box(.45, 1.1, 3.6), -3, 0, -.2), 'metal', '#a9b4c4', { sys: 'metal' }), part('cu', 'Copper electrode (cathode, +)', at(box(.45, 1.1, 3.6), 3, 0, -.2), 'metal', '#cf7a45', { sys: 'metal' }),
    part('wire', 'Wire', tube(WIRE.map(p => V(...p)), .07, 8, 80), 'metal', '#c9a15a', { sys: 'circuit' }), part('meter', 'Voltmeter', at(box(1.7, .5, 1.1), 0, 0, 3.6), 'facet', '#2e3947', { sys: 'circuit' }),
    stick('needle', 'Needle of the meter', '#ffd36b', .05, 'circuit'), part('bridge', 'Salt bridge', tube(BRIDGE.map(p => V(...p)), .28, 14, 60), 'glass', '#f0e3b8', { sys: 'circuit', alpha: .5 })]
  for (let i = 0; i < 10; i++) P.push(marble('e' + i, 'Electron', .13, '#4c9be8', 'electrons', 10))
  for (let i = 0; i < 6; i++) P.push(marble('z' + i, 'Zinc ion Zn²⁺', .2, '#c3ccda', 'ions', 12), marble('c' + i, 'Copper ion Cu²⁺', .2, '#e8894a', 'ions', 12))
  for (let i = 0; i < 4; i++) P.push(marble('k' + i, 'Potassium ion K⁺', .13, '#b08ae8', 'ions', 10), marble('n' + i, 'Nitrate ion NO₃⁻', .13, '#7cc46a', 'ions', 10))
  const info = { Beaker: 'Each half of the cell has its own.', 'Needle of the meter': 'Its swing shows the voltage.', 'Zinc electrode (anode, −)': 'Zinc atoms give up two electrons and go into the solution: oxidation. The rod slowly gets thinner.', 'Copper electrode (cathode, +)': 'Copper ions take two electrons and settle as metal: reduction. The rod slowly grows.', 'Salt bridge': 'Lets ions move between the beakers so that neither becomes charged. Without it the current stops.', Voltmeter: 'Shows the voltage of the cell.', Wire: 'Electrons travel through it from zinc to copper. The current is drawn the other way round.', Electron: 'Carries the current in the wire.', 'Zinc sulfate solution': 'Holds the zinc ions.', 'Copper sulfate solution': 'Blue because of the copper ions.', 'Zinc ion Zn²⁺': 'A zinc atom that has left two electrons on the rod.', 'Copper ion Cu²⁺': 'Waits for two electrons to become copper metal.', 'Potassium ion K⁺': 'Moves from the bridge towards the copper side.', 'Nitrate ion NO₃⁻': 'Moves from the bridge towards the zinc side.' }
  return { parts: P, view: { az: .12, el: .16, radius: 5.6, target: [0, 0, .5] }, info, order: ['glass', 'solutions', 'circuit', 'metal'] }
}
function cellPose(set, v, t) {
  const on = !!v.on, u = on ? t * .12 : 0, R = rnd(9)
  for (let i = 0; i < 10; i++) { move(set, 'e' + i, ...along(WIRE, i / 10 + u)); there(set, 'e' + i, on) }
  for (let i = 0; i < 6; i++) {
    const a = (i / 6 + u * 1.3) % 1, y = (R() - .5) * 1.8, z = -1.9 + R() * 1.6
    move(set, 'z' + i, -2.75 + 1.4 * a, y * a, z); move(set, 'c' + i, 1.3 + 1.35 * a, y * (1 - a), z)
  }
  for (let i = 0; i < 4; i++) { const a = (i / 4 + u) % 1; move(set, 'k' + i, ...along(BRIDGE, .5 + a * .5)); move(set, 'n' + i, ...along(BRIDGE, .5 - a * .5)) }
  const q = on ? (volts(v) - 1) / .2 * 1.1 - .55 : -1.1; lay(set, 'needle', [0, -.3, 3.25], [Math.sin(q) * .75, -.3, 3.25 + Math.cos(q) * .75])
}
const cellText = v => `<h2>${v.on ? fx(volts(v)) + ' V' : 'Circuit open: no current'}</h2><p>Zn → Zn²⁺ + 2 e⁻<br>Cu²⁺ + 2 e⁻ → Cu</p><small>E = 1.10 V − (0.0592 / 2) · log([Zn²⁺] / [Cu²⁺]) at 25 °C. More copper ions or fewer zinc ions raise the voltage.</small>`

export const SIMS = {
  reaction: ['chemistry', 'Reactions', 'Watch bonds break and form, atom by atom', { title: 'Reactions', ctl: () => [ch('r', 'Reaction', Object.entries(REACT).map(([k, r]) => [k, r[0]])), play(), sl('p', 'Progress', 0, 1, .01, x => Math.round(x * 100) + '%')], vals: { r: 'hydrogen', p: 0 }, build: reaction, rebuild: ['r'], drive: { k: 'p', rate: .18, max: 1, rest: 1.5 }, pose: reactionPose, say: reactionText }],
  periodic: ['chemistry', 'Periodic table', 'Trends you can see as heights', { title: 'Periodic table', ctl: () => [ch('by', 'Height shows', Object.entries(PROPS).map(([k, p]) => [k, p[0]]))], vals: { by: 'en' }, build: table, pose: tablePose, say: tableText }],
  states: ['chemistry', 'Solid, liquid, gas', 'Heat it and see the particles', { title: 'Solid, liquid, gas', ctl: v => [ch('m', 'Substance', Object.entries(MATTER).map(([k, m]) => [k, m[0]])), sl('T', 'Temperature', MATTER[v.m][4], MATTER[v.m][5], 1, x => x + ' °C'), play('Move')], vals: { m: 'water', T: 20 }, build: matter, rebuild: ['m'], fit: (v, k) => { if (k === 'm') v.T = v.m === 'water' ? 20 : v.m === 'oxygen' ? -200 : 1700 }, pose: matterPose, say: matterText }],
  galvanic: ['chemistry', 'Electric cell', 'Zinc, copper and the current between', { title: 'Daniell cell', ctl: () => [ch('on', 'Switch', [[1, 'Closed'], [0, 'Open']]), play('Run'), sl('cu', 'Copper ions', .01, 2, .01, x => (+x).toFixed(2) + ' mol/l'), sl('zn', 'Zinc ions', .01, 2, .01, x => (+x).toFixed(2) + ' mol/l')], vals: { on: 1, cu: 1, zn: 1 }, build: cell, pose: cellPose, say: cellText }],
}
