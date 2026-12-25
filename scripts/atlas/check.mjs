// Checks every hand-made model of the atlas: closed surfaces, right numbers, flat nets, Euler, conic sections.
// Run: node scripts/atlas/check.mjs
import { copyFileSync, mkdirSync, mkdtempSync, rmSync, writeFileSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { join } from 'node:path'
import { fileURLToPath, pathToFileURL } from 'node:url'
// The files are modules for a browser; Node wants to be told so.
const R = fileURLToPath(new URL('../../core-ui/src/commonMain/resources/atlas/', import.meta.url)), D = mkdtempSync(join(tmpdir(), 'atlas-check-'))
for (const d of ['rooms', 'lib']) mkdirSync(join(D, d)); writeFileSync(join(D, 'package.json'), '{"type":"module"}')
for (const f of ['scene.js', 'move.js', 'models.js', 'geo.js', 'kit.js', 'info.js', 'rooms/life.js', 'rooms/science.js', 'rooms/chemistry.js', 'rooms/physics.js', 'rooms/world.js', 'rooms/tech.js', 'lib/three.module.js', 'lib/three.core.js']) copyFileSync(join(R, f), join(D, f))
globalThis.matchMedia ??= () => ({ matches: false })
process.on('exit', () => rmSync(D, { recursive: true, force: true }))
const L=await import(pathToFileURL(join(D, 'rooms/life.js'))), S=await import(pathToFileURL(join(D, 'rooms/science.js'))); let tot=0,open=[]
const chk=(n,m)=>{let t=0; for(const p of m.parts){ if(p.idx.length%3||!p.idx.length) console.log('EMPTY',n,p.name); for(const v of p.pos) if(!isFinite(v)){console.log('NaN',n,p.name);break} const E=new Map(); for(let i=0;i<p.idx.length;i+=3) for(const [a,b] of [[0,1],[1,2],[2,0]]){const x=p.idx[i+a],y=p.idx[i+b]; if(x>=p.pos.length/3) console.log('BAD INDEX',n); E.set(x+'-'+y,(E.get(x+'-'+y)??0)+1)} let o=0; for(const k of E.keys()){const [x,y]=k.split('-'); if(!E.has(y+'-'+x)) o++} if(o>0) open.push(`${n}/${p.name}:${o}`); t+=p.idx.length/3 } tot+=t; return t}
const T=performance.now(),out=[]; const go=(n,f)=>{const a=performance.now(); try{const m=f(); out.push(n+' '+m.parts.length+'p '+Math.round(chk(n,m)/1000)+'k '+Math.round(performance.now()-a)+'ms')}catch(e){console.log('ERR',n,e.stack.split('\n').slice(0,3).join(' | '))}}
for(const k of ['animal','plant','mitochondrion','chloro','bacterium','phage','virus','neuron']) go(k,()=>L[k]()); for(const o of [0,.5,1]) go('dna'+o,()=>L.dna(o,true)); for(let t=0;t<=5;t+=.5) go('mit'+t,()=>L.mitosis(t)); for(const k in S.MOL) for(const s of [0,1,2]) go(k+s,()=>S.molecule(k,s)); for(const k of S.ORBITALS) go(k,()=>S.orbital(k)); for(const k of S.CRYSTALS) for(const m of [0,1,2]) go(k+m,()=>S.crystal(k,m,1)); go('nacl2',()=>S.crystal('Rock salt (NaCl)',0,2)); for(const z of [1,6,11,26,36]) go('atom'+z,()=>S.atom(z)); go('solar',()=>S.solar()); go('solarreal',()=>S.solar(true)); go('earth',()=>S.earth()); go('magnet',()=>S.magnet()); go('coil',()=>S.magnet(true))
const vol=p=>{let v=0; const q=p.pos,I=p.idx; for(let i=0;i<I.length;i+=3){const a=3*I[i],b=3*I[i+1],c=3*I[i+2]; v+=(q[a]*(q[b+1]*q[c+2]-q[b+2]*q[c+1])-q[a+1]*(q[b]*q[c+2]-q[b+2]*q[c])+q[a+2]*(q[b]*q[c+1]-q[b+1]*q[c]))/6} return v}, ar=p=>{let v=0; const q=p.pos,I=p.idx; for(let i=0;i<I.length;i+=3){const g=k=>[q[3*k],q[3*k+1],q[3*k+2]],[a,b,c]=[g(I[i]),g(I[i+1]),g(I[i+2])],u=b.map((x,j)=>x-a[j]),w=c.map((x,j)=>x-a[j]); v+=Math.hypot(u[1]*w[2]-u[2]*w[1],u[2]*w[0]-u[0]*w[2],u[0]*w[1]-u[1]*w[0])/2} return v}
for(const n in S.SOLIDS){const D=S.SOLIDS[n],s=Object.fromEntries(Object.entries(D.p).map(([k,v])=>[k,v[3]])); go(n,()=>S.solid(n,s,0)); if(!D.round) go(n+' net',()=>S.solid(n,s,1)); const b=S.solid(n,s,0),p=b.parts[0],e1=vol(p)/D.V(s)-1,e2=ar(p)/D.S(s)-1; if(Math.abs(e1)>.006||Math.abs(e2)>.006) console.log('FORMULA',n,e1.toFixed(4),e2.toFixed(4)); if(b.euler&&b.euler[0]-b.euler[1]+b.euler[2]!==2) console.log('EULER',n,b.euler); if(!D.round){const f=S.solid(n,s,1); let lo=1e9,hi=-1e9; for(const q of f.parts) for(let i=2;i<q.pos.length;i+=3){lo=Math.min(lo,q.pos[i]);hi=Math.max(hi,q.pos[i])} const a=f.parts.reduce((x,q)=>x+ar(q),0)/2; if(hi-lo>.09) console.log('NET NOT FLAT',n,(hi-lo).toFixed(3)); if(Math.abs(a/D.S(s)-1)>.09) console.log('NET AREA',n,(a/D.S(s)).toFixed(3))} }
console.log(out.join('; ')); console.log('open surfaces',open.length,open.slice(0,30)); console.log('conics',[0,20,S.conic?90-39.8:0,75].map(d=>S.conic(d,2)[0])); console.log('Cr',S.config(24).text,'Cu',S.config(29).text,'Fe',S.config(26).text,S.config(26).shells); console.log(Math.round(performance.now()-T)+' ms in all')

// What moves: valves shut and open, bones keep their shape, nothing tears.
{
  const { readFileSync } = await import('node:fs'); globalThis.fetch = async p => new Response(readFileSync(join(R, p)))
  const { PartSet, THREE } = await import(pathToFileURL(join(D, 'scene.js'))), { valve, limb, pose } = await import(pathToFileURL(join(D, 'move.js'))), { load } = await import(pathToFileURL(join(D, 'models.js'))), say = []
  const bad = (n, ok, v) => { if (!ok) { console.log('BAD', n, v); process.exitCode = 1 } else say.push(`${n} ${v}`) }
  const H = new PartSet((await load('heart')).parts), at = n => H.parts.find(p => new RegExp(n, 'i').test(p.name)), way = (a, b) => at(b).mid.clone().sub(at(a).mid).normalize()
  for (const [n, d, k] of [['mitral', way('left cardiac atrium', 'left ventricle'), 2], ['tricuspid', way('right cardiac atrium', 'right ventricle'), 3], ['aortic valve', way('left ventricle', 'aortic valve'), 3], ['pulmonary valve', way('right ventricle', 'pulmonary valve'), 3]]) {
    const i = H.parts.indexOf(at(n)), p = H.parts[i], go = valve(H, i, d, k), u = new THREE.Vector3(0, 0, 1).cross(d).normalize(), v = d.clone().cross(u)
    // The free area: spots of a grid across the valve that no triangle covers, reached from the middle.
    const free = q => { go(q); const g = 120, w = Math.max(p.size.x, p.size.y, p.size.z) * 1.1, m = new Uint8Array(g * g), c = p.mid, X = j => { const o = 3 * (p.v0 + j), x = H.pos[o] - c.x, y = H.pos[o + 1] - c.y, z = H.pos[o + 2] - c.z; return [((x * u.x + y * u.y + z * u.z) / w + .5) * g, ((x * v.x + y * v.y + z * v.z) / w + .5) * g] }
      for (let t = 0; t < p.idx.length; t += 3) { const [a, b, e] = [X(p.idx[t]), X(p.idx[t + 1]), X(p.idx[t + 2])], n2 = Math.ceil(Math.max(Math.hypot(a[0] - b[0], a[1] - b[1]), Math.hypot(a[0] - e[0], a[1] - e[1]), 1) * 2); for (let r = 0; r <= n2; r++) for (let s = 0; s <= n2 - r; s++) { const x = a[0] + (b[0] - a[0]) * r / n2 + (e[0] - a[0]) * s / n2 | 0, y = a[1] + (b[1] - a[1]) * r / n2 + (e[1] - a[1]) * s / n2 | 0; if (x >= 0 && y >= 0 && x < g && y < g) m[y * g + x] = 1 } }
      const out = [0]; m[0] = 2; while (out.length) { const o = out.pop(), x = o % g, y = o / g | 0; for (const [a, b] of [[x + 1, y], [x - 1, y], [x, y + 1], [x, y - 1]]) if (a >= 0 && b >= 0 && a < g && b < g && !m[b * g + a]) { m[b * g + a] = 2; out.push(b * g + a) } } let h = 0, all = 0; for (const x of m) { if (!x) h++; if (x !== 2) all++ } return h / all }
    const shut = free(-1), open = free(1); bad(n, shut < .06 && open > .3 && H.pos.every(isFinite), `shut ${(shut * 100).toFixed(0)}% open ${(open * 100).toFixed(0)}%`)
  }
  const B = (await load('body')).parts.filter(p => p.sys !== 'skin' && !/right/i.test(p.name)), X = p => p.lo[0] + p.sz[0] / 2
  for (const [n, leg, l, P, end] of [['arm', false, B.filter(p => X(p) > 150 && p.lo[2] > 560 && p.lo[2] + p.sz[2] < 1420), { elbow: 145, turn: 150 }, 'left radius$'], ['leg', true, B.filter(p => X(p) > 12 && p.lo[0] > -8 && p.lo[2] + p.sz[2] / 2 < 800 && p.lo[2] + p.sz[2] < 1060 && !(p.lo[0] > 170 && p.lo[2] > 560)), { knee: 135, ankle: -45 }, 'left tibia$']]) {
    const s = new PartSet(l), M = limb(s, leg), size = p => { let m = 0; for (let k = 3; k < p.pos.length; k += 3) m = Math.max(m, Math.hypot(...[0, 1, 2].map(d => s.pos[p.v0 * 3 + k + d] - s.pos[p.v0 * 3 + d]))); return m }, bone = l.filter(p => p.kind === 'bone'), was = bone.map(size), q = l.find(p => new RegExp(end, 'i').test(p.name)), z = q.mid.z, rest = s.pos.slice()
    pose(M, P); const off = Math.max(...bone.map((p, i) => Math.abs(size(p) - was[i]))), up = q.mid.z - z; pose(M, {}); let back = 0; for (let i = 0; i < rest.length; i++) back = Math.max(back, Math.abs(rest[i] - s.pos[i])); bad(n, off < .05 && up > 100 && back < 1e-3 && s.pos.every(isFinite), `bones keep their size within ${off.toFixed(3)} mm, the end rises ${up.toFixed(0)} mm`)
  }
  console.log(say.join('; '))
}

// The models that move: every choice and both ends of every slider, a few moments of play. Nothing may break,
// every solid must be closed (it can be cut), every part must be explained, and a phone must be able to draw it.
{
  const { PartSet } = await import(pathToFileURL(join(D, 'scene.js'))), { about } = await import(pathToFileURL(join(D, 'info.js')))
  const { readFileSync, existsSync } = await import('node:fs'), ids = [], lines = [], fail = m => { console.log('FAIL', m); process.exitCode = 1 }
  const taken = new Set([...readFileSync(join(R, 'atlas.js'), 'utf8').split('const M = {')[1].split('\n}\n')[0].matchAll(/(?:^|[ {])([a-z]+): \[(?:O|'[a-z]+'), '[A-Z0-9]/gm)].map(m => m[1]))
  for (const f of ['chemistry', 'physics', 'world', 'tech']) for (const [id, [, name, , sim]] of Object.entries((await import(pathToFileURL(join(D, 'rooms', f + '.js')))).SIMS)) {
    if (taken.has(id) || ids.includes(id)) fail(id + ' is used twice'); ids.push(id); if (!existsSync(join(R, 'thumbs', id + '.webp'))) fail(id + ' has no picture')
    const cases = [{ ...sim.vals }]; for (const c of sim.ctl(sim.vals)) if (c.o) for (const [o] of c.o) cases.push({ ...sim.vals, [c.k]: o })
    for (const base of [...cases]) { const C = sim.ctl(base); for (const c of C) if (!c.o && !c.b) for (const x of [c.a, c.z]) cases.push({ ...base, [c.k]: x }); for (const c of C) if (c.o) for (const [o] of c.o) cases.push({ ...base, [c.k]: o }) }
    const seen = new Set(); let most = 0, n = 0
    for (const v of cases) {
      const key = JSON.stringify(v); if (seen.has(key)) continue; seen.add(key); n++
      try {
        const m = sim.build(v), tris = m.parts.reduce((a, p) => a + p.idx.length / 3, 0); most = Math.max(most, tris)
        if (new Set(m.parts.map(p => p.id)).size !== m.parts.length) fail(`${id} two parts with one id ${key}`)
        for (const p of m.parts) if (!m.info?.[p.name] && !about(p.name)) fail(`${id}: nothing said about "${p.name}"`)
        if (n <= 12) for (const p of m.parts) if (!p.open) { const E = new Map(); for (let i = 0; i < p.idx.length; i += 3) for (const [a, b] of [[0, 1], [1, 2], [2, 0]]) E.set(p.idx[i + a] + '-' + p.idx[i + b], 1); let o = 0; for (const k of E.keys()) { const [x, y] = k.split('-'); if (!E.has(y + '-' + x)) o++ } if (o) fail(`${id}/${p.name} is open at ${o} edges`) }
        const set = new PartSet(m.parts)
        for (const t of [0, .7, 3.1]) sim.pose?.(set, v, t)
        if (!set.pos.every(Number.isFinite)) fail(`${id} has a corner nowhere ${key}`)
        for (const p of set.parts) if (![p.move.x, p.move.y, p.move.z, p.scale].every(Number.isFinite)) fail(`${id}/${p.name} is moved nowhere ${key}`)
        const said = sim.say(v); if (/NaN|undefined|Infinity/.test(said)) fail(`${id} says ${said.slice(0, 200)} for ${key}`)
      } catch (e) { fail(`${id} ${key} ${e.stack.split('\n').slice(0, 3).join(' | ')}`) }
    }
    if (most > 60000) fail(`${id} has ${most} triangles`); lines.push(`${id} ${n} cases ${Math.round(most / 1000)}k`)
  }
  console.log(lines.join('; '))
}
