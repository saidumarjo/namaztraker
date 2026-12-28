// Asks the audio sites for a few files of every reciter in the app; the table goes to the run's summary.
import { readFileSync, appendFileSync } from "node:fs";
import { fileURLToPath } from "node:url";

const html = readFileSync(fileURLToPath(new URL("../../app/src/main/assets/index.html", import.meta.url)), "utf8");
const EA = "https://everyayah.com/data/", MQ = "https://cdn.mp3quran.net/audio/";
const list = new Function("EA", "MQ", "$t", "return " + /const QORI=(\[\[[\s\S]*?\]\]);/.exec(html)[1])(EA, MQ, (x) => x);
const three = (n) => String(n).padStart(3, "0");
const has = async (u) => {
  for (let i = 0; i < 3; i++) {
    try {
      const r = await fetch(u, { method: "HEAD", signal: AbortSignal.timeout(15000) });
      return r.ok && +r.headers.get("content-length") > 1000 ? "" : String(r.status);
    } catch (e) { if (i === 2) return e.name; }
  }
};
const rows = await Promise.all(list.map(async ([id, name, style, type, url, read]) => {
  const bad = [];
  const files = type === "a" ? [[1, 1], [2, 1], [2, 286], [9, 1], [18, 110], [36, 83], [73, 20], [114, 6]].map(([s, a]) => three(s) + three(a)) : [1, 2, 9, 36, 73, 114].map(three);
  for (const f of files) { const e = await has(url + f + ".mp3"); if (e) bad.push(f + " " + e); }
  if (type === "s") for (const [s, n] of [[1, 7], [2, 286], [114, 6]]) {
    try {
      const l = await (await fetch(`https://www.mp3quran.net/api/v3/ayat_timing?surah=${s}&read=${read}`, { signal: AbortSignal.timeout(15000) })).json();
      const m = l.filter((x) => x.ayah >= 1 && x.ayah <= n), up = m.every((x, i) => x.ayah === i + 1 && (!i || x.start_time >= m[i - 1].start_time));
      if (m.length !== n || !up) bad.push(`timing ${s}: ${m.length}/${n}${up ? "" : " order"}`);
    } catch (e) { bad.push(`timing ${s}: ${e.message}`); }
  }
  return `| ${id} | ${bad.join(", ") || "OK"} |`;
}));
const out = ["| Reciter | Files |", "|---|---|", ...rows].join("\n");
console.log(out);
if (process.env.GITHUB_STEP_SUMMARY) appendFileSync(process.env.GITHUB_STEP_SUMMARY, out + "\n");
if (rows.some((r) => !r.endsWith("| OK |"))) process.exit(1);
