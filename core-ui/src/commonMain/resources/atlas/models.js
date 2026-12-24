// Reads the packed models (scripts/atlas/pack.py writes them).
export async function load(name, onpart) {
  const r = await fetch(`models/${name}.atm`); if (!r.ok) throw new Error('missing model ' + name)
  const b = new Uint8Array(await new Response(r.body.pipeThrough(new DecompressionStream('gzip'))).arrayBuffer()), n = new DataView(b.buffer).getUint32(0, true), head = JSON.parse(new TextDecoder().decode(b.subarray(4, 4 + n)))
  let nv = 0, ni = 0; for (const p of head.parts) { nv += p.v; ni += p.t * 3 } let o = 4 + n
  const plane = k => { const a = b.subarray(o, o + k), c = b.subarray(o + k, o + 2 * k), d = b.subarray(o + 2 * k, o + 3 * k); o += 3 * k; return i => a[i] | c[i] << 8 | d[i] << 16 }
  const X = plane(nv), Y = plane(nv), Z = plane(nv), I = plane(ni), A = b.subarray(o, o + nv), un = v => v >>> 1 ^ -(v & 1); let v0 = 0, i0 = 0, a = 0
  for (const p of head.parts) {
    const pos = new Float32Array(p.v * 3), ao = new Uint8Array(p.v), [lx, ly, lz] = p.lo, sx = p.sz[0] / 65535, sy = p.sz[1] / 65535, sz = p.sz[2] / 65535; let x = 0, y = 0, z = 0
    for (let i = 0; i < p.v; i++) { x += un(X(v0 + i)); y += un(Y(v0 + i)); z += un(Z(v0 + i)); pos[3 * i] = lx + x * sx; pos[3 * i + 1] = ly + y * sy; pos[3 * i + 2] = lz + z * sz; a = a + A[v0 + i] & 255; ao[i] = a }
    const idx = new Uint32Array(p.t * 3); let next = 0; for (let i = 0; i < idx.length; i++) { const k = next - I(i0 + i); idx[i] = k; if (k === next) next++ }
    v0 += p.v; i0 += idx.length; p.pos = pos; p.idx = idx; p.ao = ao; p.name = p.n; p.sys = p.s; p.kind = p.k; p.color = p.c; if (p.a) p.alpha = p.a
  }
  return head
}
