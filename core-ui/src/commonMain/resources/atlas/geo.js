// Building blocks for the models made by hand: every body is closed, so it can be cut like the real ones.
import * as THREE from './lib/three.module.js'
export const V = (x, y, z) => new THREE.Vector3(x, y, z), TAU = Math.PI * 2
export const rnd = seed => () => (seed = Math.imul(seed ^ seed >>> 15, 1 | seed), seed = seed + Math.imul(seed ^ seed >>> 7, 61 | seed) ^ seed, ((seed ^ seed >>> 14) >>> 0) / 4294967296)
/** A mesh as plain numbers; corners in the same place become one. */
export function mesh(P, I) { const m = new Map(), p = [], t = new Uint32Array(P.length / 3); for (let i = 0; i < t.length; i++) { const k = `${Math.round(P[3 * i] * 1e4)},${Math.round(P[3 * i + 1] * 1e4)},${Math.round(P[3 * i + 2] * 1e4)}`; let j = m.get(k); if (j === undefined) { j = p.length / 3; m.set(k, j); p.push(P[3 * i], P[3 * i + 1], P[3 * i + 2]) } t[i] = j } const q = []; for (let i = 0; i < I.length; i += 3) { const a = t[I[i]], b = t[I[i + 1]], c = t[I[i + 2]]; if (a !== b && b !== c && c !== a) q.push(a, b, c) } return { pos: p, idx: q } }
export const from = g => { const i = g.index ? g.index.array : [...Array(g.attributes.position.count).keys()]; return mesh(g.attributes.position.array, i) }
export const join = (...l) => { const pos = [], idx = []; for (const m of l.flat()) { const o = pos.length / 3; for (const v of m.pos) pos.push(v); for (const i of m.idx) idx.push(i + o) } return { pos, idx } }
export const inside = m => ({ pos: m.pos, idx: m.idx.map((_, i, a) => a[i - i % 3 + [0, 2, 1][i % 3]]) })
export const map = (m, f) => { const pos = new Array(m.pos.length); for (let i = 0; i < pos.length; i += 3) { const v = f(V(m.pos[i], m.pos[i + 1], m.pos[i + 2])); pos[i] = v.x; pos[i + 1] = v.y; pos[i + 2] = v.z } return { pos, idx: m.idx } }
export const at = (m, x, y, z, k = 1) => map(m, v => v.multiplyScalar(k).add(V(x, y, z)))
export const turn = (m, axis, a) => { const n = axis.clone().normalize(); return map(m, v => v.applyAxisAngle(n, a)) }
/** Lays a body built along z along [d]. */
export const along = (m, d) => { const q = new THREE.Quaternion().setFromUnitVectors(V(0, 0, 1), d.clone().normalize()); return map(m, v => v.applyQuaternion(q)) }
export const ball = (r = 1, n = 24) => from(new THREE.SphereGeometry(r, n, Math.round(n * .6)))
export const seed = (r = 1, d = 1) => from(new THREE.IcosahedronGeometry(r, d))
export const box = (x, y, z) => from(new THREE.BoxGeometry(x, y, z))
export const rod = (r, h, n = 16, r2 = r) => map(from(new THREE.CylinderGeometry(r2, r, h, n)), v => V(v.x, -v.z, v.y))
export const cap = (r, h, n = 18) => map(from(new THREE.CapsuleGeometry(r, h, 8, n)), v => V(v.x, -v.z, v.y))
export const ring = (R, r, n = 48, k = 12) => from(new THREE.TorusGeometry(R, r, k, n))
/** A skin of its own thickness: outside and inside surface. */
export const shell = (m, f) => join(m, inside(map(m, f)))
/** Turns a closed outline [[radius, height] ...] round the z axis. */
export function lathe(o, n = 48) { const pos = [], idx = [], k = o.length; for (let i = 0; i < n; i++) for (const [r, h] of o) pos.push(r * Math.cos(i / n * TAU), r * Math.sin(i / n * TAU), h); for (let i = 0; i < n; i++) for (let j = 0; j < k; j++) { const a = i * k + j, b = i * k + (j + 1) % k, c = (i + 1) % n * k + j, d = (i + 1) % n * k + (j + 1) % k; idx.push(a, c, b, b, c, d) } return fix(mesh(pos, idx)) }
/** Makes the outside the outside. */
export function fix(m) { let v = 0; const p = m.pos; for (let i = 0; i < m.idx.length; i += 3) { const [a, b, c] = [m.idx[i] * 3, m.idx[i + 1] * 3, m.idx[i + 2] * 3]; v += p[a] * (p[b + 1] * p[c + 2] - p[b + 2] * p[c + 1]) - p[a + 1] * (p[b] * p[c + 2] - p[b + 2] * p[c]) + p[a + 2] * (p[b] * p[c + 1] - p[b + 1] * p[c]) } return v < 0 ? inside(m) : m }
/** A tube along points; [r] a number or a function of the way (0 to 1). */
export function tube(pts, r = .1, n = 10, steps, closed = false) {
  const c = new THREE.CatmullRomCurve3(pts, closed, 'centripetal'), s = steps ?? Math.max(8, pts.length * 5), R = typeof r === 'function' ? r : () => r, F = c.computeFrenetFrames(s, closed), pos = [], idx = []
  for (let i = 0; i <= s; i++) { const p = c.getPointAt(i / s), q = R(i / s); for (let j = 0; j < n; j++) { const a = j / n * TAU, N = F.normals[i], B = F.binormals[i]; pos.push(p.x + q * (Math.cos(a) * N.x + Math.sin(a) * B.x), p.y + q * (Math.cos(a) * N.y + Math.sin(a) * B.y), p.z + q * (Math.cos(a) * N.z + Math.sin(a) * B.z)) } }
  for (let i = 0; i < s; i++) for (let j = 0; j < n; j++) { const a = i * n + j, b = i * n + (j + 1) % n; idx.push(a, b, a + n, b, b + n, a + n) }
  if (!closed) for (const [e, k] of [[0, 0], [1, s]]) { const o = pos.length / 3, p = c.getPointAt(e); pos.push(p.x, p.y, p.z); for (let j = 0; j < n; j++) { const a = k * n + j, b = k * n + (j + 1) % n; e ? idx.push(a, b, o) : idx.push(b, a, o) } }
  return fix(closed ? mesh(pos, idx) : { pos, idx })
}
/** The surface where f = 0, solid where f > 0: soft, grown shapes. Cubes are cut into six tetrahedra, so no tables are needed. */
export function blob(f, lo, hi, n = 40) {
  // a hair off, so that a flat wall never lies exactly on the grid
  lo = lo.map((v, i) => v - (hi[i] - v) * .00137 * (i + 1)); hi = hi.map((v, i) => v + (v - lo[i]) * .00191 * (i + 1))
  const [ax, ay, az] = lo, dx = (hi[0] - ax) / n, dy = (hi[1] - ay) / n, dz = (hi[2] - az) / n, N = n + 1, S = new Float32Array(N * N * N); for (let k = 0, i = 0; k < N; k++) for (let j = 0; j < N; j++) for (let l = 0; l < N; l++, i++) S[i] = (l === 0 || j === 0 || k === 0 || l === n || j === n || k === n) ? -1e-3 - Math.abs(Math.min(0, f(ax + l * dx, ay + j * dy, az + k * dz))) : f(ax + l * dx, ay + j * dy, az + k * dz) || 1e-9
  const E = new Map(), pos = [], idx = [], cut = (a, b) => { const k = a < b ? a * 1e7 + b : b * 1e7 + a; let v = E.get(k); if (v === undefined) { const t = S[a] / (S[a] - S[b]), P = i => [i % N, (i / N | 0) % N, i / (N * N) | 0], p = P(a), q = P(b); v = pos.length / 3; pos.push(ax + dx * (p[0] + (q[0] - p[0]) * t), ay + dy * (p[1] + (q[1] - p[1]) * t), az + dz * (p[2] + (q[2] - p[2]) * t)); E.set(k, v) } return v }
  const T = [[0, 5, 1, 6], [0, 1, 2, 6], [0, 2, 3, 6], [0, 3, 7, 6], [0, 7, 4, 6], [0, 4, 5, 6]]
  for (let k = 0; k < n; k++) for (let j = 0; j < n; j++) for (let l = 0; l < n; l++) { const o = l + j * N + k * N * N, C = [o, o + 1, o + 1 + N, o + N, o + N * N, o + 1 + N * N, o + 1 + N + N * N, o + N + N * N]; let c = 0; for (const i of C) if (S[i] > 0) c++; if (c === 0 || c === 8) continue
    for (const t of T) { const v = t.map(i => C[i]), a = v.filter(i => S[i] > 0), b = v.filter(i => S[i] <= 0); if (!a.length || !b.length) continue; const tri = (x, y, z, inn) => { const p = i => V(pos[3 * i], pos[3 * i + 1], pos[3 * i + 2]), q = V(ax + dx * (inn % N), ay + dy * ((inn / N | 0) % N), az + dz * (inn / (N * N) | 0)), u = p(x), w = p(y).sub(u).cross(p(z).sub(u)); w.dot(q.sub(u)) > 0 ? idx.push(x, z, y) : idx.push(x, y, z) }; if (a.length === 1) tri(cut(a[0], b[0]), cut(a[0], b[1]), cut(a[0], b[2]), a[0]); else if (b.length === 1) tri(cut(b[0], a[0]), cut(b[0], a[1]), cut(b[0], a[2]), a[0]); else { const q = [cut(a[0], b[0]), cut(a[0], b[1]), cut(a[1], b[1]), cut(a[1], b[0])]; tri(q[0], q[1], q[2], a[0]); tri(q[0], q[2], q[3], a[0]) } } }
  return { pos, idx }
}
/** A wavy line inside a box or ball, for threads. */
export function wander(R, start, n, step, keep, turnBy = 1.1) { const p = [start.clone()], d = V(R() - .5, R() - .5, R() - .5).normalize(); while (p.length < n) { d.add(V(R() - .5, R() - .5, R() - .5).multiplyScalar(turnBy)).normalize(); const q = p.at(-1).clone().addScaledVector(d, step); if (!keep(q)) { d.addScaledVector(q.normalize(), -1.2).normalize(); p.push(p.at(-1).clone().addScaledVector(d, step * .5)); continue } p.push(q) } return p }
/** Even points on a ball. */
export const spread = (n, r = 1) => Array.from({ length: n }, (_, i) => { const h = 1 - 2 * (i + .5) / n, a = Math.PI * (1 + 5 ** .5) * i, s = Math.sqrt(1 - h * h); return V(r * s * Math.cos(a), r * s * Math.sin(a), r * h) })
/** A part for a PartSet. */
export const part = (id, name, m, kind, color, more = {}) => ({ id, name, kind, color, sys: more.sys ?? id, pos: Float32Array.from(m.pos), idx: Uint32Array.from(m.idx), ...more })
export { THREE }
