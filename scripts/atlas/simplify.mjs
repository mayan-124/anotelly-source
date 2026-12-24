// Fewer triangles, same shape: edges are folded in the order of the error they make (Garland and Heckbert's quadrics), written for Anotelly.
// node simplify.mjs <in.bin> <out.bin> — a list of meshes: [count] then for each [nv][nt][target][maxError f32][positions f32*3][triangles u32*3]
import { readFileSync, writeFileSync } from 'node:fs'
export function simplify(P, T, target, tol) {
  const nv = P.length / 3; let nt = T.length / 3; if (nt <= target) return [P, T]
  const Q = new Float64Array(nv * 10), alive = new Uint8Array(nt).fill(1), stamp = new Uint32Array(nv), head = new Int32Array(nv).fill(-1)
  const next = new Int32Array(nt * 3), p = Float64Array.from(P), t = Uint32Array.from(T), root = new Int32Array(nv).map((_, i) => i)
  for (let i = 0; i < nt * 3; i++) { next[i] = head[t[i]]; head[t[i]] = i }
  const nrm = (a, b, c) => { const ux = p[3*b]-p[3*a], uy = p[3*b+1]-p[3*a+1], uz = p[3*b+2]-p[3*a+2], vx = p[3*c]-p[3*a], vy = p[3*c+1]-p[3*a+1], vz = p[3*c+2]-p[3*a+2]; return [uy*vz-uz*vy, uz*vx-ux*vz, ux*vy-uy*vx] }
  const add = (v, a, b, c, d, w) => { const q = v * 10; Q[q]+=w*a*a; Q[q+1]+=w*a*b; Q[q+2]+=w*a*c; Q[q+3]+=w*a*d; Q[q+4]+=w*b*b; Q[q+5]+=w*b*c; Q[q+6]+=w*b*d; Q[q+7]+=w*c*c; Q[q+8]+=w*c*d; Q[q+9]+=w*d*d }
  const edges = new Map(), W = new Float64Array(nv)
  for (let f = 0; f < nt; f++) {
    const a = t[3*f], b = t[3*f+1], c = t[3*f+2]; let [x, y, z] = nrm(a, b, c); const l = Math.hypot(x, y, z); if (l < 1e-12) { alive[f] = 0; continue } x/=l; y/=l; z/=l
    const d = -(x*p[3*a]+y*p[3*a+1]+z*p[3*a+2]); for (const v of [a, b, c]) { add(v, x, y, z, d, l); W[v] += l }
    for (const [i, j] of [[a, b], [b, c], [c, a]]) { const k = i < j ? i * nv + j : j * nv + i; edges.set(k, (edges.get(k) ?? 0) + 1 + (f + 1) * 8) }
  }
  // An open border keeps its line: a wall stands on it.
  for (const [k, n] of edges) if (n % 8 === 1) { const j = k % nv, i = (k - j) / nv, f = (n - 1) / 8 - 1; const [x, y, z] = nrm(t[3*f], t[3*f+1], t[3*f+2]); const ex = p[3*j]-p[3*i], ey = p[3*j+1]-p[3*i+1], ez = p[3*j+2]-p[3*i+2]; let a = y*ez-z*ey, b = z*ex-x*ez, c = x*ey-y*ex; const l = Math.hypot(a, b, c); if (l > 0) { a/=l; b/=l; c/=l; const w = (ex*ex+ey*ey+ez*ez) * 4, d = -(a*p[3*i]+b*p[3*i+1]+c*p[3*i+2]); add(i, a, b, c, d, w); add(j, a, b, c, d, w) } }
  // a heap of folds, cheapest first
  let H = [], hn = 0; const cost = new Float64Array(edges.size * 5 + 16), ea = new Int32Array(cost.length), eb = new Int32Array(cost.length), sa = new Uint32Array(cost.length), sb = new Uint32Array(cost.length), at = new Float32Array(cost.length * 3); let en = 0
  const up = i => { const e = H[i]; while (i > 0) { const j = (i - 1) >> 1; if (cost[H[j]] <= cost[e]) break; H[i] = H[j]; i = j } H[i] = e }
  const down = i => { const e = H[i]; while (true) { let j = 2*i+1; if (j >= hn) break; if (j+1 < hn && cost[H[j+1]] < cost[H[j]]) j++; if (cost[H[j]] >= cost[e]) break; H[i] = H[j]; i = j } H[i] = e }
  const q = new Float64Array(10), val = (x, y, z) => q[0]*x*x+2*q[1]*x*y+2*q[2]*x*z+2*q[3]*x+q[4]*y*y+2*q[5]*y*z+2*q[6]*y+q[7]*z*z+2*q[8]*z+q[9]
  function push(a, b) {
    if (en >= cost.length) return
    for (let i = 0; i < 10; i++) q[i] = Q[a*10+i] + Q[b*10+i]
    const m = [(p[3*a]+p[3*b])/2, (p[3*a+1]+p[3*b+1])/2, (p[3*a+2]+p[3*b+2])/2], c = [m, [p[3*a], p[3*a+1], p[3*a+2]], [p[3*b], p[3*b+1], p[3*b+2]]]
    const D = q[0]*(q[4]*q[7]-q[5]*q[5])-q[1]*(q[1]*q[7]-q[5]*q[2])+q[2]*(q[1]*q[5]-q[4]*q[2]), L = Math.hypot(p[3*a]-p[3*b], p[3*a+1]-p[3*b+1], p[3*a+2]-p[3*b+2])
    if (Math.abs(D) > 1e-9 * Math.pow(q[0]+q[4]+q[7], 3)) { const x = -(q[3]*(q[4]*q[7]-q[5]*q[5])-q[1]*(q[6]*q[7]-q[5]*q[8])+q[2]*(q[6]*q[5]-q[4]*q[8]))/D, y = -(q[0]*(q[6]*q[7]-q[8]*q[5])-q[3]*(q[1]*q[7]-q[5]*q[2])+q[2]*(q[1]*q[8]-q[6]*q[2]))/D, z = -(q[0]*(q[4]*q[8]-q[5]*q[6])-q[1]*(q[1]*q[8]-q[6]*q[2])+q[3]*(q[1]*q[5]-q[4]*q[2]))/D; if (Math.hypot(x-m[0], y-m[1], z-m[2]) < 1.5 * L) c.unshift([x, y, z]) }
    let best = c[0], bv = Infinity; for (const k of c) { const v = val(...k); if (v < bv - 1e-12) { bv = v; best = k } }
    const e = en++; cost[e] = Math.max(0, bv) + 1e-7 * L * L * (W[a] + W[b]) * 1e-2; ea[e] = a; eb[e] = b; sa[e] = stamp[a]; sb[e] = stamp[b]; at.set(best, 3*e); H[hn] = e; up(hn++)
  }
  for (const k of edges.keys()) { const j = k % nv; push((k - j) / nv, j) }
  let left = 0; for (let f = 0; f < nt; f++) left += alive[f]
  while (left > target && hn > 0) {
    const e = H[0]; H[0] = H[--hn]; if (hn) down(0); const a = ea[e], b = eb[e]; if (root[a] !== a || root[b] !== b || sa[e] !== stamp[a] || sb[e] !== stamp[b]) continue
    if (Math.sqrt(cost[e] / (W[a] + W[b] + 1e-12)) > tol) break
    const x = at[3*e], y = at[3*e+1], z = at[3*e+2]; let ok = true, shared = 0
    // no triangle may turn over, and the surface must stay a surface
    const ring = v => { const s = new Set(); for (let i = head[v]; i >= 0; i = next[i]) { const f = (i/3)|0; if (alive[f]) for (let k = 0; k < 3; k++) if (t[3*f+k] !== v) s.add(t[3*f+k]) } return s }
    const ra = ring(a), rb = ring(b); for (const v of ra) if (rb.has(v)) shared++
    if (shared > 2) continue
    for (const v of [a, b]) for (let i = head[v]; ok && i >= 0; i = next[i]) { const f = (i/3)|0; if (!alive[f]) continue; const c = [t[3*f], t[3*f+1], t[3*f+2]]; if (c.includes(a) && c.includes(b)) continue; const n0 = nrm(...c), sx = p[3*v], sy = p[3*v+1], sz = p[3*v+2]; p[3*v]=x; p[3*v+1]=y; p[3*v+2]=z; const n1 = nrm(...c); p[3*v]=sx; p[3*v+1]=sy; p[3*v+2]=sz; const l = Math.hypot(...n0) * Math.hypot(...n1); if (n0[0]*n1[0]+n0[1]*n1[1]+n0[2]*n1[2] < 0.2 * l || l === 0) ok = false }
    if (!ok) continue
    p[3*a]=x; p[3*a+1]=y; p[3*a+2]=z; for (let i = 0; i < 10; i++) Q[a*10+i] += Q[b*10+i]; W[a] += W[b]; root[b] = a; stamp[a]++
    for (let i = head[b], n; i >= 0; i = n) { n = next[i]; const f = (i/3)|0; if (!alive[f]) continue; if (t[3*f] === a || t[3*f+1] === a || t[3*f+2] === a) { alive[f] = 0; left--; continue } t[i] = a; next[i] = head[a]; head[a] = i }
    for (const v of ring(a)) push(a, v)
  }
  const map = new Int32Array(nv).fill(-1), op = [], ot = []; for (let f = 0; f < nt; f++) if (alive[f]) for (let k = 0; k < 3; k++) { const v = t[3*f+k]; if (map[v] < 0) { map[v] = op.length / 3; op.push(p[3*v], p[3*v+1], p[3*v+2]) } ot.push(map[v]) }
  return [Float32Array.from(op), Uint32Array.from(ot)]
}
if (process.argv[3]) {
  const b = readFileSync(process.argv[2]), out = []; let o = 4; const n = b.readUInt32LE(0); const head = Buffer.alloc(4); head.writeUInt32LE(n); out.push(head)
  for (let i = 0; i < n; i++) {
    const nv = b.readUInt32LE(o), nt = b.readUInt32LE(o + 4), target = b.readUInt32LE(o + 8), tol = b.readFloatLE(o + 12); o += 16
    const P = new Float32Array(b.buffer.slice(b.byteOffset + o, b.byteOffset + o + nv * 12)); o += nv * 12; const T = new Uint32Array(b.buffer.slice(b.byteOffset + o, b.byteOffset + o + nt * 12)); o += nt * 12
    const [q, s] = simplify(P, T, target, tol); const h = Buffer.alloc(8); h.writeUInt32LE(q.length / 3); h.writeUInt32LE(s.length / 3, 4); out.push(h, Buffer.from(q.buffer), Buffer.from(s.buffer))
  }
  writeFileSync(process.argv[3], Buffer.concat(out))
}
