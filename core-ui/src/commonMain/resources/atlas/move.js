// What moves in the body: valves that open and close, joints that bend with everything on them. Written for Anotelly.
import { THREE } from './scene.js'
const V3 = (x, y, z) => new THREE.Vector3(x, y, z), step = (a, b, x) => { x = Math.max(0, Math.min(1, (x - a) / (b - a))); return x * x * (3 - 2 * x) }

/**
 * A heart valve. The model shows it half open; [n] is the way the blood flows, [leaves] its number of cusps. Returns a function of
 * -1 (shut: the edges meet along the seams between the corners) over 0 (as in the model) to 1 (open: the cusps lie at the wall).
 */
export function valve(set, i, n, leaves) {
  const p = set.parts[i], P = p.pos, N = P.length / 3, B = 90, u = (Math.abs(n.x) < .8 ? V3(1, 0, 0) : V3(0, 1, 0)).cross(n).normalize(), v = n.clone().cross(u), a = new Float32Array(N), b = new Float32Array(N)
  for (let k = 0; k < N; k++) { const x = P[3 * k], y = P[3 * k + 1], z = P[3 * k + 2]; a[k] = x * u.x + y * u.y + z * u.z; b[k] = x * v.x + y * v.y + z * v.z }
  let ca = 0, cb = 0, inner, outer; for (let k = 0; k < N; k++) { ca += a[k] / N; cb += b[k] / N }
  const smooth = (r, w) => r.map((_, k) => { let s = 0, m = 0; for (let d = -w; d <= w; d++) { const q = w + 1 - Math.abs(d); s += q * r[(k + d + B) % B]; m += q } return s / m })
  // The edge of the opening and the wall, by direction; the middle of the opening is found in a few rounds.
  for (let round = 0; round < 5; round++) {
    inner = new Array(B).fill(Infinity); outer = new Array(B).fill(0); for (let k = 0; k < N; k++) { const x = a[k] - ca, y = b[k] - cb, r = Math.hypot(x, y), w = (Math.floor(Math.atan2(y, x) / (2 * Math.PI) * B) + B) % B; inner[w] = Math.min(inner[w], r); outer[w] = Math.max(outer[w], r) }
    for (let k = 0; k < B; k++) if (!isFinite(inner[k])) { let d = 1; while (d < B && !isFinite(inner[(k + d) % B])) d++; inner[k] = inner[(k + d) % B]; outer[k] = outer[(k + d) % B] }
    let A = 0, sx = 0, sy = 0; const pt = k => { const w = (k + .5) / B * 2 * Math.PI, r = inner[k % B]; return [r * Math.cos(w), r * Math.sin(w)] }; for (let k = 0; k < B; k++) { const [x0, y0] = pt(k), [x1, y1] = pt(k + 1), c = x0 * y1 - x1 * y0; A += c; sx += (x0 + x1) * c; sy += (y0 + y1) * c } if (round < 4 && Math.abs(A) > 1e-6) { ca += sx / (3 * A); cb += sy / (3 * A) }
  }
  inner = smooth(inner, 1); outer = smooth(outer, 4)
  // The corners where two cusps meet: the farthest points of the opening, well apart.
  const wide = smooth(inner, 3), order = wide.map((r, k) => [r, k]).sort((x, y) => y[0] - x[0]), corner = [], gap = B / leaves * .55; for (const [, k] of order) if (corner.length < leaves && corner.every(c => Math.min((k - c + B) % B, (c - k + B) % B) >= gap)) corner.push(k); corner.sort((x, y) => x - y)
  const at = (r, f) => { const k = Math.floor(f), t = f - k; return r[(k + B) % B] * (1 - t) + r[(k + 1) % B] * t }, da = new Float32Array(N), db = new Float32Array(N), oa = new Float32Array(N), ob = new Float32Array(N)
  for (let k = 0; k < N; k++) {
    const x = a[k] - ca, y = b[k] - cb, r = Math.hypot(x, y), f = ((Math.atan2(y, x) / (2 * Math.PI) * B - .5) % B + B) % B, r0 = at(inner, f), R = Math.max(at(outer, f), r0 * 1.02), w = Math.max(0, Math.min(1, (R - r) / (R - r0))), cx = r ? x / r : 0, cy = r ? y / r : 0
    let j = corner.length - 1; for (let c = 0; c < corner.length; c++) if (f >= corner[c]) j = c; if (f < corner[0]) j = corner.length - 1; const c0 = corner[j], c1 = corner[(j + 1) % corner.length], s = ((f - c0 + B) % B) / (((c1 - c0 + B) % B) || B)
    // Along a cusp's edge from one corner to the next: in along one seam to the middle and out along the other.
    const c = s < .5 ? c0 : c1, l = Math.abs(1 - 2 * s) * at(inner, c), g = (c + .5) / B * 2 * Math.PI, e = Math.pow(Math.min(1, w * 1.12), 1.25); da[k] = (Math.cos(g) * l - cx * r0) * e; db[k] = (Math.sin(g) * l - cy * r0) * e; const o = Math.max(0, R * .84 - r0) * w; oa[k] = cx * o; ob[k] = cy * o
  }
  let last = 0; return q => { if (Math.abs(q - last) < .004) return; last = q; const A = q < 0 ? da : oa, C = q < 0 ? db : ob, m = Math.abs(q); set.warp(i, (k, o) => { const x = A[k] * m, y = C[k] * m; o[0] = P[3 * k] + u.x * x + v.x * y; o[1] = P[3 * k + 1] + u.y * x + v.y * y; o[2] = P[3 * k + 2] + u.z * x + v.z * y }) }
}

