// The 3D engine of the atlas: every part of a model in one mesh, each with its own colour, transparency, place and highlight; cuts with
// closed faces; picking; labels' anchors. Written for Anotelly; three.js (MIT) talks to the graphics card.
import * as THREE from './lib/three.module.js'

/** Materials by the nature of a part: roughness, how lively its surface is, its grain, how much light it lets through. */
export const KINDS = { plain: [.5, 0, 0, .1], bone: [.62, .5, 1, .12], cartilage: [.35, .25, 1, .3], muscle: [.5, .8, 2, .18], tendon: [.4, .5, 2, .2], artery: [.32, .3, 3, .2], vein: [.34, .3, 3, .2], nerve: [.42, .3, 2, .25], organ: [.36, .75, 4, .25], brain: [.4, .5, 4, .25], fat: [.45, .8, 5, .35], skin: [.6, .35, 5, .35], glass: [.12, 0, 0, .5], metal: [.28, .1, 0, 0], facet: [.4, 0, 0, .1], gloss: [.22, 0, 0, .15], soft: [.7, .4, 5, .3] }
const KIND_LIST = Object.keys(KINDS), ROW = 128, TEX = 4

/**
 * Phones and tablets draw the light way: plainer surfaces, fewer pixels while the model moves, 30 pictures a second when it turns by
 * itself. Their graphics chips are many times weaker than a PC's, and the full way made them stall or lose the picture.
 */
const lost = () => { try { return +sessionStorage.getItem('atlas-lost') || 0 } catch { return 0 } }
export const LOW = /Android|iPhone|iPad/i.test(navigator.userAgent) || matchMedia('(pointer: coarse) and (hover: none)').matches || lost() > 0

const NOISE = `
uniform highp sampler3D uN;
float n3(vec3 x){vec3 i=floor(x),f=x-i;return textureLod(uN,(i+f*f*(3.-2.*f)+.5)/32.,0.).r;}
float fb(vec3 p){return n3(p)*.5+n3(p*2.03)*.25+n3(p*4.1)*.125+n3(p*8.3)*.0625;}
// The grain of a surface by its nature: 1 pores, 2 fibres along the part, 3 faint rings, 4 mottled with fine vessels, 5 soft lumps.
float grain(vec3 p,float g,vec3 ax){
  float o=0.;if(g<.5)return o;
#ifdef LOWQ
  return n3(p*1.2)*.7+.07;
#endif
  if(g<1.5)return fb(p*.9)*.6+n3(p*5.)*.25;
  if(g<2.5){vec3 q=p-ax*dot(p,ax)*.93;return fb(q*1.3)*.75+n3(q*4.)*.4;}
  if(g<3.5)return n3(p*2.)*.5;
  if(g<4.5){float v=1.-abs(n3(p*.35+n3(p*.8)*.6)*2.-1.);return fb(p*.5)*.7+smoothstep(.86,1.,v)*.5;}
  return fb(p*.35);
}`

/** The noise all surfaces are made of, once in a small texture: as a formula it took the graphics driver 16 seconds to translate. */
const GRAIN = { value: (() => { const n = 32, d = new Uint8Array(n * n * n); let s = 20261224; for (let i = 0; i < d.length; i++) { s = Math.imul(s ^ s >>> 15, 2246822519) + 1 | 0; s ^= s >>> 13; d[i] = s >>> 8 & 255 } const t = new THREE.Data3DTexture(d, n, n, n); t.format = THREE.RedFormat; t.minFilter = t.magFilter = THREE.LinearFilter; t.wrapS = t.wrapT = t.wrapR = THREE.RepeatWrapping; t.unpackAlignment = 1; t.needsUpdate = true; return t })() }

/** One texture with four numbers four times for each part, read in the shaders. */
class PartTable {
  constructor(n) { this.n = n; this.h = Math.ceil(n * TEX / ROW) || 1; this.d = new Float32Array(ROW * this.h * 4); this.t = new THREE.DataTexture(this.d, ROW, this.h, THREE.RGBAFormat, THREE.FloatType); this.t.needsUpdate = true }
  set(i, k, x, y, z, w) { const o = (i * TEX + k) * 4; this.d[o] = x; this.d[o + 1] = y; this.d[o + 2] = z; this.d[o + 3] = w; this.t.needsUpdate = true }
}
const READ = `uniform highp sampler2D uT; vec4 pt(float i,float k){float a=i*${TEX}.+k;return texelFetch(uT,ivec2(int(mod(a,${ROW}.)),int(floor(a/${ROW}.))),0);}`

/**
 * A model of parts. Each: {id, name, sys, kind, color, pos: Float32Array, idx, ao?: Uint8Array, ...}. Positions share one space.
 * What the user does to a part (hide, move, tint) is only a few numbers in a table, so it costs nothing.
 */
