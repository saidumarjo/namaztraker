// PRIVACY.md is the privacy page of the app, word for word, in English and Tajik. Run it after changing PRIV in index.html.
import { readFileSync, writeFileSync } from "node:fs";
import { fileURLToPath } from "node:url";
const at = (p) => fileURLToPath(new URL(p, import.meta.url));
const page = readFileSync(at("../../app/src/main/assets/index.html"), "utf8");
const en = JSON.parse(readFileSync(at("../../app/src/main/assets/lang/en.json"), "utf8"));
const code = page.slice(page.indexOf("const PRIV=()=>") + 15, page.indexOf("\nfunction prDraw"));
const text = (t) => new Function("$t", "return " + code)(t);
const tr = (s) => { const v = en[s.trim()]; if (!v) throw new Error("no English: " + s); return v; };
const md = (l) => l.map(([h, b]) => (h ? `## ${h}\n\n` : "") + b.map((x) => (Array.isArray(x) ? x.map((y) => "- " + y).join("\n") : x)).join("\n\n")).join("\n\n");
writeFileSync(at("../../PRIVACY.md"), `# НАМОЗХОН TJ · Privacy policy\n\n[Тоҷикӣ](#сиёсати-махфият)\n\n${md(text(tr))}\n\n---\n\n# Сиёсати махфият\n\n${md(text((s) => s))}\n`);
console.log("PRIVACY.md");
