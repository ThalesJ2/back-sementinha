// Copia a arte e os textos do aplicativo para a pasta desenhos/ daqui. Só lê o aplicativo, não muda nada nele.
//   node scripts/copiar-desenhos-do-app.mjs "../AppSementinha-Desenho"
import { cpSync, mkdirSync, writeFileSync } from "node:fs";
import { join, resolve } from "node:path";
import { pathToFileURL } from "node:url";

const app = resolve(process.argv[2] ?? "../AppSementinha-Desenho");
const destino = resolve(import.meta.dirname, "../desenhos");
const ARQUIVOS = ["capa.webp", "linhas.webp", "mapa.bin", "mapa.raw", "areas.json"];
const { HISTORIAS } = await import(pathToFileURL(join(app, "src/historias.ts")));

const catalogo = HISTORIAS.map((x, i) => ({
  slug: x.id, title: x.titulo, bibleReference: x.referencia, theme: x.tema, scene: x.cena, invitation: x.convite,
  question: x.pergunta, lessonValue: x.valor, lesson: x.licao, free: x.gratis, version: x.versao, sortOrder: i + 1,
}));
HISTORIAS.forEach((x) => {
  mkdirSync(join(destino, x.id), { recursive: true });
  ARQUIVOS.forEach((nome) => cpSync(join(app, "public/arte", x.arte, nome), join(destino, x.id, nome)));
});
writeFileSync(join(destino, "catalogo.json"), JSON.stringify(catalogo, null, 2) + "\n");
console.log(`${catalogo.length} desenhos copiados para ${destino}`);
