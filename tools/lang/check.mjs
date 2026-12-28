// Every Tajik text of the app has its English one in lang/en.json: node tools/lang/check.mjs
import { readFileSync } from "node:fs";
import { fileURLToPath } from "node:url";
const at = (p) => fileURLToPath(new URL("../../app/src/main/assets/" + p, import.meta.url));
const s = readFileSync(process.argv[2] || at("index.html"), "utf8"), D = JSON.parse(readFileSync(process.argv[3] || at("lang/en.json"), "utf8"));
const cy = /[\u0400-\u04FF]/, miss = new Set();
const see = (x) => { if (D[x] !== undefined) return; for (const p of x.split(/[<>"]/)) { const t = p.trim(); if (cy.test(t) && D[t] === undefined) miss.add(t); } };
let n = 0;
for (const m of s.matchAll(/\$t\(('(?:[^'\\]|\\.)*'|"(?:[^"\\]|\\.)*")\)/g)) { n++; see(new Function("return " + m[1])()); }
const page = s.replace(/<(script|style)[\s\S]*?<\/\1>/g, "").replace(/<!--[\s\S]*?-->/g, "").replace(/<div class="card" data-keep[\s\S]*?<\/div><\/div>/g, "");
for (const m of page.matchAll(/>([^<]+)</g)) if (cy.test(m[1])) see(m[1]);
for (const m of page.matchAll(/(?:aria-label|title|placeholder|label)="([^"]+)"/g)) if (cy.test(m[1])) see(m[1]);
console.log(n + " texts in the code, " + miss.size + " without English");
for (const x of miss) console.log("  " + x);
process.exit(miss.size ? 1 : 0);
