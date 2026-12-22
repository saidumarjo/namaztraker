// Runs the built engine in Chrome on real recitations, as the app does, and prints what it finds.
import { chromium } from "playwright-core";
import { createServer } from "node:http";
import { readFileSync, writeFileSync, appendFileSync, existsSync } from "node:fs";
import { execFileSync } from "node:child_process";
import { fileURLToPath } from "node:url";

const assets = fileURLToPath(new URL("../../app/src/main/assets/", import.meta.url));
const pad = (n) => String(n).padStart(3, "0");
async function clip(reciter, s, a) {
  const f = `/tmp/${reciter}-${pad(s)}${pad(a)}`;
  if (!existsSync(f + ".f32")) {
    const r = await fetch(`https://everyayah.com/data/${reciter}/${pad(s)}${pad(a)}.mp3`);
    if (!r.ok) throw new Error(`${r.status} ${reciter} ${s}:${a}`);
    writeFileSync(f + ".mp3", Buffer.from(await r.arrayBuffer()));
    execFileSync("ffmpeg", ["-loglevel", "error", "-y", "-i", f + ".mp3", "-ar", "16000", "-ac", "1", "-f", "f32le", f + ".f32"]);
  }
  return readFileSync(f + ".f32");
}
const R1 = "Husary_128kbps", R2 = "Minshawy_Murattal_128kbps";
// [name, passage, ayahs played, expected finding or null]
const cases = [
  ["Fatiha, clean, Husary", [1, 1, 7], [1, 2, 3, 4, 5, 6, 7].map((a) => [R1, 1, a]), null],
  ["Fatiha, clean, Minshawi", [1, 1, 7], [1, 2, 3, 4, 5, 6, 7].map((a) => [R2, 1, a]), null],
  ["Ikhlas, clean", [112, 1, 4], [1, 2, 3, 4].map((a) => [R1, 112, a]), null],
  ["Fatiha without ayah 4", [1, 1, 7], [1, 2, 3, 5, 6, 7].map((a) => [R1, 1, a]), 4],
  ["Asr without ayah 2", [103, 1, 3], [1, 3].map((a) => [R1, 103, a]), 2],
  ["Kafirun, ayah 4 replaced by 109:2", [109, 1, 6], [[1], [2], [3], [2], [5], [6]].map(([a]) => [R1, 109, a]), 4],
  ["Falaq, ayah 3 replaced by 114:4", [113, 1, 5], [[R1, 113, 1], [R1, 113, 2], [R1, 114, 4], [R1, 113, 4], [R1, 113, 5]], 3],
];
const types = { js: "text/javascript", json: "application/json", wasm: "application/wasm", html: "text/html" };
const srv = createServer((q, r) => {
  const p = q.url.split("?")[0];
  if (p === "/") return r.writeHead(200, { "content-type": "text/html" }).end("<!doctype html>");
  if (p.includes("..") || !existsSync(assets + p.slice(1))) return r.writeHead(404).end();
  r.writeHead(200, { "content-type": types[p.split(".").pop()] ?? "application/octet-stream" }).end(readFileSync(assets + p.slice(1)));
}).listen(8124);
const b = await chromium.launch({ channel: "chrome" });
const p = await b.newPage();
p.on("console", (m) => console.log("page:", m.text()));
await p.goto("http://localhost:8124/");
const info = await p.evaluate(async () => {
  const m = await import("/qiroat/engine.js"), t0 = performance.now();
  window.T = await m.createTilawa({ tier: "lite", telemetry: false, reference: await (await fetch("/qiroat/ref-v3.json")).json(),
    wasmPaths: { wasm: location.origin + "/qiroat/ort-wasm-simd-threaded.wasm" } });
  return { ...window.T.model, loadMs: Math.round(performance.now() - t0) };
});
const lines = ["## Санҷиши қироат", "", `Model ${info.id}, tajweed ${info.wordVerifier?.id ?? "MISSING"}, load ${info.loadMs} ms`, "", "| Case | Result | Found | Speed |", "|---|---|---|---|"];
let bad = info.wordVerifier ? 0 : 1;
for (const [name, [s, a, z], play, want] of cases) {
  const gap = Buffer.alloc(16000 * 4 * 0.4), pcm = Buffer.concat([gap, ...(await Promise.all(play.map((c) => clip(...c)))).flatMap((x) => [x, gap])]);
  const r = await p.evaluate(async ([s, a, z, b64]) => {
    const u = Uint8Array.from(atob(b64), (c) => c.charCodeAt(0)), x = new Float32Array(u.buffer), ses = window.T.startMemorization({ surah: s, fromAyah: a, toAyah: z }, { pronunciation: true });
    const ev = new Map(); ses.subscribe((e) => e.type === "checker" && ev.set(e.id, e));
    const t0 = performance.now(); for (let i = 0; i < x.length; i += 4800) await ses.pushAudio(x.subarray(i, i + 4800), 16000); await ses.end();
    const ms = performance.now() - t0; ses.dispose();
    return { f: [...ev.values()].filter((e) => e.state === "confirmed" || e.state === "uncertain").map((e) => [e.state, e.errorClass, e.location.ayah, e.location.word, e.expected, e.observed]), x: ms / (x.length / 16) };
  }, [s, a, z, pcm.toString("base64")]);
  const conf = r.f.filter((e) => e[0] === "confirmed"), words = conf.filter((e) => /word|passage|vowel|consonant/.test(e[1])),
    ok = want === null ? words.length === 0 : words.some((e) => e[2] === want);
  if (!ok) bad++;
  lines.push(`| ${name} | ${ok ? "OK" : "DIFFERENT"} | ${r.f.map((e) => e.map((v) => String(v ?? "").replaceAll("|", "/")).join(" ")).join("; ") || "nothing"} | ${r.x.toFixed(2)}x |`);
}
await b.close(); srv.close();
console.log(lines.join("\n"));
if (process.env.GITHUB_STEP_SUMMARY) appendFileSync(process.env.GITHUB_STEP_SUMMARY, lines.join("\n") + "\n");
process.exit(bad ? 1 : 0);
