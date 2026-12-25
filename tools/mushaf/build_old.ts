import { writeFileSync } from "node:fs";
import { hb, HarfBuzzBuffer, HarfBuzzFont, getWidth } from "./hb";
import { analyzeLineForJust, justifyLine, SpaceType } from "./just_old";
import { NewMadinahQuranTextService as Q } from "./qt_old";
import { TajweedService } from "./tj_old";
const font = new HarfBuzzFont(import.meta.dir + "/oldmadina.otf"), T = new TajweedService(), W = +(process.env.W || 18200), sp = getWidth(" ", font, 1000, null);
const CL = ["", "green", "tafkim", "lgray", "lkalkala", "red1", "red2", "red3", "red4"];
const pages: any[] = [], used = new Set<number>(); let nat: number[] = [], squeeze: any[] = [], n = 0;
const only = process.argv[2] ? process.argv[2].split(",").map(Number) : null;
for (let p = 0; p < 604; p++) {
  if (only && !only.includes(p + 1)) { pages.push(null); continue; }
  const tj = T.applyTajweedByPage(Q, p), lines: any[] = [];
  Q.quranText[p].forEach((text, l) => {
    const info = Q.getLineInfo(p, l), an = analyzeLineForJust(Q, p, l); let feats: any[] = an.features ? [...an.features] : [], simple = sp, aya = sp, xs = 1, type = info.lineType;
    // the basmala always has a line of its own; on page 1 it is also the first ayah
    if (p === 0 && l === 1) type = 2;
    if (type === 2) feats = [];
    if (type === 0) {
      const r = justifyLine(an, font, 1000 / (W * info.lineWidthRatio), sp, 2 as any); xs = info.lineWidthRatio < 1 ? Math.max(r.xScale, .97) : r.xScale; simple = r.simpleSpacing; aya = r.ayaSpacing; nat.push(getWidth(text, font, 1000, an.features) / (W * info.lineWidthRatio)); if (xs < .9) squeeze.push([p + 1, l + 1, +xs.toFixed(3)]);
      for (const [i, fs] of r.fontFeatures) for (const f of fs) feats.push({ tag: f.name, value: f.value, start: i, end: i + 1 });
    } else if (type === 2) feats.push({ tag: "basm", value: 1, start: 0, end: -1 });
    const b = new HarfBuzzBuffer(); b.setDirection("rtl"); b.setLanguage(hb.arabLanguage); b.setScript(hb.arabScript); b.setClusterLevel(1); b.addText(text); const res = b.shape(font, feats); b.destroy();
    let x = 0; const g: number[][] = [];
    for (let i = res.length - 1; i >= 0; i--) {
      const q = res[i], s = an.spaces.get(q.Cluster), x0 = x; x -= s === SpaceType.Aya ? aya : s === SpaceType.Simple ? simple : q.XAdvance;
      if (text[q.Cluster] === " ") { g.push([-1, x, 0, 0, q.Cluster, x0, x]); continue; }
      let c = tj[l]?.get(q.Cluster); if (!c && text[q.Cluster] === "\u034F" && i > 0 && res[i - 1].Cluster > q.Cluster + 1) c = tj[l]?.get(q.Cluster + 1);
      g.push([q.GlyphId, x + q.XOffset, q.YOffset, Math.max(0, CL.indexOf(c || "")), q.Cluster, x0, x]); used.add(q.GlyphId); n++;
    }
    lines.push({ t: type, r: info.lineWidthRatio, xs, w: -x, text, g, sj: info.sajda ? [an.wordInfos[info.sajda.startWordIndex].startIndex, an.wordInfos[info.sajda.endWordIndex]?.endIndex] : 0 });
  });
  pages.push(lines);
}
nat.sort((a, b) => a - b); console.log("glyphs", n, "used", used.size, "natural width min/med/max", nat[0], nat[nat.length >> 1], nat.at(-1), "squeezed <.9:", squeeze.length, squeeze.slice(0, 12), "space", sp);
writeFileSync(import.meta.dir + (only ? "/some_old.json" : "/all_old.json"), JSON.stringify(pages));