export class PartSet {
  constructor(parts, opt = {}) {
    this.parts = parts; this.unit = opt.unit ?? 1; this.grainScale = opt.grain ?? 1; this.byId = new Map(parts.map((p, i) => [p.id, i]))
    let nv = 0, ni = 0; for (const p of parts) { p.v0 = nv; p.i0 = ni; nv += p.pos.length / 3; ni += p.idx.length }
    const pos = new Float32Array(nv * 3), nor = new Float32Array(nv * 3), pid = new Float32Array(nv), ao = new Float32Array(nv).fill(1), idx = new Uint32Array(ni), box = new THREE.Box3()
    parts.forEach((p, k) => {
      pos.set(p.pos, p.v0 * 3); pid.fill(k, p.v0, p.v0 + p.pos.length / 3); for (let i = 0; i < p.idx.length; i++) idx[p.i0 + i] = p.idx[i] + p.v0
      if (p.ao) for (let i = 0; i < p.ao.length; i++) ao[p.v0 + i] = p.ao[i] / 255
      if (p.nor) nor.set(p.nor, p.v0 * 3); else normals(p.pos, p.idx, nor, p.v0 * 3, p.crease)
      const b = new THREE.Box3().setFromArray(p.pos); p.box = b; p.mid = b.getCenter(new THREE.Vector3()); p.size = b.getSize(new THREE.Vector3()); p.axis ??= longest(p.pos); box.union(b)
      p.color = new THREE.Color(p.color ?? '#c9b79c'); p.alpha = p.alpha ?? 1; p.base = p.alpha; p.hidden = !!p.hidden; p.off = new THREE.Vector3(); p.move = new THREE.Vector3(); p.scale = 1
    })
    this.box = box; this.center = box.getCenter(new THREE.Vector3()); this.radius = box.getSize(new THREE.Vector3()).length() / 2; this.pos = pos; this.nor = nor; this.idx = idx
    // The card gets its own list of triangles with only what is shown in it: see prepare().
    const A = { position: new THREE.BufferAttribute(pos, 3), normal: new THREE.BufferAttribute(nor, 3), pid: new THREE.BufferAttribute(pid, 1), ao: new THREE.BufferAttribute(ao, 1) }
    this.list = new THREE.BufferAttribute(new Uint32Array(ni), 1); this.list.setUsage(THREE.DynamicDrawUsage); this.cls = new Int8Array(parts.length).fill(-1); this.stale = true
    const geo = () => { const g = new THREE.BufferGeometry(); for (const k in A) g.setAttribute(k, A[k]); g.setIndex(this.list); g.boundingSphere = new THREE.Sphere(this.center, this.radius * 6); return g }
    const g = this.geometry = geo(); this.clearGeo = geo(); this.pickGeo = geo()
    // Outer parts first: what lies behind them then costs the card next to nothing.
    const out = p => Math.hypot(p.mid.x - this.center.x, p.mid.y - this.center.y); this.order = parts.map((_, i) => i).sort((a, b) => out(parts[b]) - out(parts[a]))
    this.table = new PartTable(parts.length); this.u = { uT: { value: this.table.t }, uCut: { value: new THREE.Vector4(0, 0, 0, 1e9) }, uG: { value: 1 / (this.radius * .02) * this.grainScale }, uTime: { value: 0 }, uFocus: { value: 0 } }
    this.group = new THREE.Group(); this.solid = new THREE.Mesh(g, this.material(false)); this.clear = new THREE.Mesh(this.clearGeo, this.material(true)); this.clear.renderOrder = 5; this.solid.frustumCulled = this.clear.frustumCulled = false
    this.caps = new THREE.Group(); this.group.add(this.solid, this.clear, this.caps); this.pickMat = this.picker(); this.refresh()
  }
  material(clear) {
    const look = { side: clear ? THREE.FrontSide : THREE.DoubleSide, transparent: clear, depthWrite: !clear }
    const m = LOW ? new THREE.MeshLambertMaterial(look) : new THREE.MeshStandardMaterial({ roughness: .5, metalness: 0, ...look })
    if (LOW) m.defines = { LOWQ: '' }
    m.onBeforeCompile = s => {
      Object.assign(s.uniforms, this.u, { uN: GRAIN })
      // What holds for a whole part is read once for each corner and handed on: reading it for each dot on screen was dear.
      const hand = 'flat varying vec4 vC0;flat varying vec4 vC1;flat varying vec4 vC2;flat varying vec4 vK;'
      s.vertexShader = s.vertexShader.replace('#include <common>', `#include <common>\nattribute float pid;attribute float ao;varying vec3 vP;varying vec3 vW;varying float vAo;varying vec3 vN0;${hand}${READ}`)
        .replace('#include <begin_vertex>', `vec4 t1=pt(pid,1.),t3=pt(pid,3.);vec3 transformed=(position-t3.xyz)*t3.w+t3.xyz+t1.xyz;vP=position;vAo=ao;vN0=normal;vW=transformed;
          vC0=pt(pid,0.);vC1=t1;vC2=pt(pid,2.);float k0=floor(vC2.w+.5);vK=vec4(.5,0.,0.,.1);
          ${KIND_LIST.map((k, i) => `if(k0==${i}.)vK=vec4(${KINDS[k][0].toFixed(3)},${KINDS[k][1].toFixed(3)},${KINDS[k][2].toFixed(1)},${KINDS[k][3].toFixed(3)});`).join('')}`)
      s.fragmentShader = s.fragmentShader.replace('#include <common>', `#include <common>\nuniform vec4 uCut;uniform float uG;uniform float uFocus;varying vec3 vP;varying vec3 vW;varying float vAo;varying vec3 vN0;${hand}${NOISE}`)
        .replace('#include <clipping_planes_fragment>', `vec4 c0=vC0,c1=vC1,c2=vC2;
#ifdef CUT
          if(dot(vW,uCut.xyz)>uCut.w&&fract(c2.w)<.1)discard;
#endif
          float kd=floor(c2.w+.5),rough=vK.x,live=vK.y,gr=vK.z,sss=vK.w;
          vec3 gp=vP*uG;float gn=grain(gp,gr,c2.xyz);`)
        .replace('#include <color_fragment>', `float lift=(gn-.42)*live;diffuseColor.rgb=c0.rgb*(1.+lift*.75);diffuseColor.rgb=mix(diffuseColor.rgb,c0.rgb*c0.rgb*1.15,clamp(live*(n3(gp*.13)-.45),0.,.6));`)
        .replace('#include <roughnessmap_fragment>', `float roughnessFactor=clamp(rough+lift*.25,.08,1.);`)
        .replace('#include <normal_fragment_maps>', `if(kd==${KIND_LIST.indexOf('facet')}.){normal=normalize(cross(dFdx(vViewPosition),dFdy(vViewPosition)))*(gl_FrontFacing?1.:-1.);if(dot(normal,vViewPosition)<0.)normal=-normal;}\n#ifndef LOWQ\n if(gr>.5){float e=.06;vec3 bn=normalize(vN0);float px=length(fwidth(gp));float fade=1.-smoothstep(.25,1.2,px);if(fade>.01){vec3 gd=vec3(grain(gp+vec3(e,0,0),gr,c2.xyz),grain(gp+vec3(0,e,0),gr,c2.xyz),grain(gp+vec3(0,0,e),gr,c2.xyz))-gn;gd-=bn*dot(gd,bn);normal=normalize(normal-normalize(mat3(viewMatrix)*gd+1e-6)*min(length(gd)/e*.16*live*fade,.5));}}\n#endif\n`)
        .replace('#include <aomap_fragment>', `float occ=mix(1.,vAo,.85);reflectedLight.indirectDiffuse*=occ;reflectedLight.indirectSpecular*=occ*occ;reflectedLight.directDiffuse*=mix(1.,occ,.45);reflectedLight.directSpecular*=occ;`)
        .replace('#include <opaque_fragment>', `float fr=pow(1.-clamp(abs(dot(normal,normalize(vViewPosition))),0.,1.),2.4);outgoingLight+=diffuseColor.rgb*fr*sss*1.2;
          outgoingLight=mix(outgoingLight,outgoingLight*.35+vec3(.02),uFocus*(1.-step(.5,c1.w)));if(c1.w>.5){outgoingLight=mix(outgoingLight,vec3(.18,.72,.78),.18+fr*.55);}if(c1.w>1.5){outgoingLight=mix(outgoingLight,vec3(1.,.42,.25),.45);}
          ${clear ? 'diffuseColor.a=clamp(c0.a*(.35+fr*1.6),0.,.96);' : 'diffuseColor.a=1.;'}\n#include <opaque_fragment>`)
    }
    m.customProgramCacheKey = () => 'atlas' + clear
    return m
  }
  picker() {
    return new THREE.ShaderMaterial({ uniforms: this.u, side: THREE.DoubleSide, glslVersion: THREE.GLSL3,
      vertexShader: `in float pid;flat out float vI;out vec3 vW;${READ}void main(){vec4 t1=pt(pid,1.),t3=pt(pid,3.);vec3 p=(position-t3.xyz)*t3.w+t3.xyz+t1.xyz;vI=pid;vW=p;gl_Position=projectionMatrix*modelViewMatrix*vec4(p,1.);}`,
      fragmentShader: `precision highp float;uniform vec4 uCut;flat in float vI;in vec3 vW;out vec4 o;${READ}void main(){if(pt(vI,0.).a<.3)discard;
#ifdef CUT
if(dot(vW,uCut.xyz)>uCut.w&&fract(pt(vI,2.).w)<.1)discard;
#endif
float i=vI+1.;o=vec4(mod(i,256.)/255.,mod(floor(i/256.),256.)/255.,floor(i/65536.)/255.,1.);}` })
  }
  /** Writes what is shown of part [i], or of all. */
  refresh(i) {
    if (i === undefined) { for (let k = 0; k < this.parts.length; k++) this.refresh(k); return }
    const p = this.parts[i]; this.table.set(i, 0, p.color.r, p.color.g, p.color.b, p.hidden ? 0 : p.alpha); this.table.set(i, 1, p.off.x + p.move.x, p.off.y + p.move.y, p.off.z + p.move.z, p.mark ?? 0); this.table.set(i, 2, p.axis.x, p.axis.y, p.axis.z, Math.max(0, KIND_LIST.indexOf(p.kind)) + (p.whole ? .25 : 0)); this.table.set(i, 3, p.mid.x, p.mid.y, p.mid.z, p.scale)
    const a = p.hidden ? 0 : p.alpha, cls = a >= .995 ? 1 : a > .01 ? 2 : 0; if (this.cls[i] !== cls) { this.cls[i] = cls; this.stale = true }
  }
  /** Before a picture: lists what is drawn, the opaque parts and then the see-through ones. Hidden parts cost nothing. */
  prepare() {
    if (!this.stale) return; this.stale = false; const list = this.list.array; let n = 0
    const put = c => { for (const i of this.order) if (this.cls[i] === c) { const p = this.parts[i]; list.set(this.idx.subarray(p.i0, p.i0 + p.idx.length), n); n += p.idx.length } }
    put(1); const solid = n; put(2)
    if (n) { this.list.clearUpdateRanges(); this.list.addUpdateRange(0, n); this.list.needsUpdate = true }
    this.geometry.setDrawRange(0, solid); this.clearGeo.setDrawRange(solid, n - solid); this.pickGeo.setDrawRange(0, n); this.solid.visible = solid > 0; this.clear.visible = n > solid
  }
  /** The test for the cut is only in the program while there is a cut: with it, the card cannot skip what is hidden behind. */
  cutting(on) {
    if (!!this.isCut === on) return; this.isCut = on
    for (const m of [this.solid.material, this.clear.material, this.pickMat]) { m.defines ??= {}; if (on) m.defines.CUT = ''; else delete m.defines.CUT; m.needsUpdate = true }
  }
  /** Moves the cut without closing what it opens: for while a slider is dragged on a weak device. */
  preview(plane) { this.uncap(); this.cutting(!!plane); if (plane) this.u.uCut.value.set(plane.normal.x, plane.normal.y, plane.normal.z, plane.constant) }
  shown(i) { const p = this.parts[i]; return !p.hidden && p.alpha > .01 }
  /** Pulls the parts apart by [k] (0 to 1) from the middle of what is shown. */
  explode(k, how) {
    const c = new THREE.Vector3(); let n = 0; this.parts.forEach((p, i) => { if (this.shown(i)) { c.add(p.mid); n++ } }); if (n) c.divideScalar(n)
    this.parts.forEach((p, i) => { const v = p.mid.clone().sub(c); if (how === 'body') { v.z *= .55; const r = Math.hypot(v.x, v.y); v.multiplyScalar(1 + 40 / (r + 40)) } p.off.copy(v.multiplyScalar(k * (how === 'body' ? .9 : 1.5))); this.refresh(i) })
  }
  dispose() { this.geometry.dispose(); this.clearGeo.dispose(); this.pickGeo.dispose(); this.solid.material.dispose(); this.clear.material.dispose(); this.pickMat.dispose(); this.table.t.dispose(); this.uncap() }
  uncap() { for (const m of [...this.caps.children]) { m.geometry.dispose(); m.material.dispose(); this.caps.remove(m) } }

