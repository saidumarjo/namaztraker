// Puts the Tajik and the English translations of QuranEnc.com (Rowwad Translation Center) into the app, word for word.
// Its terms: no changes to the text, the source and the version are named, the latest version is used.
import { writeFileSync } from "node:fs";
import { fileURLToPath } from "node:url";

const API = "https://quranenc.com/api/v1/";
async function get(path) {
  for (let i = 1; ; i++) {
    try {
      const r = await fetch(API + path, { signal: AbortSignal.timeout(30000) });
      if (!r.ok) throw new Error("HTTP " + r.status);
      return await r.json();
    } catch (e) {
      if (i === 5) throw new Error(path + ": " + e.message);
      await new Promise((d) => setTimeout(d, i * 3000));
    }
  }
}
async function make(KEY, lang, file) {
  const info = (await get("translations/list/" + lang)).translations.find((x) => x.key === KEY);
  if (!info) throw new Error(KEY + " is not in the list");
  const t = [], f = {};
  for (let s = 1; s <= 114; s++) {
    const l = (await get(`translation/sura/${KEY}/${s}`)).result;
    l.forEach((x, i) => {
      if (+x.sura !== s || +x.aya !== i + 1 || !x.translation?.trim()) throw new Error(`bad ayah ${s}:${i + 1}`);
      if (x.footnotes?.trim()) f[t.length] = x.footnotes.trim();
      t.push(x.translation.trim());
    });
  }
  if (t.length !== 6236) throw new Error("ayahs: " + t.length);
  writeFileSync(fileURLToPath(new URL("../../app/src/main/assets/quran/" + file, import.meta.url)), JSON.stringify({ v: String(info.version), src: "QuranEnc.com", key: KEY, t, f }));
  console.log(`${KEY} ${info.version}: ${t.length} ayahs, ${Object.keys(f).length} footnotes`);
}
await make("tajik_arifi", "tg", "tg.json");
await make("english_rwwad", "en", "en.json");
