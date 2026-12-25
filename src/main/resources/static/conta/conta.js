// A conta de quem comprou: compras, forma de pagamento e mensalidades pagas.
const API = "/api/v1";
const $ = (seletor) => document.querySelector(seletor);
const janela = $("#janela");

// Todo texto entra por textContent, nunca como HTML.
function h(tag, atributos = {}, ...filhos) {
  const el = document.createElement(tag);
  for (const [nome, valor] of Object.entries(atributos)) {
    if (valor == null || valor === false) continue;
    if (nome.startsWith("on")) el.addEventListener(nome.slice(2), valor);
    else el.setAttribute(nome, valor === true ? "" : valor);
  }
  el.append(...filhos.flat().filter((f) => f != null && f !== false));
  return el;
}
const reais = (centavos) => (centavos / 100).toLocaleString("pt-BR", { style: "currency", currency: "BRL" });
const dia = (iso) => new Date(iso).toLocaleDateString("pt-BR", { timeZone: "America/Sao_Paulo" });
const CADA = { MENSAL: "por mês", TRIMESTRAL: "a cada 3 meses", SEMESTRAL: "a cada 6 meses", ANUAL: "por ano" };

const sessao = {
  get token() { try { return localStorage.getItem("sementinha.conta"); } catch { return this.memoria; } },
  set token(t) { this.memoria = t; try { t ? localStorage.setItem("sementinha.conta", t) : localStorage.removeItem("sementinha.conta"); } catch { /* fica na memória */ } },
};

async function chamar(caminho, { method = "GET", body } = {}) {
  let resposta;
  try {
    resposta = await fetch(API + caminho, {
      method,
      headers: { ...(sessao.token && { Authorization: "Bearer " + sessao.token }), ...(body && { "Content-Type": "application/json" }) },
      body: body && JSON.stringify(body),
    });
  } catch {
    throw new Error("Sem conexão. Tente de novo.");
  }
  if (resposta.status === 401 && sessao.token) {
    sessao.token = null;
    mostrarLogin("Sua sessão terminou. Entre de novo.");
    throw new Error("Sessão encerrada.");
  }
  if (!resposta.ok) throw new Error((await resposta.json().catch(() => ({}))).detail ?? "Algo deu errado. Tente de novo.");
  return resposta.status === 204 ? null : resposta.json();
}

/* ----------------------------------------------------------------- login */
async function entrar(caminho, body) {
  const erro = $("#login .erro");
  erro.textContent = "";
  sessao.token = null;
  try {
    sessao.token = (await chamar(caminho, { method: "POST", body })).accessToken;
    await abrir();
  } catch (falha) { erro.textContent = falha.message; }
}

let botaoPronto = false;
async function mostrarLogin(mensagem = "") {
  if (janela.open) janela.close();
  $("#app").hidden = true;
  $("#login").hidden = false;
  $("#login .erro").textContent = mensagem;
  if (botaoPronto) return;
  botaoPronto = true;
  const { googleClientId, simulated } = await chamar("/public/login-config");
  $("#teste").hidden = !simulated;
  if (!googleClientId) {
    if (!simulated) $("#login .erro").textContent = "O login com Google ainda não está ligado.";
    return;
  }
  const script = h("script", { src: "https://accounts.google.com/gsi/client", async: true });
  script.onload = () => {
    google.accounts.id.initialize({ client_id: googleClientId, callback: ({ credential }) => entrar("/customer/auth/google", { credential }) });
    google.accounts.id.renderButton($("#google"), { theme: "outline", size: "large", text: "continue_with", locale: "pt-BR" });
  };
  script.onerror = () => { $("#login .erro").textContent = "Não foi possível abrir o login do Google. Confira a internet ou o bloqueador."; };
  document.head.append(script);
}
$("#teste").addEventListener("submit", (e) => { e.preventDefault(); entrar("/dev/customers/login", { email: e.target.email.value }); });
$("#sair").addEventListener("click", async () => {
  await chamar("/customer/auth/logout", { method: "POST" }).catch(() => {});
  sessao.token = null;
  mostrarLogin();
});

/* --------------------------------------------------------------- compras */
async function abrir() {
  const [eu, compras] = await Promise.all([chamar("/customer/me"), chamar("/customer/purchases")]);
  $("#login").hidden = true;
  $("#app").hidden = false;
  $("#quem").textContent = eu.name;
  mostrar(compras);
}

function mostrar(compras) {
  $("#tela").replaceChildren(h("h1", {}, "Minhas compras"),
    ...(compras.length ? compras.map(cartao) : [h("section", { class: "cartao" }, h("p", { class: "vazio" }, "Nenhuma compra nesta conta."))]),
    h("p", { class: "suave" }, "Comprou com outro e-mail? ", h("button", { class: "discreto", onclick: trazer }, "Trazer a compra para esta conta")));
}