  /** Moves the corners of part [i]: [f](corner, place) writes the new place. Light, cuts, ruler and picking follow. */
  warp(i, f) {
    const p = this.parts[i], n = p.pos.length, a = p.v0 * 3, P = this.pos, q = [0, 0, 0], A = this.geometry.attributes; let x0 = Infinity, y0 = Infinity, z0 = Infinity, x1 = -Infinity, y1 = -Infinity, z1 = -Infinity
    for (let k = 0; k < n; k += 3) { f(k / 3, q); const [x, y, z] = q; P[a + k] = x; P[a + k + 1] = y; P[a + k + 2] = z; if (x < x0) x0 = x; if (x > x1) x1 = x; if (y < y0) y0 = y; if (y > y1) y1 = y; if (z < z0) z0 = z; if (z > z1) z1 = z }
    this.nor.fill(0, a, a + n); normals(P.subarray(a, a + n), p.idx, this.nor, a, p.crease); p.box.min.set(x0, y0, z0); p.box.max.set(x1, y1, z1); p.box.getCenter(p.mid); p.box.getSize(p.size); this.refresh(i)
    for (const t of [A.position, A.normal]) { t.addUpdateRange(a, n); t.needsUpdate = true }
  }

  /** Where [ray] meets part [i], for the ruler. */
  hit(ray, i) {
    const p = this.parts[i], a = new THREE.Vector3(), b = new THREE.Vector3(), c = new THREE.Vector3(), q = new THREE.Vector3(), cut = this.u.uCut.value; let best = null, bd = Infinity
    const at = (k, v) => v.set(this.pos[3 * k], this.pos[3 * k + 1], this.pos[3 * k + 2]).sub(p.mid).multiplyScalar(p.scale).add(p.mid).add(p.off).add(p.move)
    for (let t = p.i0; t < p.i0 + p.idx.length; t += 3) { if (ray.intersectTriangle(at(this.idx[t], a), at(this.idx[t + 1], b), at(this.idx[t + 2], c), false, q)) { const e = q.distanceToSquared(ray.origin); if (e < bd && (p.whole || q.x * cut.x + q.y * cut.y + q.z * cut.z <= cut.w)) { bd = e; best = q.clone() } } }
    return best
  }

