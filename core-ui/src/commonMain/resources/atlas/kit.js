// What the moving models share: controls, and ways to place, stretch and turn parts while they run. Written for Anotelly.
import { V, TAU, THREE, join, at, rod, ball, box, mesh, fix, part } from './geo.js'

/** A slider, a choice and a play button, as the lab sheet understands them. */
export const sl = (k, n, a, z, s = 1, f) => ({ k, n, a, z, s, f })
export const ch = (k, n, o) => ({ k, n, o: o.map(q => Array.isArray(q) ? q : [q, q]) })
export const play = (n = 'Play') => ({ k: 'play', n, b: 1 })
export const deg = d => d * Math.PI / 180
export const fx = (x, d = 2) => (Math.abs(x) < 5e-3 ? 0 : x).toFixed(d)

const get = (set, id) => set.byId.get(id)
/** Puts the middle of a part at a place. For parts that are not reshaped. */
export function move(set, id, x, y, z) { const i = get(set, id), p = set.parts[i]; p.move.set(x - p.mid.x, y - p.mid.y, z - p.mid.z); set.refresh(i) }
/** Shifts a part from where it was built. */
export function shift(set, id, x, y = 0, z = 0) { const i = get(set, id); set.parts[i].move.set(x, y, z); set.refresh(i) }
/** There or not there, without touching what the student has hidden. */
export function there(set, id, on) { const i = get(set, id), k = on ? 1 : 0; if (set.parts[i].scale !== k) { set.parts[i].scale = k; set.refresh(i) } }
export function size(set, id, k) { const i = get(set, id); set.parts[i].scale = k; set.refresh(i) }
export function tint(set, id, color) { const i = get(set, id); set.parts[i].color.set(color); set.refresh(i) }
/** Moves every corner of a part: [f](x, y, z as built, number of the corner) returns the new place. */
export function shape(set, id, f) { const i = get(set, id), P = set.parts[i].pos; set.warp(i, (k, o) => { const q = f(P[3 * k], P[3 * k + 1], P[3 * k + 2], k); o[0] = q[0]; o[1] = q[1]; o[2] = q[2] }) }
/** Turns a part round an axis through [c], from where it was built. */
export function spin(set, id, c, axis, a, d = [0, 0, 0]) { const q = new THREE.Quaternion().setFromAxisAngle(V(...axis).normalize(), a), v = V(0, 0, 0); shape(set, id, (x, y, z) => { v.set(x - c[0], y - c[1], z - c[2]).applyQuaternion(q); return [v.x + c[0] + d[0], v.y + c[1] + d[1], v.z + c[2] + d[2]] }) }

/** A rod from 0 to 1 along z, to be laid between two points with [lay]. */
export const unit = (r = .06, n = 8) => at(rod(r, 1, n), 0, 0, .5)
/** An arrow from 0 to 1 along z. */
export const dart = (r = .06, head = .25) => join(at(rod(r, 1 - head, 10), 0, 0, (1 - head) / 2), at(rod(r * 2.8, head, 14, .001), 0, 0, 1 - head / 2))
/** Lays a part built from 0 to 1 along z from [a] to [b]; nothing shows when they are the same place. */
export function lay(set, id, a, b) {
  const d = V(b[0] - a[0], b[1] - a[1], b[2] - a[2]), L = d.length(), n = d.clone().normalize(), u = (Math.abs(n.z) < .9 ? V(0, 0, 1) : V(1, 0, 0)).cross(n).normalize(), v = n.clone().cross(u), k = L < 1e-4 ? 0 : 1
  shape(set, id, (x, y, z) => [a[0] + (u.x * x + v.x * y) * k + d.x * z, a[1] + (u.y * x + v.y * y) * k + d.y * z, a[2] + (u.z * x + v.z * y) * k + d.z * z])
}
export const stick = (id, name, color, r, sys = 'lines', more = {}) => part(id, name, unit(r), 'gloss', color, { sys, ...more })
export const arrow = (id, name, color, r, sys = 'arrows', more = {}) => part(id, name, dart(r), 'gloss', color, { sys, ...more })
export const marble = (id, name, r, color, sys = 'balls', n = 18, more = {}) => part(id, name, ball(r, n), 'gloss', color, { sys, ...more })

/** A block: a flat outline in x and z, given a depth along y. Its corners can be moved later with [reslab]. */
export function slab(outline, y0, y1) {
  const n = outline.length, pos = [], idx = [], pts = outline.map(([x, z]) => new THREE.Vector2(x, z)), back = THREE.ShapeUtils.area(pts) < 0, tri = THREE.ShapeUtils.triangulateShape(pts, [])
  for (const y of [y0, y1]) for (const [x, z] of outline) pos.push(x, y, z)
  for (const [a, b, c] of tri) { idx.push(a, b, c, n + a, n + c, n + b) }
  for (let i = 0; i < n; i++) { const j = (i + 1) % n; idx.push(i, n + i, j, j, n + i, n + j) }
  const m = { pos, idx }
  // All faces must look outwards: the side walls follow the direction the outline runs in.
  if (back) for (let i = tri.length * 6; i < idx.length; i += 3) [idx[i + 1], idx[i + 2]] = [idx[i + 2], idx[i + 1]]
  return outward(m)
}
/** Turns each face pair round until the body has its outside outside. */
function outward(m) { return fix(m) }
/** New outline for a block made by [slab] with the same number of corners. */
export function reslab(set, id, outline, y0, y1) { const n = outline.length; shape(set, id, (x, y, z, k) => { const [a, b] = outline[k % n]; return [a, k < n ? y0 : y1, b] }) }

/** A surface z = f(x, y) over a square, as a body with a floor at [floor] or, without one, as a thin sheet. Closed, so it can be cut. */
export function field(f, half, n, floor, thick = .08) {
  const m = n + 1, pos = [], idx = [], at2 = (i, j, k) => k * m * m + j * m + i
  for (let k = 0; k < 2; k++) for (let j = 0; j < m; j++) for (let i = 0; i < m; i++) { const x = -half + 2 * half * i / n, y = -half + 2 * half * j / n; pos.push(x, y, k ? f(x, y) : floor ?? f(x, y) - thick) }
  for (let j = 0; j < n; j++) for (let i = 0; i < n; i++) { const a = at2(i, j, 1), b = at2(i + 1, j, 1), c = at2(i + 1, j + 1, 1), d = at2(i, j + 1, 1); idx.push(a, b, c, a, c, d); idx.push(at2(i, j, 0), at2(i + 1, j + 1, 0), at2(i + 1, j, 0), at2(i, j, 0), at2(i, j + 1, 0), at2(i + 1, j + 1, 0)) }
  const edge = [...Array(n).keys()].map(i => [i, 0]).concat([...Array(n).keys()].map(j => [n, j]), [...Array(n).keys()].map(i => [n - i, n]), [...Array(n).keys()].map(j => [0, n - j]))
  edge.forEach(([i, j], q) => { const [u, w] = edge[(q + 1) % edge.length], a = at2(i, j, 0), b = at2(u, w, 0), c = at2(u, w, 1), d = at2(i, j, 1); idx.push(a, b, c, a, c, d) })
  return { pos, idx }
}
/** A block with soft corners is not needed: a plain one, placed. */
export const brick = (x, y, z, w, d, h) => at(box(w, d, h), x, y, z)
export const balls = (list, r, n = 10) => join(list.map(([x, y, z]) => at(ball(r, n), x, y, z)))
export { V, TAU, THREE, mesh, part }
