// A página do link de download. O token vem depois do # e só vai ao servidor por aqui.
const $ = (seletor) => document.querySelector(seletor);
const tamanho = (bytes) => bytes < 1024 * 1024 ? Math.max(1, Math.round(bytes / 1024)) + " KB"
  : (bytes / 1024 / 1024).toLocaleString("pt-BR", { maximumFractionDigits: 1 }) + " MB";
const quando = (iso) => new Date(iso).toLocaleString("pt-BR", { dateStyle: "short", timeStyle: "short", timeZone: "America/Sao_Paulo" });

function mostrar({ titulo, detalhe, arquivo, conta }) {
  $("#titulo").textContent = titulo;
  $("#detalhe").textContent = detalhe;
  $("#baixar").hidden = $("#ajuda").hidden = !arquivo;
  if (arquivo) $("#baixar").href = arquivo;
  $("#conta").hidden = !conta;
}

async function abrir() {
  const token = location.hash.slice(1);
  if (!token) return mostrar({ titulo: "Falta uma parte do link", detalhe: "Copie o link inteiro ou entre na sua conta.", conta: true });
  let resposta;
  try { resposta = await fetch("/api/v1/public/downloads/" + encodeURIComponent(token)); }
  catch { return mostrar({ titulo: "Sem conexão", detalhe: "Confira a internet e abra o link de novo." }); }
  const d = await resposta.json().catch(() => ({}));
  if (!resposta.ok) return mostrar({ titulo: "Não deu para baixar", detalhe: d.detail ?? "Tente de novo daqui a pouco.", conta: true });
  mostrar({ titulo: d.productName, detalhe: `${d.fileName}, ${tamanho(d.sizeBytes)}. Este link vale até ${quando(d.expiresAt)}.`, arquivo: d.filePath });
}
window.addEventListener("hashchange", abrir);
abrir();