  /** Cuts everything beyond the plane away and closes what was opened. Returns the area of each cut face. */
  cut(plane) {
    this.uncap(); this.cutting(!!plane); if (!plane) { this.u.uCut.value.set(0, 0, 0, 1e9); return [] }
    const { normal: n, constant: w } = plane; this.u.uCut.value.set(n.x, n.y, n.z, w); const faces = []
    const ux = Math.abs(n.x) < .8 ? new THREE.Vector3(1, 0, 0) : new THREE.Vector3(0, 1, 0), U = ux.cross(n).normalize(), V = n.clone().cross(U)
    this.parts.forEach((p, i) => {
      if (!this.shown(i) || p.open || p.whole || p.sys === 'skin') return
      const s = p.scale, ox = p.off.x + p.move.x + p.mid.x * (1 - s), oy = p.off.y + p.move.y + p.mid.y * (1 - s), oz = p.off.z + p.move.z + p.mid.z * (1 - s), c = w - (n.x * ox + n.y * oy + n.z * oz)
      const e = p.size, far = (Math.abs(n.x) * e.x + Math.abs(n.y) * e.y + Math.abs(n.z) * e.z) / 2; if (Math.abs(p.mid.dot(n) - c / s) > far) return
      const loops = slice(this.pos, this.idx, p, n, c / s).map(l => l.map(q => new THREE.Vector3(q[0] * s + ox, q[1] * s + oy, q[2] * s + oz))); if (!loops.length) return
      const f = fill(loops, U, V); if (f) faces.push({ i, ...f })
    })
    // What lies inside something else is drawn on top of it: the smaller face wins.
    faces.sort((a, b) => b.area - a.area); const eps = this.radius * 2e-5
    faces.forEach((f, k) => {
      const p = this.parts[f.i], g = new THREE.BufferGeometry(), m = f.pos, sh = Math.min(k, 60) * eps + eps; for (let q = 0; q < m.length; q += 3) { m[q] += n.x * sh; m[q + 1] += n.y * sh; m[q + 2] += n.z * sh }
      g.setAttribute('position', new THREE.BufferAttribute(m, 3)); g.setIndex(f.idx); const nn = new Float32Array(m.length); for (let q = 0; q < nn.length; q += 3) { nn[q] = n.x; nn[q + 1] = n.y; nn[q + 2] = n.z } g.setAttribute('normal', new THREE.BufferAttribute(nn, 3))
      const col = (p.inside ? new THREE.Color(p.inside) : p.color.clone().lerp(new THREE.Color(p.kind === 'bone' ? '#d9b48c' : '#ffffff'), p.kind === 'bone' ? .45 : .12)), look = { color: col, side: THREE.DoubleSide, transparent: p.alpha < 1, opacity: Math.min(1, p.alpha + .25) }, mat = LOW ? new THREE.MeshLambertMaterial(look) : new THREE.MeshStandardMaterial({ roughness: .75, ...look }), G = this.u.uG
      mat.onBeforeCompile = s2 => { s2.uniforms.uG = G; s2.uniforms.uN = GRAIN; s2.vertexShader = s2.vertexShader.replace('#include <common>', '#include <common>\nvarying vec3 vQ;').replace('#include <begin_vertex>', '#include <begin_vertex>\nvQ=position;'); s2.fragmentShader = s2.fragmentShader.replace('#include <common>', `#include <common>\nvarying vec3 vQ;uniform float uG;${NOISE}`).replace('#include <color_fragment>', `diffuseColor.rgb*=.8+fb(vQ*uG*${p.kind === 'bone' ? '3.' : '1.4'})*.42;`) }
      mat.customProgramCacheKey = () => 'cap' + (p.kind === 'bone'); const mesh = new THREE.Mesh(g, mat); mesh.renderOrder = p.alpha < 1 ? 6 : 1; mesh.userData.part = f.i; this.caps.add(mesh)
    })
    return faces.map(f => ({ part: f.i, area: f.area, loops: f.loops }))
  }
}

