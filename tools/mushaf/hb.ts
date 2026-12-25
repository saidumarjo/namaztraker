// A small wrapper over HarfBuzz (hb.wasm, plain exports): only what the line code needs.
import { readFileSync } from "node:fs";
const dir = import.meta.dir + "/";
const inst = new WebAssembly.Instance(new WebAssembly.Module(readFileSync(dir + "hb.wasm")), {
  wasi_snapshot_preview1: { proc_exit() { throw new Error("exit"); } },
  env: { _emscripten_runtime_keepalive_clear() {}, _abort_js() { throw new Error("abort"); }, _setitimer_js() { return 0; },
    emscripten_resize_heap(n: number) { try { x.memory.grow(Math.ceil((n - x.memory.buffer.byteLength) / 65536)); return 1; } catch { return 0; } } },
});
const x = inst.exports as any; x.__wasm_call_ctors();
const u8 = () => new Uint8Array(x.memory.buffer), u32 = () => new Uint32Array(x.memory.buffer), i32 = () => new Int32Array(x.memory.buffer);
const tag = (s: string) => ((s.charCodeAt(0) << 24) | (s.charCodeAt(1) << 16) | (s.charCodeAt(2) << 8) | s.charCodeAt(3)) >>> 0;
const ascii = (s: string) => { const p = x.malloc(s.length + 1), m = u8(); for (let i = 0; i < s.length; i++) m[p + i] = s.charCodeAt(i); m[p + s.length] = 0; return p; };
export const hb = { arabScript: x.hb_script_from_string(ascii("Arab"), -1), arabLanguage: x.hb_language_from_string(ascii("ar"), -1) } as any;
export interface HBFeature { tag: string; value: number; start: number; end: number }
export class HarfBuzzFont {
  ptr: number; unitsPerEM: number;
  constructor(file: string) {
    const d = readFileSync(file), p = x.malloc(d.length); u8().set(d, p);
    const blob = x.hb_blob_create(p, d.length, 2, 0, 0), face = x.hb_face_create(blob, 0);
    this.unitsPerEM = x.hb_face_get_upem(face); this.ptr = x.hb_font_create(face);
  }
}
export class HarfBuzzBuffer {
  ptr = x.hb_buffer_create();
  addText(t: string) { const p = x.malloc(t.length * 2 + 2), w = new Uint16Array(x.memory.buffer, p, t.length); for (let i = 0; i < t.length; i++) w[i] = t.charCodeAt(i); x.hb_buffer_add_utf16(this.ptr, p, t.length, 0, t.length); x.free(p); }
  setDirection(d: string) { x.hb_buffer_set_direction(this.ptr, d === "rtl" ? 5 : 4); }
  setLanguage(l: number) { x.hb_buffer_set_language(this.ptr, l); }
  setScript(s: number) { x.hb_buffer_set_script(this.ptr, s); }
  setClusterLevel(n: number) { x.hb_buffer_set_cluster_level(this.ptr, n); }
  guess() { x.hb_buffer_guess_segment_properties(this.ptr); }
  shape(f: HarfBuzzFont, feats?: HBFeature[] | null) {
    const n = feats?.length || 0, p = n ? x.malloc(16 * n) : 0; if (n) { const m = u32(); feats!.forEach((q, i) => { m[p / 4 + i * 4] = tag(q.tag); m[p / 4 + i * 4 + 1] = q.value; m[p / 4 + i * 4 + 2] = q.start; m[p / 4 + i * 4 + 3] = q.end >>> 0; }); }
    x.hb_shape(f.ptr, this.ptr, p, n); if (p) x.free(p); return this.json();
  }
  json() {
    const n = x.hb_buffer_get_length(this.ptr), a = x.hb_buffer_get_glyph_infos(this.ptr, 0) / 4, b = x.hb_buffer_get_glyph_positions(this.ptr, 0) / 4, m = u32(), s = i32(), r: any[] = [];
    for (let i = 0; i < n; i++) r.push({ GlyphId: m[a + i * 5], Cluster: m[a + i * 5 + 2], XAdvance: s[b + i * 5], YAdvance: s[b + i * 5 + 1], XOffset: s[b + i * 5 + 2], YOffset: s[b + i * 5 + 3] });
    return r;
  }
  destroy() { x.hb_buffer_destroy(this.ptr); }
}
export function getWidth(t: string, f: HarfBuzzFont, size: number, feats: HBFeature[] | null) { const b = new HarfBuzzBuffer(); b.addText(t); b.guess(); const r = b.shape(f, feats); b.destroy(); return r.reduce((a, g) => a + g.XAdvance, 0) * size / f.unitsPerEM; }