const rows = (P, f) => { const o = []; for (let k = 0; k < P.length; k += 3) if (f(P[k + 2])) o.push(V3(P[k], P[k + 1], P[k + 2])); return o }, mean = l => l.reduce((s, q) => s.add(q), V3(0, 0, 0)).divideScalar(l.length || 1)
const low = (P, h) => { let m = Infinity; for (let k = 2; k < P.length; k += 3) m = Math.min(m, P[k]); return rows(P, z => z < m + h) }, high = (P, h) => { let m = -Infinity; for (let k = 2; k < P.length; k += 3) m = Math.max(m, P[k]); return rows(P, z => z > m - h) }
/** The level direction in which a cloud of points is widest: the line through both sides of a joint. */
function across(l) { const c = mean(l); let xx = 0, xy = 0, yy = 0; for (const q of l) { const x = q.x - c.x, y = q.y - c.y; xx += x * x; xy += x * y; yy += y * y } const w = .5 * Math.atan2(2 * xy, xx - yy); return V3(Math.cos(w), Math.sin(w), 0) }

/**
 * The joints of a left arm or leg (parts of the body model). Each: a middle, an axis, and for every corner of every part how much it
 * goes along: bones wholly or not at all, soft parts gradually across the joint. The joint farthest from the trunk comes first.
 */