/** Smooth normals; with [crease] (cosine) hard edges need separate corners, which the makers of such parts give themselves. */
export function normals(P, I, out, o = 0) {
  const n = P.length / 3; for (let t = 0; t < I.length; t += 3) {
    const a = 3 * I[t], b = 3 * I[t + 1], c = 3 * I[t + 2], ux = P[b] - P[a], uy = P[b + 1] - P[a + 1], uz = P[b + 2] - P[a + 2], vx = P[c] - P[a], vy = P[c + 1] - P[a + 1], vz = P[c + 2] - P[a + 2], x = uy * vz - uz * vy, y = uz * vx - ux * vz, z = ux * vy - uy * vx
    for (const v of [a, b, c]) { out[o + v] += x; out[o + v + 1] += y; out[o + v + 2] += z }
  }
  for (let i = 0; i < n; i++) { const k = o + 3 * i, l = Math.hypot(out[k], out[k + 1], out[k + 2]) || 1; out[k] /= l; out[k + 1] /= l; out[k + 2] /= l }
}
/** The direction a part is longest in: its fibres run that way. */
function longest(P) {
  const n = P.length / 3, st = Math.max(1, Math.floor(n / 400)); let mx = 0, my = 0, mz = 0, k = 0; for (let i = 0; i < n; i += st) { mx += P[3 * i]; my += P[3 * i + 1]; mz += P[3 * i + 2]; k++ } mx /= k; my /= k; mz /= k
  const C = [0, 0, 0, 0, 0, 0]; for (let i = 0; i < n; i += st) { const x = P[3 * i] - mx, y = P[3 * i + 1] - my, z = P[3 * i + 2] - mz; C[0] += x * x; C[1] += x * y; C[2] += x * z; C[3] += y * y; C[4] += y * z; C[5] += z * z }
  const v = new THREE.Vector3(.3, .5, .81); for (let i = 0; i < 24; i++) { v.set(C[0] * v.x + C[1] * v.y + C[2] * v.z, C[1] * v.x + C[3] * v.y + C[4] * v.z, C[2] * v.x + C[4] * v.y + C[5] * v.z).normalize() } return isFinite(v.x) && v.lengthSq() > .5 ? v : new THREE.Vector3(0, 0, 1)
}

/** The lines in which a plane crosses a part, joined into rings through the edges they share. */
function slice(P, I, p, n, w) {
  const side = k => P[3 * k] * n.x + P[3 * k + 1] * n.y + P[3 * k + 2] * n.z - w, link = new Map(), pt = new Map(), D = new Float64Array(p.pos.length / 3); for (let k = 0; k < D.length; k++) { const d = side(k + p.v0); D[k] = d === 0 ? 1e-9 : d }
  const cross = (a, b) => { const k = a < b ? a * 16777216 + b : b * 16777216 + a; if (!pt.has(k)) { const da = D[a - p.v0], t = da / (da - D[b - p.v0]); pt.set(k, [P[3 * a] + (P[3 * b] - P[3 * a]) * t, P[3 * a + 1] + (P[3 * b + 1] - P[3 * a + 1]) * t, P[3 * a + 2] + (P[3 * b + 2] - P[3 * a + 2]) * t]) } return k }
  for (let t = p.i0; t < p.i0 + p.idx.length; t += 3) {
    const v = [I[t], I[t + 1], I[t + 2]], s = v.map(k => D[k - p.v0] > 0), c = s[0] + s[1] + s[2]; if (c === 0 || c === 3) continue
    const e = []; for (let k = 0; k < 3; k++) if (s[k] !== s[(k + 1) % 3]) e.push(cross(v[k], v[(k + 1) % 3])); if (e.length === 2) for (const [a, b] of [[e[0], e[1]], [e[1], e[0]]]) { const l = link.get(a); if (l) l.push(b); else link.set(a, [b]) }
  }
  const out = [], done = new Set(); for (const start of link.keys()) { if (done.has(start)) continue; const ring = [start]; done.add(start); let at = start; while (true) { const nx = link.get(at).find(k => !done.has(k)); if (nx === undefined) break; done.add(nx); ring.push(nx); at = nx } if (ring.length > 2) out.push(ring.map(k => pt.get(k))) }
  return out
}
/** Closes rings to a face; a ring inside another is a hole, one inside a hole is solid again. */
function fill(loops, U, V) {
  const R = loops.map(l => { const q = l.map(v => new THREE.Vector2(v.dot(U), v.dot(V))); let a = THREE.ShapeUtils.area(q); if (a < 0) { q.reverse(); l = l.slice().reverse(); a = -a } return { q, l, a } }).filter(r => r.a > 1e-10).sort((a, b) => b.a - a.a); if (!R.length) return null
  const inside = (p, q) => { let c = false; for (let i = 0, j = q.length - 1; i < q.length; j = i++) if ((q[i].y > p.y) !== (q[j].y > p.y) && p.x < (q[j].x - q[i].x) * (p.y - q[i].y) / (q[j].y - q[i].y) + q[i].x) c = !c; return c }
  R.forEach((r, i) => { r.up = []; for (let j = 0; j < i; j++) if (inside(r.q[0], R[j].q)) r.up.push(j); r.deep = r.up.length })
  const pos = [], idx = []; let area = 0; R.forEach((r, i) => {
    if (r.deep % 2) return; const holes = R.filter((h, j) => j > i && h.deep === r.deep + 1 && h.up.includes(i)); let tri = []; try { tri = THREE.ShapeUtils.triangulateShape(r.q, holes.map(h => h.q)) } catch { return }
    const o = pos.length / 3; for (const l of [r.l, ...holes.map(h => h.l)]) for (const v of l) pos.push(v.x, v.y, v.z); for (const t of tri) idx.push(o + t[0], o + t[1], o + t[2]); area += r.a - holes.reduce((s, h) => s + h.a, 0)
  }); return idx.length ? { pos: new Float32Array(pos), idx, area, loops: R.map(r => r.l) } : null
}

