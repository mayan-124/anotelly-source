// Keeps the student's own 3D files on this device, in the storage of the atlas page.
const MOST = 24, LARGEST = 120e6
let db; const open = () => db ??= new Promise((ok, no) => { const r = indexedDB.open('models', 1); r.onupgradeneeded = () => { r.result.createObjectStore('list', { keyPath: 'key' }); r.result.createObjectStore('files') }; r.onsuccess = () => ok(r.result); r.onerror = () => { db = undefined; no(r.error) } })
const run = async (mode, f) => { const d = await open(); return new Promise((ok, no) => { const t = d.transaction(['list', 'files'], mode), r = f(t.objectStore('list'), t.objectStore('files')); t.oncomplete = () => ok(r?.result); t.onerror = t.onabort = () => no(t.error) }) }
/** The kept models, the newest first; empty when nothing can be kept here. */
export const list = async () => { try { return (await run('readonly', l => l.getAll())).sort((a, b) => b.at - a.at) } catch { return [] } }
export const keyOf = async buf => [...new Uint8Array(await crypto.subtle.digest('SHA-256', buf))].slice(0, 10).map(b => b.toString(16).padStart(2, '0')).join('')
/** Keeps a file. Says why when it does not. */
export async function keep(key, name, buf, thumb) { const have = await list(); if (buf.byteLength > LARGEST) return 'It is too large to be kept for next time.'; if (have.length >= MOST && !have.some(m => m.key === key)) return `${MOST} models are kept already. Remove one to keep this too.`; try { await run('readwrite', (l, f) => { l.put({ key, name, size: buf.byteLength, at: Date.now(), thumb }); f.put(buf, key) }); return null } catch { return 'There is no room to keep it for next time.' } }
export const file = async key => { try { return await run('readonly', (l, f) => f.get(key)) } catch { return undefined } }
export const forget = key => run('readwrite', (l, f) => { l.delete(key); f.delete(key) })