export function limb(set, leg) {
  const f = n => set.parts.find(p => new RegExp(n, 'i').test(p.name)), stiff = p => p.kind === 'bone' || p.kind === 'cartilage', J = {}
  const joint = (k, c, axis, along, width, own) => { const w = set.parts.map(p => { const P = p.pos, n = P.length / 3, o = new Float32Array(n), one = own?.(p); let any = false; for (let i = 0; i < n; i++) { const t = (P[3 * i] - c.x) * along.x + (P[3 * i + 1] - c.y) * along.y + (P[3 * i + 2] - c.z) * along.z; o[i] = one ?? (stiff(p) ? 0 : step(-width, width, t)); if (o[i]) any = true } if (one === undefined && stiff(p)) { const t = p.rest.clone().sub(c).dot(along); any = t > 0; o.fill(any ? 1 : 0) } return any ? o : null }); J[k] = { c, axis: axis.normalize(), w } }
  set.parts.forEach(p => { p.rest = p.mid.clone() }); const down = V3(0, 0, -1)
  if (leg) {
    const thigh = f('left femur$').pos, shin = f('left tibia$').pos, calf = f('left fibula$').pos, knee = low(thigh, 42), kc = mean(knee), a = across(knee); if (a.clone().cross(down).y < 0) a.negate(); const m = mean(low(shin, 9)), l = mean(low(calf, 9)), ac = m.clone().add(l).multiplyScalar(.5); ac.z += 6
    const foot = l.clone().sub(m).setZ(0); if (foot.clone().cross(V3(0, -1, 0)).z < 0) foot.negate()
    joint('ankle', ac, foot, down, 24, p => stiff(p) ? (p.rest.z < ac.z && !/tibia|fibula/i.test(p.name) ? 1 : 0) : undefined); joint('knee', kc, a, down, 52, p => /patella$/i.test(p.name) ? .62 : stiff(p) ? (/femur/i.test(p.name) || p.rest.z > kc.z + 20 ? 0 : 1) : undefined)
    return { set, J, order: ['ankle', 'knee'] }
  }
  const upper = f('left humerus$').pos, radius = f('left radius$').pos, ulna = f('left ulna$').pos, elbow = low(upper, 26), ec = mean(elbow), a = across(elbow), rt = mean(high(radius, 12)), ub = mean(low(ulna, 12)), turn = ub.clone().sub(rt), len = turn.length(), dir = turn.clone().normalize(), out = mean(low(ulna, 30)).sub(mean(high(upper, 60))).normalize()
  if (a.clone().cross(down).y > 0) a.negate(); joint('turn', rt, dir.clone(), dir, 1, p => /humerus|ulna$|scapula|clavicle/i.test(p.name) ? 0 : stiff(p) ? 1 : undefined)
  // The turn grows evenly along the forearm: the radius crosses over the ulna.
  set.parts.forEach((p, i) => { if (stiff(p)) return; const P = p.pos, o = new Float32Array(P.length / 3); let any = false; for (let k = 0; k < o.length; k++) { o[k] = step(0, len * .97, (P[3 * k] - rt.x) * dir.x + (P[3 * k + 1] - rt.y) * dir.y + (P[3 * k + 2] - rt.z) * dir.z); if (o[k]) any = true } J.turn.w[i] = any ? o : null })
  joint('elbow', ec, a, out, 34, p => stiff(p) ? (/humerus|scapula|clavicle/i.test(p.name) || p.rest.z > ec.z + 25 ? 0 : 1) : undefined); return { set, J, order: ['turn', 'elbow'] }
}
/** Brings the limb into the pose [deg]: degrees by joint. */
export function pose(L, deg) {
  const { set, J, order } = L, S = order.map(k => ({ ...J[k], g: (deg[k] ?? 0) * Math.PI / 180 }))
  set.parts.forEach((p, i) => {
    const use = S.filter(s => s.w[i]); if (!use.length) return; const P = p.pos
    set.warp(i, (k, o) => {
      let x = P[3 * k], y = P[3 * k + 1], z = P[3 * k + 2]
      for (const s of use) { const g = s.g * s.w[i][k]; if (!g) continue; const c = Math.cos(g), n = Math.sin(g), a = s.axis, q = s.c, X = x - q.x, Y = y - q.y, Z = z - q.z, d = (a.x * X + a.y * Y + a.z * Z) * (1 - c); x = q.x + X * c + (a.y * Z - a.z * Y) * n + a.x * d; y = q.y + Y * c + (a.z * X - a.x * Z) * n + a.y * d; z = q.z + Z * c + (a.x * Y - a.y * X) * n + a.z * d }
      o[0] = x; o[1] = y; o[2] = z
    })
  })
}
