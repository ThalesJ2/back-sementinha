// Envia a pasta desenhos/ para o back-end, pela mesma API do painel. Pode repetir: o que já existe só é atualizado.
//   node scripts/enviar-desenhos.mjs [http://localhost:8090]
// O login vem de ADMIN_EMAIL e ADMIN_PASSWORD (no ambiente ou no .env). Preço de exemplo dos avulsos: PRECO_CENTAVOS.
import { existsSync, readFileSync } from "node:fs";
import { join, resolve } from "node:path";

const raiz = resolve(import.meta.dirname, "..");
if (existsSync(join(raiz, ".env"))) process.loadEnvFile(join(raiz, ".env"));
const servidor = (process.argv[2] ?? `http://localhost:${process.env.PORT ?? 8090}`).replace(/\/+$/, "");
if (!/^https:|^http:\/\/(localhost|127\.0\.0\.1)(:|$)/.test(servidor)) throw new Error("Fora deste computador, use https: a senha do admin vai junto.");
const PRECO = Number(process.env.PRECO_CENTAVOS ?? 490);
const ARQUIVOS = ["capa.webp", "linhas.webp", "mapa.bin", "mapa.raw", "areas.json"];
let token;

async function chamar(method, caminho, body) {
  const form = body instanceof FormData;
  const r = await fetch(servidor + "/api/v1" + caminho, {
    method, body: form ? body : body && JSON.stringify(body),
    headers: { ...(token && { Authorization: "Bearer " + token }), ...(body && !form && { "Content-Type": "application/json" }) },
  });
  if (!r.ok) throw new Error(`${method} ${caminho}: ${r.status} ${await r.text()}`);
  return r.json();
}

({ accessToken: token } = await chamar("POST", "/auth/login", { email: process.env.ADMIN_EMAIL, password: process.env.ADMIN_PASSWORD }));
const existentes = new Map((await chamar("GET", "/admin/drawings")).map((d) => [d.slug, d]));
for (const ficha of JSON.parse(readFileSync(join(raiz, "desenhos/catalogo.json"), "utf8"))) {
  const antigo = existentes.get(ficha.slug);
  const { id } = antigo ?? await chamar("POST", "/admin/drawings", { ...ficha, status: "INATIVO", priceCents: PRECO });
  const form = new FormData();
  for (const nome of ARQUIVOS) form.append("files", new Blob([readFileSync(join(raiz, "desenhos", ficha.slug, nome))]), nome);
  await chamar("POST", `/admin/drawings/${id}/files`, form);
  if (!antigo) await chamar("PUT", `/admin/drawings/${id}`, { ...ficha, status: "ATIVO" });
  console.log(`${antigo ? "atualizado" : "criado"}: ${ficha.slug}${ficha.free ? " (grátis)" : ""}`);
}