/** The window onto a model: light, camera, turning, picking. */
export class Stage {
  constructor(canvas) {
    this.canvas = canvas; const r = this.renderer = new THREE.WebGLRenderer({ canvas, antialias: true, alpha: true, powerPreference: 'high-performance', preserveDrawingBuffer: false }); r.outputColorSpace = THREE.SRGBColorSpace; r.toneMapping = THREE.ACESFilmicToneMapping; r.toneMappingExposure = 1.08
    this.scene = new THREE.Scene(); this.camera = new THREE.PerspectiveCamera(32, 1, .01, 1000); this.camera.up.set(0, 0, 1); this.target = new THREE.Vector3(); this.az = .5; this.el = .12; this.dist = 5; this.vaz = this.vel = 0; this.want = null; this.spin = false; this.dirty = true; this.ticks = new Set(); this.set = null; this.extra = new THREE.Group(); this.scene.add(this.extra)
    this.rig = new THREE.Group(); const L = (c, i, x, y, z) => { const l = new THREE.DirectionalLight(c, i); l.position.set(x, y, z); this.rig.add(l) }; L('#fff2e0', 2.5, 2.2, 3, 4); L('#9fc4ff', 1.1, -4, .5, 1.5); L('#ffd9c0', 1.3, .5, 1.5, -4); this.scene.add(this.rig, new THREE.HemisphereLight('#dfe9ff', '#5b4a42', LOW ? 1.5 : .55)); if (!LOW) { this.scene.environment = this.studio(); this.scene.environmentIntensity = .55 }
    this.pickRT = new THREE.WebGLRenderTarget(1, 1); this.mapRT = new THREE.WebGLRenderTarget(160, 160); this.hands(); this.last = 0; const loop = t => { requestAnimationFrame(loop); this.frame(t) }; requestAnimationFrame(loop)
  }
  /** Waits until the graphics card can draw the model, without holding up the page. */
  async warm() { try { await this.renderer.compileAsync(this.scene, this.camera) } catch { /* then it happens at the first picture */ } }
  /** Soft boxes of light around the model, for reflections on wet and smooth surfaces. */
  studio() {
    const s = new THREE.Scene(), box = (c, i, x, y, z, w, h) => { const m = new THREE.Mesh(new THREE.PlaneGeometry(w, h), new THREE.MeshBasicMaterial({ color: new THREE.Color(c).multiplyScalar(i), side: THREE.DoubleSide })); m.position.set(x, y, z); m.lookAt(0, 0, 0); s.add(m) }
    s.background = new THREE.Color('#23262d'); box('#ffffff', 7, 0, 0, 8, 7, 7); box('#fff0dc', 5, 7, -3, 3, 3, 6); box('#cfe2ff', 3.5, -7, -2, 1, 3, 7); box('#ffffff', 1.4, 0, 8, 1, 9, 3); const g = new THREE.PMREMGenerator(this.renderer), t = g.fromScene(s, .035).texture; g.dispose(); return t
  }
  show(set, view) { if (this.set) { this.scene.remove(this.set.group); this.set.dispose() } this.extra.clear(); this.set = set; this.scene.add(set.group); this.home = view ?? {}; this.reset(true) }
  reset(now) { const h = this.home ?? {}; this.goto({ target: h.target ? new THREE.Vector3(...h.target) : this.set.center.clone(), dist: this.fitDist(h.radius ?? this.set.radius) * (h.zoom ?? 1), az: h.az ?? .5, el: h.el ?? .12 }, now) }
  fitDist(r) { const v = this.camera.fov * Math.PI / 360, a = this.camera.aspect; return r / Math.sin(Math.min(v, Math.atan(Math.tan(v) * a))) * (this.air ?? 1.1) }
  goto(w, now) { const turn = w.az === undefined ? 0 : Math.round((this.az - w.az) / (2 * Math.PI)) * 2 * Math.PI; const g = { target: w.target ?? this.target.clone(), dist: w.dist ?? this.dist, az: w.az === undefined ? this.az : w.az + turn, el: w.el ?? this.el }; this.vaz = this.vel = 0; if (now) { this.target.copy(g.target); this.dist = g.dist; this.az = g.az; this.el = g.el; this.want = null } else this.want = g; this.dirty = true }
  focus(i) { const p = this.set.parts[i]; this.goto({ target: p.mid.clone().add(p.off).add(p.move), dist: Math.max(this.fitDist(p.size.length() / 2) * 1.7, this.set.radius * .12) }) }
  resize(w, h, dpr) { this.w = w; this.h = h; this.sharp = Math.min(dpr, LOW ? 1.5 : 2); this.coarse = false; this.renderer.setPixelRatio(this.sharp); this.renderer.setSize(w, h, false); this.camera.aspect = w / h; this.camera.updateProjectionMatrix(); this.dirty = true }
  place() { const c = Math.cos(this.el); this.camera.position.set(this.target.x + this.dist * c * Math.sin(this.az), this.target.y - this.dist * c * Math.cos(this.az), this.target.z + this.dist * Math.sin(this.el)); this.camera.lookAt(this.target); const s = this.set ? this.set.radius : 1; this.camera.near = Math.max(this.dist / 400, s * .002); this.camera.far = this.dist + s * 12; this.shift || this.lift ? this.camera.setViewOffset(this.w, this.h, this.shift ?? 0, this.lift ?? 0, this.w, this.h) : this.camera.clearViewOffset(); this.camera.updateProjectionMatrix(); this.rig.quaternion.copy(this.camera.quaternion) }
  frame(t) {
    // What moves by itself needs no more than 30 pictures a second on a phone; a finger on the model gets them all.
    if (LOW && !this.held && t - this.last < 30) return
    const dt = Math.min(.05, (t - this.last) / 1000 || 0); this.last = t; let move = false
    if (this.want) { const k = 1 - Math.exp(-dt * 7), g = this.want; this.target.lerp(g.target, k); this.dist += (g.dist - this.dist) * k; this.az += (g.az - this.az) * k; this.el += (g.el - this.el) * k; if (this.target.distanceTo(g.target) < this.dist * 1e-3 && Math.abs(g.dist - this.dist) < this.dist * 2e-3 && Math.abs(g.az - this.az) < 2e-3) this.want = null; move = true }
    if (!this.held && (Math.abs(this.vaz) > .01 || Math.abs(this.vel) > .01)) { this.az += this.vaz * dt; this.turnEl(this.vel * dt); const f = Math.exp(-dt * 4); this.vaz *= f; this.vel *= f; move = true }
    if (this.spin && !this.held) { this.az += dt * .35; move = true }
    for (const f of this.ticks) if (f(dt, t / 1000) !== false) move = true
    // On a phone the model is drawn with fewer dots while it moves, and sharp again as soon as it rests.
    if (LOW && this.sharp > 1) { const rough = move && (this.held || this.spin || !!this.want || Math.abs(this.vaz) > .01 || Math.abs(this.vel) > .01); if (rough !== this.coarse) { this.coarse = rough; this.renderer.setPixelRatio(rough ? 1 : this.sharp); this.dirty = true } }
    if (move || this.dirty) { this.dirty = false; this.draw(); this.onframe?.() }
  }
  turnEl(d) { this.el = Math.max(-1.5, Math.min(1.5, this.el + d)) }
  draw() { this.place(); if (this.set) { this.set.prepare(); this.renderer.render(this.scene, this.camera) } }
  /** Which part is under a point of the canvas, or -1. */
  pick(x, y) {
    if (!this.set) return -1; this.place(); const c = this.camera, d = 1; c.setViewOffset(this.w, this.h, x + (this.shift ?? 0), y + (this.lift ?? 0), d, d); const m = this.ids(this.pickRT); this.place(); if (m[3] === 0) return -1; return m[0] + m[1] * 256 + m[2] * 65536 - 1
  }
  ids(rt) { const r = this.renderer, s = this.set, buf = new Uint8Array(rt.width * rt.height * 4), cl = r.getClearAlpha(), tm = r.toneMapping; const sc = this._pick ??= new THREE.Scene(); sc.clear(); s.prepare(); const m = new THREE.Mesh(s.pickGeo, s.pickMat); m.frustumCulled = false; sc.add(m); r.toneMapping = THREE.NoToneMapping; r.setRenderTarget(rt); r.setClearAlpha(0); r.clear(); r.render(sc, this.camera); r.readRenderTargetPixels(rt, 0, 0, rt.width, rt.height, buf); r.setRenderTarget(null); r.setClearAlpha(cl); r.toneMapping = tm; this.dirty = true; return buf }
  /** What can be seen right now: for each part how many of 160 x 160 spots and where. For labels and the quiz. */
  seen() { this.place(); const b = this.ids(this.mapRT), m = new Map(), n = 160; for (let y = 0; y < n; y++) for (let x = 0; x < n; x++) { const o = (y * n + x) * 4; if (!b[o + 3]) continue; const i = b[o] + b[o + 1] * 256 + b[o + 2] * 65536 - 1, e = m.get(i) ?? { n: 0, x: 0, y: 0, at: [] }; e.n++; e.x += x; e.y += n - 1 - y; e.at.push(x, n - 1 - y); m.set(i, e) } return [...m].map(([i, e]) => { const cx = e.x / e.n, cy = e.y / e.n; let bx = 0, by = 0, bd = 1e9; for (let k = 0; k < e.at.length; k += 2) { const d = (e.at[k] - cx) ** 2 + (e.at[k + 1] - cy) ** 2; if (d < bd) { bd = d; bx = e.at[k]; by = e.at[k + 1] } } return { i, n: e.n, x: (bx + .5) / n * this.w, y: (by + .5) / n * this.h } }).sort((a, b2) => b2.n - a.n) }
  ray(x, y) { this.place(); const v = new THREE.Vector3(x / this.w * 2 - 1, 1 - y / this.h * 2, .5).unproject(this.camera); return new THREE.Ray(this.camera.position.clone(), v.sub(this.camera.position).normalize()) }
  project(v) { const q = v.clone().project(this.camera); return { x: (q.x + 1) / 2 * this.w, y: (1 - q.y) / 2 * this.h, behind: q.z > 1 } }
  /** A picture of the view at [k] times its size, with nothing behind it or on [paper]. */
  photo(k = 2, paper) { const r = this.renderer, pr = r.getPixelRatio(), bg = this.scene.background; if (paper) this.scene.background = new THREE.Color(paper); r.setPixelRatio(Math.min(k, 2600 / Math.max(this.w, this.h))); this.draw(); const c = document.createElement('canvas'); c.width = this.canvas.width; c.height = this.canvas.height; c.getContext('2d').drawImage(this.canvas, 0, 0); r.setPixelRatio(pr); this.scene.background = bg; this.draw(); return c }