function situacao({ order: o, renewal: r }) {
  if (o.status === "PENDENTE") return ["Esperando o pagamento", "espera"];
  if (r?.status === "INADIMPLENTE") return ["Mensalidade em atraso", "ruim"];
  if (r?.status === "CANCELADA") return ["Cancelada", ""];
  return o.access.granted ? ["Em dia", "bom"] : ["Venceu", "ruim"];
}

function comoPaga({ order: o, renewal: r }) {
  if (!r) return o.frequency ? "Pix único, não renova" : "Pix único";
  return r.status === "CANCELADA" ? "Pix Automático, cancelado" : `Pix Automático, ${reais(r.nextAmountCents)} ${CADA[o.frequency]}`;
}

function cartao(compra) {
  const { order: o, renewal: r, payments } = compra, [texto, cor] = situacao(compra);
  const linhas = [["Pagamento", comoPaga(compra)],
    ["Cupom", o.couponCode && `${o.couponCode} (${reais(o.discountCents)} de desconto)`],
    ["Próxima cobrança", r?.paidUntil && r.status === "ATIVA" && dia(r.paidUntil)],
    ["Acesso", o.access.granted && (o.access.validUntil ? "até " + dia(o.access.validUntil) : "para sempre")],
    ["Código", o.code]];
  return h("section", { class: "cartao" },
    h("div", { class: "linha" }, h("h2", {}, o.productName), h("span", { class: "selo " + cor }, texto)),
    h("dl", {}, linhas.filter(([, v]) => v).flatMap(([n, v]) => [h("dt", {}, n), h("dd", {}, v)])),
    payments.length > 0 && h("div", { class: "rolagem" }, h("table", {},
      h("thead", {}, h("tr", {}, h("th", { scope: "col" }, r ? "Mensalidades pagas" : "Pago"), h("th", { scope: "col" }, "Data"), h("th", { scope: "col", class: "valor" }, "Valor"))),
      h("tbody", {}, payments.map((p) => h("tr", {}, h("td", {}, r ? p.number + "ª" : "Pagamento único"), h("td", {}, dia(p.paidAt)), h("td", { class: "valor" }, reais(p.amountCents))))))),
    o.download && h("div", { class: "linha fim" }, h("a", { class: "botao principal", href: o.download.path }, "Baixar o ZIP")),
    r && r.status !== "CANCELADA" && o.status === "PAGO" && h("div", { class: "linha fim" }, h("button", { class: "perigo", onclick: () => cancelar(compra) }, "Cancelar a renovação")));
}

function abrirJanela(titulo, campos, texto, acao, classe, fazer) {
  const erro = h("p", { class: "erro", role: "alert" });
  janela.replaceChildren(h("form", { onsubmit: async (e) => {
    e.preventDefault();
    const botao = e.submitter;
    botao.disabled = true;
    try { await fazer(Object.fromEntries(new FormData(e.target))); janela.close(); }
    catch (falha) { erro.textContent = falha.message; botao.disabled = false; }
  } }, h("h2", {}, titulo), h("p", {}, texto), campos, erro,
  h("div", { class: "linha fim" }, h("button", { type: "button", onclick: () => janela.close() }, "Voltar"), h("button", { class: classe }, acao))));
  janela.showModal();
}

const cancelar = ({ order: o, renewal: r }) => abrirJanela("Cancelar a renovação?", [],
  `O banco para de cobrar. Você continua usando até ${dia(r.paidUntil)}. Não dá para desfazer.`, "Cancelar a renovação", "perigo",
  async () => { await chamar(`/customer/purchases/${o.id}/cancel`, { method: "POST" }); mostrar(await chamar("/customer/purchases")); });

const trazer = () => abrirJanela("Trazer uma compra", [
  h("label", {}, "E-mail usado na compra", h("input", { name: "email", type: "email", required: true })),
  h("label", {}, "CPF ou código do pedido", h("input", { name: "document", required: true, maxlength: 30, placeholder: "SEM-7K3M9Q2X" }))],
"Os dois precisam ser os mesmos da compra.", "Trazer", "principal", async (body) => {
  const antes = (await chamar("/customer/purchases")).length;
  const compras = await chamar("/customer/purchases/claim", { method: "POST", body });
  mostrar(compras);
  if (compras.length === antes) throw new Error("Nenhuma compra nova com esses dados.");
});

/* ---------------------------------------------------------------- início */
(sessao.token ? abrir() : mostrarLogin()).catch((falha) => {
  if (sessao.token) { $("#app").hidden = false; $("#tela").replaceChildren(h("p", { class: "erro", role: "alert" }, falha.message)); }
  else $("#login .erro").textContent ||= falha.message;
});
