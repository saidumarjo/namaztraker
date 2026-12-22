// Builds the recitation engine for the app: engine.js and ONNX Runtime's .wasm go into assets/qiroat.
import { build } from "esbuild";
import { copyFileSync, statSync, readFileSync } from "node:fs";
import { createHash } from "node:crypto";
import { fileURLToPath } from "node:url";

const here = (p) => fileURLToPath(new URL(p, import.meta.url));
const out = here("../../app/src/main/assets/qiroat/");
await build({
  stdin: { contents: 'export { createTilawa } from "@tilawa/core/web";', resolveDir: here(".") },
  // The plain CPU build with its loader inside; the default "all" build adds an unused 20 MB GPU runtime.
  alias: { "onnxruntime-web/all": "onnxruntime-web/wasm" },
  bundle: true, format: "esm", platform: "browser", target: "es2022", minify: true,
  outfile: out + "engine.js",
});
copyFileSync(here("node_modules/onnxruntime-web/dist/ort-wasm-simd-threaded.wasm"), out + "ort-wasm-simd-threaded.wasm");
// The reference in the app must be the one this engine version was made for.
const sha = (p) => createHash("sha256").update(readFileSync(p)).digest("hex");
if (sha(out + "ref-v3.json") !== sha(here("node_modules/@tilawa/core/assets/ref-v3.json"))) throw new Error("ref-v3.json does not match @tilawa/core");
for (const f of ["engine.js", "ort-wasm-simd-threaded.wasm"]) console.log(f, statSync(out + f).size);