  /** Mouse, pen and fingers: one turns, two (or the right button) move, pinch and wheel zoom, a tap picks. */
  hands() {
    const c = this.canvas, P = new Map(); let moved = 0, t0 = 0, lastTap = 0, pinch = 0, mid = null, long = 0; c.style.touchAction = 'none'
    const zoom = (f, x, y) => { const d = Math.max(this.set.radius * .02, Math.min(this.set.radius * 14, this.dist * f)), k = 1 - d / this.dist; if (x !== undefined) { const s = 2 * this.dist * Math.tan(this.camera.fov * Math.PI / 360) / this.h, r = new THREE.Vector3().setFromMatrixColumn(this.camera.matrixWorld, 0), u = new THREE.Vector3().setFromMatrixColumn(this.camera.matrixWorld, 1); this.target.addScaledVector(r, (x - this.w / 2) * s * k).addScaledVector(u, -(y - this.h / 2) * s * k) } this.dist = d; this.want = null; this.dirty = true }
    const pan = (dx, dy) => { const s = 2 * this.dist * Math.tan(this.camera.fov * Math.PI / 360) / this.h, r = new THREE.Vector3().setFromMatrixColumn(this.camera.matrixWorld, 0), u = new THREE.Vector3().setFromMatrixColumn(this.camera.matrixWorld, 1); this.target.addScaledVector(r, -dx * s).addScaledVector(u, dy * s); this.want = null; this.dirty = true }
    const at = e => { const b = c.getBoundingClientRect(); return [e.clientX - b.left, e.clientY - b.top] }
    c.addEventListener('pointerdown', e => { c.setPointerCapture(e.pointerId); const [x, y] = at(e); P.set(e.pointerId, { x, y, b: e.button }); this.held = true; this.want = null; this.vaz = this.vel = 0; if (P.size === 1) { moved = 0; t0 = performance.now(); clearTimeout(long); long = setTimeout(() => { if (moved < 6 && P.size === 1) { moved = 99; this.onlong?.(x, y) } }, 550) } else { clearTimeout(long); moved = 99; const [a, b] = [...P.values()]; pinch = Math.hypot(a.x - b.x, a.y - b.y); mid = [(a.x + b.x) / 2, (a.y + b.y) / 2] } })
    c.addEventListener('pointermove', e => {
      const q = P.get(e.pointerId), [x, y] = at(e); if (!q) { this.onhover?.(x, y); return } const dx = x - q.x, dy = y - q.y; q.x = x; q.y = y; moved += Math.abs(dx) + Math.abs(dy)
      if (P.size === 1) { if (moved < 5) return; if (this.ondrag?.(dx, dy, x, y)) { this.dirty = true; return } if (q.b === 2 || q.b === 1 || e.shiftKey) pan(dx, dy); else { const k = 5 / Math.min(this.w, this.h); this.az -= dx * k; this.turnEl(dy * k); const n = performance.now(), g = Math.max(8, n - (this._t ?? n)); this._t = n; this.vaz = this.vaz * .6 - dx * k / g * 400; this.vel = this.vel * .6 + dy * k / g * 400; this.dirty = true } }
      else if (P.size === 2) { const [a, b] = [...P.values()], d = Math.hypot(a.x - b.x, a.y - b.y), m = [(a.x + b.x) / 2, (a.y + b.y) / 2]; zoom(pinch / Math.max(d, 1), m[0], m[1]); pan(m[0] - mid[0], m[1] - mid[1]); pinch = d; mid = m }
    })
    const up = e => { const q = P.get(e.pointerId); P.delete(e.pointerId); clearTimeout(long); if (P.size === 0) { this.held = false; if (performance.now() - (this._t ?? 0) > 80) this.vaz = this.vel = 0; this.ondrop?.() } if (q && P.size === 0 && moved < 6 && e.type === 'pointerup' && q.b !== 1) { const n = performance.now(); if (q.b === 2) this.onlong?.(q.x, q.y); else if (n - lastTap < 320) { lastTap = 0; this.ondouble?.(q.x, q.y) } else { lastTap = n; this.ontap?.(q.x, q.y) } } }
    c.addEventListener('pointerup', up); c.addEventListener('pointercancel', up); c.addEventListener('contextmenu', e => e.preventDefault()); c.addEventListener('wheel', e => { e.preventDefault(); const [x, y] = at(e); zoom(Math.exp(Math.max(-60, Math.min(60, e.deltaY * (e.deltaMode ? 16 : 1))) * .0022), x, y) }, { passive: false }); this.zoom = zoom
  }
}
export { THREE }
