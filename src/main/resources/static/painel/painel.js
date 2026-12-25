// Painel de vendas da Sementinha. Usa só a API pública deste servidor; veja /swagger-ui.html.
const API = "/api/v1";
const $ = (seletor, raiz = document) => raiz.querySelector(seletor);
const tela = $("#tela"), janela = $("#janela"), dica = $("#dica");

/* ------------------------------------------------------------ utilidades */
// Todo texto entra por textContent: nome de comprador nunca vira HTML.
function h(tag, atributos = {}, ...filhos) {
  const svg = ["svg", "rect", "line", "text", "path"].includes(tag);
  const el = svg ? document.createElementNS("http://www.w3.org/2000/svg", tag) : document.createElement(tag);
  for (const [nome, valor] of Object.entries(atributos)) {
    if (valor == null || valor === false) continue;
    if (nome.startsWith("on")) el.addEventListener(nome.slice(2), valor);
    else el.setAttribute(nome, valor === true ? "" : valor);
  }
  el.append(...filhos.flat().filter((f) => f != null && f !== false));
  return el;
}
const reais = (centavos) => (centavos / 100).toLocaleString("pt-BR", { style: "currency", currency: "BRL" });
const inteiro = (n) => n.toLocaleString("pt-BR");
const data = (iso) => iso ? new Date(iso).toLocaleString("pt-BR", { dateStyle: "short", timeStyle: "short", timeZone: "America/Sao_Paulo" }) : "–";
const dia = (iso) => iso ? new Date(iso).toLocaleDateString("pt-BR", { timeZone: "America/Sao_Paulo" }) : "–";
const diaCurto = (d) => d.split("-").reverse().slice(0, 2).join("/");
const hoje = () => new Date().toLocaleDateString("en-CA", { timeZone: "America/Sao_Paulo" });
const diasAntes = (n) => { const d = new Date(hoje() + "T12:00:00Z"); d.setUTCDate(d.getUTCDate() - n); return d.toISOString().slice(0, 10); };

const FREQUENCIA = { MENSAL: "por mês", TRIMESTRAL: "por trimestre", SEMESTRAL: "por semestre", ANUAL: "por ano" };
const SITUACAO = {
  PAGO: ["Pago", "bom"], PENDENTE: ["Esperando pagamento", "espera"], EXPIRADO: ["Expirou", ""], CANCELADO: ["Cancelado", "ruim"], FALHOU: ["Falhou", "ruim"],
  ATIVA: ["Ativa", "bom"], AGUARDANDO_APROVACAO: ["Esperando aprovação", "espera"], INADIMPLENTE: ["Em atraso", "ruim"], CANCELADA: ["Cancelada", ""],
  ATIVO: ["À venda", "bom"], INATIVO: ["Escondido", ""],
  PROCESSADO: ["Aplicado", "bom"], IGNORADO: ["Ignorado", ""], REJEITADO: ["Rejeitado", "ruim"],
};
const PAGAMENTO = { PIX: "Pix único", PIX_AUTOMATICO: "Pix Automático" };
const CANAL = {
  REDE_SOCIAL_PAGA: "Rede social (anúncio)", REDE_SOCIAL_ORGANICA: "Rede social", BUSCA_PAGA: "Busca (anúncio)", BUSCA_ORGANICA: "Busca",
  EMAIL: "E-mail", MENSAGEM: "Mensagem", INDICACAO: "Outro site", DIRETO: "Direto", OUTROS: "Outros",
};
const selo = (s) => h("span", { class: "selo " + (SITUACAO[s]?.[1] ?? "") }, SITUACAO[s]?.[0] ?? s);

/* ---------------------------------------------------------------- acesso */
const sessao = {
  get token() { try { return sessionStorage.getItem("token"); } catch { return this.memoria; } },
  set token(t) { this.memoria = t; try { t ? sessionStorage.setItem("token", t) : sessionStorage.removeItem("token"); } catch { /* fica na memória */ } },
};

async function chamar(caminho, { method = "GET", body, bruto } = {}) {
  const arquivo = body instanceof Blob;
  let resposta;
  try {
    resposta = await fetch(API + caminho, {
      method,
      headers: { ...(sessao.token && { Authorization: "Bearer " + sessao.token }), ...(body && !(body instanceof FormData) && { "Content-Type": arquivo ? "application/zip" : "application/json" }) },
      body: arquivo || body instanceof FormData ? body : body && JSON.stringify(body),
    });
  } catch {
    throw new Error("Sem conexão com o servidor.");
  }
  if (resposta.status === 401 && caminho !== "/auth/login") {
    sessao.token = null;
    mostrarLogin("Sua sessão terminou. Entre de novo.");
    throw new Error("Sessão encerrada.");
  }
  if (!resposta.ok) {
    const erro = await resposta.json().catch(() => ({}));
    const campos = erro.errors?.map((e) => `${e.field}: ${e.message}`).join("; ");
    throw new Error([erro.detail ?? "Algo deu errado. Tente de novo.", campos].filter(Boolean).join(" "));
  }
  if (bruto) return resposta.blob();
  return resposta.status === 204 ? null : resposta.json();
}

function mostrarLogin(mensagem = "") {
  clearInterval(relogio);
  if (janela.open) janela.close();
  $("#app").hidden = true;
  $("#login").hidden = false;
  $("#form-login .erro").textContent = mensagem;
}

$("#form-login").addEventListener("submit", async (evento) => {
  evento.preventDefault();
  const form = evento.target, botao = $("button", form);
  botao.disabled = true;
  $(".erro", form).textContent = "";
  try {
    const { accessToken } = await chamar("/auth/login", { method: "POST", body: Object.fromEntries(new FormData(form)) });
    sessao.token = accessToken;
    form.reset();
    abrir();
  } catch (erro) {
    $(".erro", form).textContent = erro.message;
  } finally {
    botao.disabled = false;
  }
});

$("#sair").addEventListener("click", async () => {
  await chamar("/auth/logout", { method: "POST" }).catch(() => {});
  sessao.token = null;
  mostrarLogin();
});

/* ------------------------------------------------------------- navegação */
let relogio, vez = 0;
const telas = { resumo, vendas, origens, assinaturas, produtos, desenhos, cupons, woovi, admins };

async function navegar() {
  clearInterval(relogio);
  const nome = telas[location.hash.slice(1)] ? location.hash.slice(1) : "resumo";
  document.querySelectorAll("#menu a").forEach((a) => a.hash === "#" + nome ? a.setAttribute("aria-current", "page") : a.removeAttribute("aria-current"));
  const minha = ++vez;
  try {
    const conteudo = await telas[nome]();
    if (minha === vez) tela.replaceChildren(...conteudo);
  } catch (erro) {
    if (minha === vez) tela.replaceChildren(h("p", { class: "erro", role: "alert" }, erro.message));
  }
}
window.addEventListener("hashchange", () => { if (!$("#app").hidden) navegar().then(() => tela.focus()); });

async function abrir() {
  $("#login").hidden = true;
  $("#app").hidden = false;
  navegar();
  const { mode } = await chamar("/admin/woovi/status");
  const avisos = {
    SIMULADO: "Modo simulado: nenhum Pix é de verdade.",
    TESTE: "Woovi em modo de teste: nenhum dinheiro é de verdade.",
    NAO_CONFIGURADO: "A Woovi ainda não está ligada: o site não consegue vender. Preencha WOOVI_APP_ID.",
  };
  $("#modo").hidden = !avisos[mode];
  $("#modo").textContent = avisos[mode] ?? "";
}

function abrirJanela(...conteudo) {
  janela.replaceChildren(...conteudo);
  janela.showModal();
}
janela.addEventListener("click", (e) => { if (e.target === janela) janela.close(); });
const fechar = (texto = "Fechar") => h("button", { type: "button", onclick: () => janela.close() }, texto);

function confirmar(titulo, texto, acao, fazer) {
  const erro = h("p", { class: "erro", role: "alert" });
  abrirJanela(h("div", {}, h("h2", {}, titulo), h("p", {}, texto), erro,
    h("div", { class: "linha fim" }, fechar("Voltar"), h("button", {
      class: "perigo", onclick: async (e) => {
        e.target.disabled = true;
        try { await fazer(); janela.close(); navegar(); } catch (falha) { erro.textContent = falha.message; e.target.disabled = false; }
      },
    }, acao))));
}

const tabela = (colunas, linhas, vazio) => linhas.length === 0 ? h("p", { class: "vazio" }, vazio)
  : h("div", { class: "rolagem" }, h("table", {},
    h("thead", {}, h("tr", {}, colunas.map(([nome, classe]) => h("th", { class: classe, scope: "col" }, nome)))),
    h("tbody", {}, linhas.map((celulas) => h("tr", {}, celulas.map((c, i) => h("td", { class: colunas[i][1] }, c)))))));

const paginas = (p, ir) => p.totalPages < 2 ? null : h("div", { class: "linha fim" },
  h("button", { disabled: p.page === 0, onclick: () => ir(p.page - 1) }, "Anterior"),
  h("span", { class: "suave" }, `Página ${p.page + 1} de ${p.totalPages}`),
  h("button", { disabled: p.page + 1 >= p.totalPages, onclick: () => ir(p.page + 1) }, "Próxima"));

/* ---------------------------------------------------------------- resumo */
let periodo = 30;
const periodos = () => [[1, "Hoje"], [7, "7 dias"], [30, "30 dias"], [90, "90 dias"]].map(([n, nome]) =>
  h("button", { "aria-pressed": String(n === periodo), onclick: () => { periodo = n; navegar(); } }, nome));

async function resumo() {
  const [d, online] = await Promise.all([
    chamar(`/admin/dashboard?from=${diasAntes(periodo - 1)}&to=${hoje()}`), chamar("/admin/online")]);
  const agora = h("strong", { class: "vivo" }, inteiro(online.visitors));
  const onde = h("small", {}, textoPaginas(online));
  relogio = setInterval(async () => {
    const novo = await chamar("/admin/online").catch(() => null);
    if (novo) { agora.textContent = inteiro(novo.visitors); onde.textContent = textoPaginas(novo); }
  }, 15000);

  const t = d.totals, a = d.previous, s = d.subscriptions;
  return [
    h("div", { class: "linha" }, h("h1", {}, "Resumo"), periodos()),
    h("section", { class: "numeros" },
      h("div", { class: "cartao numero" }, h("span", {}, "No site agora"), agora, onde),
      numero("Faturamento", reais(t.revenueCents), comparar(t.revenueCents, a.revenueCents)),
      numero("Vendas", inteiro(t.sales), comparar(t.sales, a.sales)),
      numero("Visitantes", inteiro(t.visitors), comparar(t.visitors, a.visitors)),
      numero("Conversão", t.conversionPercent.toLocaleString("pt-BR") + "%", "dos visitantes compraram"),
      numero("Valor médio por venda", reais(t.averageTicketCents)),
      numero("Assinaturas ativas", inteiro(s.active), s.overdue ? `${inteiro(s.overdue)} em atraso` : "nenhuma em atraso"),
      numero("Assinaturas por mês", reais(s.monthlyRevenueCents), "receita que se repete")),
    d.days.length > 1 && h("div", { class: "dois" },
      grafico("Faturamento por dia", d.days, "revenueCents", reais, (v) => "R$ " + inteiro(Math.round(v / 100))),
      grafico("Visitantes por dia", d.days, "visitors", inteiro, inteiro)),
    h("div", { class: "dois" },
      h("section", { class: "cartao" }, h("div", { class: "linha" }, h("h2", {}, "Do site até a compra")), funil(d.funnel)),
      h("section", { class: "cartao" }, h("div", { class: "linha" }, h("h2", {}, "De onde vieram")),
        tabela([["Origem"], ["Visitantes", "valor"], ["Vendas", "valor"], ["Faturamento", "valor"]],
          d.sources.map((o) => [o.source, inteiro(o.visitors), inteiro(o.sales), reais(o.revenueCents)]), "Nenhuma visita no período."))),
    h("section", { class: "cartao" }, h("div", { class: "linha" }, h("h2", {}, "Produtos mais vendidos")),
      tabela([["Produto"], ["Vendas", "valor"], ["Faturamento", "valor"]],
        d.products.map((p) => [p.name, inteiro(p.sales), reais(p.revenueCents)]), "Nenhuma venda no período.")),
  ].filter(Boolean);
}

const textoPaginas = (o) => o.pages.length ? o.pages.map((p) => `${p.path === "/" ? "página inicial" : p.path} (${p.visitors})`).join(", ") : "ninguém com a página aberta";
const numero = (nome, valor, nota) => h("div", { class: "cartao numero" }, h("span", {}, nome), h("strong", {}, valor), nota && h("small", {}, nota));

function comparar(atual, anterior) {
  if (!anterior) return atual ? "nada no período anterior" : "igual ao período anterior";
  const p = Math.round((atual - anterior) / anterior * 100);
  return p === 0 ? "igual ao período anterior" : `${p > 0 ? "▲ +" : "▼ −"}${Math.abs(p)}% sobre o período anterior`;
}

function teto(maximo) {
  if (maximo <= 4) return 4;
  const base = 10 ** Math.floor(Math.log10(maximo));
  return [1, 2, 4, 5, 8, 10].map((m) => m * base).find((v) => v >= maximo);
}

function grafico(titulo, dias, campo, formato, eixo) {
  const L = innerWidth < 720 ? 340 : 600, A = 200, esquerda = 62, baixo = 24, topo = 10;
  const maximo = teto(Math.max(...dias.map((d) => d[campo])) || 0);
  const passo = (L - esquerda) / dias.length, largura = Math.min(24, Math.max(2, passo - 2));
  const y = (v) => A - baixo - v / maximo * (A - baixo - topo);
  const svg = h("svg", { class: "grafico", viewBox: `0 0 ${L} ${A}`, role: "img", "aria-label": titulo + ". Os números estão na tabela." });
  for (const v of [0, maximo / 2, maximo]) {
    svg.append(h("line", { x1: esquerda, x2: L, y1: y(v), y2: y(v) }), h("text", { x: esquerda - 8, y: y(v) + 4, "text-anchor": "end" }, eixo(v)));
  }
  const rotulos = Math.ceil(dias.length / (L < 600 ? 4 : 6));
  dias.forEach((d, i) => {
    const x = esquerda + i * passo, meio = x + passo / 2;
    if (d[campo] > 0) {
      const alto = y(d[campo]), r = Math.min(4, largura / 2, A - baixo - alto), e = meio - largura / 2;
      svg.append(h("path", { class: "barra", d: `M${e} ${A - baixo}V${alto + r}q0 ${-r} ${r} ${-r}h${largura - 2 * r}q${r} 0 ${r} ${r}V${A - baixo}z` }));
    }
    if (i % rotulos === 0) svg.append(h("text", { x: meio, y: A - 6, "text-anchor": "middle" }, diaCurto(d.date)));
    const mostrar = (ev) => { dica.textContent = `${diaCurto(d.date)}\n${formato(d[campo])}`; dica.hidden = false; const c = ev.target.getBoundingClientRect(); dica.style.left = Math.min(innerWidth - dica.offsetWidth - 8, Math.max(8, c.left + c.width / 2 - dica.offsetWidth / 2)) + "px"; dica.style.top = Math.max(8, c.top - dica.offsetHeight - 6) + "px"; };
    const esconder = () => { dica.hidden = true; };
    svg.append(h("rect", { class: "alvo", x, y: topo, width: passo, height: A - baixo - topo, onpointerenter: mostrar, onpointerleave: esconder }));
  });
  const numeros = tabela([["Dia"], [titulo.split(" ")[0], "valor"]], dias.map((d) => [diaCurto(d.date), formato(d[campo])]), "");
  numeros.hidden = true;
  const botao = h("button", { class: "discreto", "aria-pressed": "false", onclick: () => {
    numeros.hidden = !numeros.hidden; svg.style.display = numeros.hidden ? "" : "none";
    botao.setAttribute("aria-pressed", String(!numeros.hidden));
  } }, "Ver tabela");
  return h("section", { class: "cartao" }, h("div", { class: "linha" }, h("h2", {}, titulo), botao), svg, numeros);
}

function funil(f) {
  const passos = [["Entraram no site", f.visited], ["Viram o produto", f.sawProduct], ["Abriram a compra", f.openedCheckout], ["Geraram o Pix", f.generatedPix], ["Pagaram", f.paid]];
  const maior = Math.max(...passos.map(([, n]) => n), 1);
  return h("div", { class: "funil" }, passos.map(([nome, n]) => {
    const barra = h("i"); barra.style.width = n / maior * 100 + "%";
    return h("div", { class: "passo" }, h("div", {}, h("span", {}, nome), h("strong", {}, inteiro(n))), h("div", { class: "trilho" }, barra));
  }));
}

/* --------------------------------------------------------------- origens */
const AGRUPAR = [
  ["ORIGEM,CAMPANHA", "Campanha", ["Origem", "Campanha"]], ["ORIGEM,CAMPANHA,CONTEUDO", "Vídeo ou peça", ["Origem", "Campanha", "Vídeo ou peça"]],
  ["CANAL", "Canal", ["Canal"]], ["ORIGEM", "Origem", ["Origem"]], ["ORIGEM,MEIO", "Lugar do link", ["Origem", "Lugar do link"]],
];
let agrupar = AGRUPAR[0][0];

async function origens() {
  const [, , nomes] = AGRUPAR.find(([v]) => v === agrupar);
  const d = await chamar(`/admin/acquisition?from=${diasAntes(periodo - 1)}&to=${hoje()}&groupBy=${agrupar}`);
  const celula = (g, v) => v == null ? "–" : g === "CANAL" ? CANAL[v] : v;
  return [
    h("div", { class: "linha" }, h("h1", {}, "Origens"), periodos()),
    h("section", { class: "cartao" },
      h("div", { class: "linha" }, h("h2", {}, "O que traz visita e venda"), h("label", {}, "Agrupar por ", h("select", { onchange: (e) => { agrupar = e.target.value; navegar(); } },
        AGRUPAR.map(([v, nome]) => h("option", { value: v, selected: v === agrupar }, nome))))),
      tabela([...nomes.map((n) => [n]), ["Visitantes", "valor"], ["Abriram a compra", "valor"], ["Vendas", "valor"], ["Conversão", "valor"], ["Faturamento", "valor"]],
        d.rows.map((r) => [...agrupar.split(",").map((g) => celula(g, r.group[g])), inteiro(r.visitors), inteiro(r.openedCheckout), inteiro(r.sales),
          r.conversionPercent == null ? "–" : r.conversionPercent.toLocaleString("pt-BR") + "%", reais(r.revenueCents)]), "Nenhuma visita no período.")),
    criarLink(),
  ];
}

// O link nasce padronizado: sem acento, espaço nem maiúscula, para a mesma campanha não virar duas linhas.
const semAcento = (t) => t.normalize("NFD").replace(/[\u0300-\u036f]/g, "").toLowerCase().trim().replace(/[^a-z0-9._]+/g, "-").replace(/^-+|-+$/g, "");

function criarLink() {
  const saida = h("input", { readonly: true, "aria-label": "Link pronto" });
  const copiar = h("button", { type: "button", class: "principal", onclick: async () => {
    try { await navigator.clipboard.writeText(saida.value); copiar.textContent = "Copiado"; setTimeout(() => { copiar.textContent = "Copiar"; }, 2000); } catch { saida.select(); }
  } }, "Copiar");
  const escolha = (nome, rotulo, lista) => h("label", {}, rotulo, h("select", { name: nome }, lista.map(([v, texto]) => h("option", { value: v }, texto))));
  const campo = (nome, rotulo, extra, nota) => h("label", {}, rotulo, h("input", { name: nome, ...extra }), nota && h("small", {}, nota));
  const form = h("form", { class: "campos", onsubmit: (e) => e.preventDefault() },
    campo("site", "Página", { value: "https://sementinha.online/", type: "url", required: true }),
    escolha("utm_source", "Onde vai publicar", [["youtube", "YouTube"], ["tiktok", "TikTok"], ["instagram", "Instagram"], ["facebook", "Facebook"], ["kwai", "Kwai"], ["whatsapp", "WhatsApp"], ["google", "Google"], ["email", "E-mail"]]),
    escolha("utm_medium", "Lugar do link", [["perfil", "Perfil ou bio"], ["descricao", "Descrição"], ["comentario", "Comentário"], ["mensagem", "Mensagem"], ["ads", "Anúncio pago"]]),
    campo("utm_campaign", "Campanha", { placeholder: "caiu no desenho" }, "O nome da série ou da promoção"),
    campo("utm_content", "Vídeo ou peça", { placeholder: "ep1 lápis amarelo" }, "Opcional"));
  const montar = () => {
    const v = Object.fromEntries(new FormData(form));
    let url;
    try { url = new URL(v.site); } catch { saida.value = ""; copiar.disabled = true; return; }
    for (const nome of ["utm_source", "utm_medium", "utm_campaign", "utm_content"]) {
      const valor = semAcento(v[nome]);
      if (valor) url.searchParams.set(nome, valor); else url.searchParams.delete(nome);
    }
    saida.value = url.href;
    copiar.disabled = false;
  };
  form.addEventListener("input", montar);
  montar();
  return h("section", { class: "cartao" }, h("div", { class: "linha" }, h("h2", {}, "Criar link para divulgar")), form, h("div", { class: "linha link-pronto" }, saida, copiar));
}

/* ---------------------------------------------------------------- vendas */
const filtro = { q: "", status: "", type: "", from: "", to: "", page: 0 };
const consulta = (extra = {}) => new URLSearchParams(Object.entries({ ...filtro, ...extra }).filter(([, v]) => v !== "" && v != null)).toString();

async function vendas() {
  const p = await chamar("/admin/orders?" + consulta());
  const mudar = (campo) => (e) => { filtro[campo] = e.target.value; filtro.page = 0; navegar(); };
  const opcoes = (atual, lista) => lista.map(([v, nome]) => h("option", { value: v, selected: v === atual }, nome));
  return [
    h("div", { class: "linha" }, h("h1", {}, "Vendas"), h("button", { onclick: baixar }, "Baixar planilha")),
    h("div", { class: "linha" },
      h("input", { type: "search", placeholder: "Nome, e-mail ou código", "aria-label": "Buscar", value: filtro.q, onchange: mudar("q") }),
      h("select", { "aria-label": "Situação", onchange: mudar("status") }, opcoes(filtro.status, [["", "Todas as situações"], ...["PAGO", "PENDENTE", "EXPIRADO", "CANCELADO", "FALHOU"].map((s) => [s, SITUACAO[s][0]])])),
      h("select", { "aria-label": "Tipo", onchange: mudar("type") }, opcoes(filtro.type, [["", "Todos os tipos"], ["AVULSO", "Pagamento único"], ["ASSINATURA", "Assinatura"]])),
      h("input", { type: "date", "aria-label": "De", value: filtro.from, onchange: mudar("from") }),
      h("input", { type: "date", "aria-label": "Até", value: filtro.to, onchange: mudar("to") })),
    h("section", { class: "cartao" },
      tabela([["Data"], ["Comprador"], ["Produto"], ["Origem"], ["Situação"], ["Valor", "valor"], [""]],
        p.items.map((o) => [data(o.createdAt), h("span", {}, o.buyerName, h("small", {}, o.buyerEmail)),
          h("span", {}, o.productName, h("small", {}, o.code)), o.source, selo(o.status), valorPedido(o),
          h("button", { onclick: () => detalhes(o.id), "aria-label": "Ver a venda " + o.code }, "Ver")]), "Nenhuma venda encontrada."),
      paginas(p, (n) => { filtro.page = n; navegar(); })),
  ];
}
const valorPedido = (o) => h("span", {}, reais(o.amountCents), h("small", {}, PAGAMENTO[o.paymentMethod]), o.couponCode && h("small", {}, "cupom " + o.couponCode));
const valorAssinatura = (s) => h("span", {}, reais(s.renewalCents), h("small", {}, FREQUENCIA[s.frequency]));

async function baixar(evento) {
  const botao = evento.target;
  botao.disabled = true;
  try {
    const url = URL.createObjectURL(await chamar("/admin/orders/export.csv?" + consulta({ page: "" }), { bruto: true }));
    h("a", { href: url, download: "vendas-sementinha.csv" }).click();
    setTimeout(() => URL.revokeObjectURL(url), 10000);
  } catch (erro) {
    abrirJanela(h("div", {}, h("p", { class: "erro" }, erro.message), h("div", { class: "linha fim" }, fechar())));
  } finally { botao.disabled = false; }
}

async function detalhes(id, dados) {
  const erro = h("p", { class: "erro", role: "alert" });
  const d = dados ?? await chamar("/admin/orders/" + id), o = d.order;
  const campos = [["Situação", selo(o.status)], ["Produto", o.productName], ["Valor", reais(o.amountCents)],
    ["Cupom", o.couponCode && `${o.couponCode}: ${reais(d.discountCents)} de desconto sobre ${reais(d.listPriceCents)}`],
    ["Pagamento", PAGAMENTO[o.paymentMethod] + (d.subscription ? `, depois ${reais(d.subscription.renewalCents)} ${FREQUENCIA[o.frequency]}` : o.frequency ? ", sem renovar" : "")],
    ["Comprador", o.buyerName + (d.buyerHasAccount ? " (tem conta)" : "")], ["E-mail", o.buyerEmail], ["Telefone", d.buyerPhone && "+" + d.buyerPhone], ["CPF", d.buyerCpf],
    ["Origem", [o.source, d.medium, d.campaign, d.content, d.term].filter(Boolean).join(" · ")], ["Canal", CANAL[d.channel]], ["Pedido em", data(o.createdAt)], ["Pago em", o.paidAt && data(o.paidAt)],
    ["Acesso", d.access.granted ? (d.access.validUntil ? "liberado até " + dia(d.access.validUntil) : "liberado para sempre") : "não liberado"],
    ["Assinatura", d.subscription && selo(d.subscription.status)], ["Motivo", d.failureReason],
    ["ZIP", (d.download || d.downloads.downloads > 0) && (d.downloads.downloads ? `baixado ${inteiro(d.downloads.downloads)}x, a última em ${data(d.downloads.lastAt)}` : "ainda não baixou")]];
  const link = d.download && location.origin + d.download.path;
  const conteudo = h("div", {}, h("h2", {}, "Venda " + o.code),
    h("dl", {}, campos.filter(([, v]) => v).flatMap(([n, v]) => [h("dt", {}, n), h("dd", {}, v)])),
    d.payments.length > 0 && tabela([["Parcela"], ["Pago em"], ["Valor", "valor"]], d.payments.map((p) => [String(p.installmentNumber), data(p.paidAt), reais(p.amountCents)]), ""),
    link && h("label", {}, "Link para baixar o ZIP", h("input", { value: link, readonly: true, onfocus: (e) => e.target.select() }), h("small", {}, `Mande só para quem comprou. Vale até ${data(d.download.expiresAt)}.`)),
    erro,
    h("div", { class: "linha fim" }, link && h("button", { onclick: async (e) => {
      try { await navigator.clipboard.writeText(link); e.target.textContent = "Copiado"; }
      catch { erro.textContent = "Não deu para copiar sozinho. Selecione o link e copie."; }
    } }, "Copiar o link"), o.status !== "FALHOU" && h("button", { onclick: async (e) => {
      e.target.disabled = true;
      try { await detalhes(id, await chamar(`/admin/orders/${id}/sync`, { method: "POST" })); navegar(); }
      catch (falha) { erro.textContent = falha.message; e.target.disabled = false; }
    } }, "Conferir na Woovi"), fechar()));
  if (janela.open) janela.replaceChildren(conteudo); else abrirJanela(conteudo);
}

/* ----------------------------------------------------------- assinaturas */
const filtroAssinatura = { status: "", page: 0 };

async function assinaturas() {
  const p = await chamar(`/admin/subscriptions?page=${filtroAssinatura.page}${filtroAssinatura.status && "&status=" + filtroAssinatura.status}`);
  return [
    h("div", { class: "linha" }, h("h1", {}, "Assinaturas"),
      h("select", { "aria-label": "Situação", onchange: (e) => { filtroAssinatura.status = e.target.value; filtroAssinatura.page = 0; navegar(); } },
        [["", "Todas as situações"], ...["ATIVA", "AGUARDANDO_APROVACAO", "INADIMPLENTE", "CANCELADA"].map((s) => [s, SITUACAO[s][0]])]
          .map(([v, nome]) => h("option", { value: v, selected: v === filtroAssinatura.status }, nome)))),
    h("section", { class: "cartao" },
      tabela([["Assinante"], ["Produto"], ["Situação"], ["Pagas", "valor"], ["Pago até"], ["Valor", "valor"], [""]],
        p.items.map((s) => [h("span", {}, s.buyerName, h("small", {}, s.buyerEmail)), h("span", {}, s.productName, h("small", {}, s.orderCode)),
          selo(s.status), inteiro(s.paidInstallments), dia(s.currentPeriodEnd), valorAssinatura(s), h("span", { class: "linha fim" },
            h("button", { onclick: () => detalhes(s.orderId) }, "Ver"),
            s.status !== "CANCELADA" && h("button", { class: "perigo", onclick: () => confirmar("Cancelar a assinatura de " + s.buyerName + "?",
              "O banco para de cobrar. Quem já pagou usa até o fim do período. Não devolve dinheiro e não dá para desfazer.", "Cancelar assinatura",
              () => chamar(`/admin/subscriptions/${s.id}/cancel`, { method: "POST" })) }, "Cancelar"))]), "Nenhuma assinatura ainda."),
      paginas(p, (n) => { filtroAssinatura.page = n; navegar(); })),
  ];
}

/* -------------------------------------------------------------- produtos */
async function produtos() {
  const lista = await chamar("/admin/products");
  return [
    h("div", { class: "linha" }, h("h1", {}, "Produtos"), h("button", { class: "principal", onclick: () => editarProduto() }, "Novo produto")),
    h("section", { class: "cartao" },
      tabela([["Produto"], ["Tipo"], ["Situação"], ["Preço", "valor"], [""]],
        lista.map((p) => [h("span", {}, p.name, h("small", {}, p.slug), p.file && h("small", {}, `ZIP: ${p.file.name}`)), p.billingType === "AVULSO" ? "Pagamento único" : h("span", {}, "Plano", h("small", {}, p.acceptsSinglePix ? "Pix Automático ou Pix único" : "Pix Automático")), selo(p.status),
          h("span", {}, reais(p.priceCents), p.frequency && h("small", {}, FREQUENCIA[p.frequency])),
          h("button", { onclick: () => editarProduto(p), "aria-label": "Editar " + p.name }, "Editar")]), "Nenhum produto.")),
  ];
}

const MAXIMO_ZIP = 100; // MB, o mesmo de sementinha.downloads.max-size
const megas = (bytes) => (bytes / 1024 / 1024).toLocaleString("pt-BR", { maximumFractionDigits: 1 }) + " MB";
const emReais = (centavos) => centavos == null ? "" : (centavos / 100).toLocaleString("pt-BR", { minimumFractionDigits: 2 });
function emCentavos(texto) {
  if (!texto.trim()) return null;
  const limpo = texto.replace(/[R$\s.]/g, "").replace(",", ".");
  if (!/^\d+(\.\d{1,2})?$/.test(limpo)) throw new Error("Escreva o preço assim: 19,90");
  return Math.round(Number(limpo) * 100);
}

function editarProduto(p) {
  const erro = h("p", { class: "erro", role: "alert" });
  const campo = (nome, rotulo, valor, extra = {}, nota) => h("label", { class: extra.classe }, rotulo, h("input", { name: nome, value: valor ?? "", ...extra, classe: null }), nota && h("small", {}, nota));
  const escolha = (nome, rotulo, atual, lista) => h("label", {}, rotulo, h("select", { name: nome }, lista.map(([v, texto]) => h("option", { value: v, selected: v === atual }, texto))));
  const frequencia = escolha("frequency", "Cobra a cada", p?.frequency ?? "MENSAL", [["MENSAL", "Mês"], ["TRIMESTRAL", "3 meses"], ["SEMESTRAL", "6 meses"], ["ANUAL", "Ano"]]);
  const tipo = escolha("billingType", "Tipo", p?.billingType ?? "AVULSO", [["AVULSO", "Pagamento único (Pix)"], ["ASSINATURA", "Plano (Pix Automático)"]]);
  const unico = escolha("acceptsSinglePix", "Aceita Pix único", String(p?.acceptsSinglePix ?? true), [["true", "Sim, sem renovar"], ["false", "Não, só o automático"]]);
  const ajustar = () => { frequencia.hidden = unico.hidden = $("select", tipo).value === "AVULSO"; };
  $("select", tipo).addEventListener("change", ajustar);
  ajustar();
  let salvo = p;
  abrirJanela(h("form", { onsubmit: async (e) => {
    e.preventDefault();
    const d = Object.fromEntries(new FormData(e.target)), botao = $("button.principal", e.target);
    const { zip } = d;
    delete d.zip;
    botao.disabled = true;
    erro.textContent = "";
    try {
      if (zip.size > MAXIMO_ZIP * 1024 * 1024) throw new Error(`Esse ZIP tem ${megas(zip.size)}. O máximo é ${MAXIMO_ZIP} MB.`);
      const body = { ...d, frequency: d.billingType === "ASSINATURA" ? d.frequency : null, acceptsSinglePix: d.billingType === "ASSINATURA" && d.acceptsSinglePix === "true", priceCents: emCentavos(d.price), compareAtCents: emCentavos(d.compareAt), description: d.description || null, imageUrl: d.imageUrl || null, sortOrder: Number(d.sortOrder) || 0 };
      delete body.price; delete body.compareAt;
      // Se só o ZIP falhar, tentar de novo não cria outro produto.
      const gravar = (status) => chamar("/admin/products" + (salvo ? "/" + salvo.id : ""), { method: salvo ? "PUT" : "POST", body: { ...body, status } });
      // Produto novo com ZIP só vai à venda depois que o arquivo chegou.
      if (!salvo) salvo = await gravar(zip.size ? "INATIVO" : body.status);
      if (zip.size) {
        botao.textContent = "Enviando o ZIP…";
        await chamar(`/admin/products/${salvo.id}/file?name=${encodeURIComponent(zip.name)}`, { method: "PUT", body: zip });
      }
      await gravar(body.status);
      janela.close();
      navegar();
    } catch (falha) { erro.textContent = falha.message; botao.disabled = false; botao.textContent = "Salvar"; }
  } },
  h("h2", {}, p ? "Editar produto" : "Novo produto"),
  h("div", { class: "campos" },
    campo("name", "Nome", p?.name, { required: true, maxlength: 120 }),
    campo("slug", "Endereço", p?.slug, { required: true, pattern: "[a-z0-9]+(-[a-z0-9]+)*", placeholder: "clube-sementinha" }, "Letras minúsculas, números e hífen"),
    tipo, frequencia, unico,
    campo("price", "Preço (R$)", emReais(p?.priceCents), { required: true, inputmode: "decimal", placeholder: "19,90" }, p && "Vale para as próximas vendas"),
    campo("compareAt", "Preço antigo riscado (R$)", emReais(p?.compareAtCents), { inputmode: "decimal" }, "Opcional"),
    campo("accessKey", "Libera no aplicativo", p?.accessKey, { required: true, pattern: "[a-z0-9\\-]+", placeholder: "kit-de-ferias" }, "completa = todos os desenhos. Para vender só o ZIP, repita o endereço do produto"),
    escolha("status", "Situação", p?.status ?? "INATIVO", [["ATIVO", "À venda"], ["INATIVO", "Escondido"]]),
    campo("imageUrl", "Imagem", p?.imageUrl, { type: "url", placeholder: "https://" }, "Opcional"),
    campo("sortOrder", "Ordem na lista", p?.sortOrder ?? 0, { type: "number" }),
    h("label", { class: "inteiro" }, "Descrição", h("textarea", { name: "description", rows: 3, maxlength: 2000 }, p?.description ?? "")),
    h("label", { class: "inteiro" }, "ZIP que a compra entrega", h("input", { type: "file", name: "zip", accept: ".zip,application/zip" }),
      h("small", {}, p?.file ? `Agora: ${p.file.name}, ${megas(p.file.sizeBytes)}. Escolha outro só se for trocar; quem já comprou recebe o novo.` : `Opcional, até ${MAXIMO_ZIP} MB. Quem pagar recebe um link para baixar.`))),
  erro, h("div", { class: "linha fim" }, p?.file && h("button", { type: "button", class: "perigo", onclick: () => { janela.close(); confirmar("Tirar o ZIP?", "Quem já comprou também deixa de baixar.", "Tirar o ZIP", () => chamar(`/admin/products/${p.id}/file`, { method: "DELETE" })); } }, "Tirar o ZIP"),
    fechar("Voltar"), h("button", { class: "principal" }, "Salvar"))));
}

/* ------------------------------------------------------------- desenhos */
const ARTE = ["capa.webp", "linhas.webp", "mapa.bin", "mapa.raw", "areas.json"];

async function desenhos() {
  const [lista, itens] = await Promise.all([chamar("/admin/drawings"), chamar("/admin/products")]);
  const preco = (d) => {
    const p = itens.find((x) => x.id === d.productId);
    return d.free ? "Grátis" : h("button", { onclick: () => editarProduto(p), "aria-label": "Preço de " + d.title }, `${reais(p.priceCents)} · ${p.status === "ATIVO" ? "à venda" : "escondido"}`);
  };
  return [
    h("div", { class: "linha" }, h("h1", {}, "Desenhos"), h("button", { class: "principal", onclick: () => editarDesenho() }, "Novo desenho")),
    h("p", { class: "suave" }, "A arte dos desenhos pagos só é entregue a quem comprou o desenho ou tem a assinatura em dia."),
    h("section", { class: "cartao" },
      tabela([[""], ["Desenho"], ["No aplicativo"], ["Venda avulsa"], [""]],
        lista.map((d) => [d.status === "ATIVO" ? h("img", { class: "mini", src: `/api/v1/drawings/${d.slug}/files/capa.webp`, alt: "", loading: "lazy" }) : "",
          h("span", {}, d.title, h("small", {}, d.bibleReference)),
          h("span", {}, h("span", { class: "selo " + (d.status === "ATIVO" ? "bom" : "") }, d.status === "ATIVO" ? "Aparece" : "Escondido"), d.missingFiles.length > 0 && h("small", {}, "falta " + d.missingFiles.join(", "))),
          preco(d), h("button", { onclick: () => editarDesenho(d), "aria-label": "Editar " + d.title }, "Editar")]), "Nenhum desenho ainda.")),
  ];
}

function editarDesenho(d) {
  const erro = h("p", { class: "erro", role: "alert" });
  const campo = (nome, rotulo, valor, extra = {}, nota) => h("label", {}, rotulo, h("input", { name: nome, value: valor ?? "", required: true, ...extra }), nota && h("small", {}, nota));
  const longo = (nome, rotulo, valor, limite) => h("label", { class: "inteiro" }, rotulo, h("textarea", { name: nome, rows: 2, required: true, maxlength: limite }, valor ?? ""));
  const escolha = (nome, rotulo, atual, lista) => h("label", {}, rotulo, h("select", { name: nome }, lista.map(([v, texto]) => h("option", { value: v, selected: v === atual }, texto))));
  const gratis = escolha("free", "Acesso", String(d?.free ?? false), [["false", "Pago (avulso ou assinatura)"], ["true", "Grátis para todos"]]);
  const preco = campo("price", "Preço avulso (R$)", "", { inputmode: "decimal", placeholder: "4,90" }, "Depois, mude na lista de desenhos");
  const ajustar = () => { preco.hidden = $("select", gratis).value === "true" || Boolean(d?.productId); $("input", preco).required = !preco.hidden; };
  $("select", gratis).addEventListener("change", ajustar);
  ajustar();
  let salvo = d;
  abrirJanela(h("form", { onsubmit: async (e) => {
    e.preventDefault();
    const form = new FormData(e.target), v = Object.fromEntries(form), botao = $("button.principal", e.target);
    const arte = form.getAll("arte").filter((a) => a.size > 0);
    botao.disabled = true;
    erro.textContent = "";
    try {
      const ficha = { slug: d?.slug ?? v.slug, title: v.title, bibleReference: v.bibleReference, theme: v.theme, scene: v.scene, invitation: v.invitation, question: v.question,
        lessonValue: v.lessonValue, lesson: v.lesson, free: v.free === "true", sortOrder: Number(v.sortOrder) || 0, priceCents: preco.hidden ? null : emCentavos(v.price) };
      // Cria escondido, envia a arte e só então mostra no aplicativo.
      if (!salvo) salvo = await chamar("/admin/drawings", { method: "POST", body: { ...ficha, status: "INATIVO" } });
      if (arte.length) {
        const envio = new FormData();
        arte.forEach((a) => envio.append("files", a, a.name));
        await chamar(`/admin/drawings/${salvo.id}/files`, { method: "POST", body: envio });
      }
      await chamar("/admin/drawings/" + salvo.id, { method: "PUT", body: { ...ficha, slug: salvo.slug, status: v.status } });
      janela.close();
      navegar();
    } catch (falha) { erro.textContent = falha.message; botao.disabled = false; }
  } },
  h("h2", {}, d ? "Editar desenho" : "Novo desenho"),
  h("div", { class: "campos" },
    campo("title", "Título", d?.title, { maxlength: 100 }),
    campo("slug", "Endereço", d?.slug, { maxlength: 50, pattern: "[a-z0-9]+(-[a-z0-9]+)*", disabled: Boolean(d), placeholder: "daniel" }, d ? "Não muda depois de criado" : "Letras minúsculas, números e hífen"),
    gratis, escolha("status", "No aplicativo", d?.status ?? "ATIVO", [["ATIVO", "Aparece"], ["INATIVO", "Escondido"]]),
    preco,
    campo("bibleReference", "Passagem", d?.bibleReference, { maxlength: 120, placeholder: "Daniel 6, versículos 1 a 23" }),
    campo("theme", "Tema", d?.theme, { maxlength: 60 }),
    campo("lessonValue", "Valor ensinado", d?.lessonValue, { maxlength: 120 }),
    campo("sortOrder", "Ordem na lista", d?.sortOrder ?? 0, { type: "number", required: false }),
    longo("scene", "Cena", d?.scene, 500), longo("lesson", "Lição", d?.lesson, 500), longo("invitation", "Convite", d?.invitation, 300), longo("question", "Pergunta para a família", d?.question, 300),
    h("label", { class: "inteiro" }, "Arte", h("input", { type: "file", name: "arte", multiple: true, accept: ".webp,.bin,.raw,.json", required: !d }), h("small", {}, (d ? "Só se for trocar. " : "Selecione os 5 de uma vez: ") + ARTE.join(", ")))),
  erro, h("div", { class: "linha fim" }, fechar("Voltar"), h("button", { class: "principal" }, "Salvar"))));
}

/* --------------------------------------------------------------- cupons */
const descontoCupom = (c) => c.discountType === "PERCENTUAL" ? c.discountValue + "%" : reais(c.discountValue);
const diaLocal = (d) => d && d.split("-").reverse().join("/");
const validade = (c) => [c.startsOn && "de " + diaLocal(c.startsOn), c.endsOn ? "até " + diaLocal(c.endsOn) : "sem vencimento"].filter(Boolean).join(" ");

async function cupons() {
  const [lista, itens] = await Promise.all([chamar("/admin/coupons"), chamar("/admin/products")]);
  const nome = (id) => itens.find((p) => p.id === id)?.name ?? "?";
  return [
    h("div", { class: "linha" }, h("h1", {}, "Cupons"), h("button", { class: "principal", onclick: () => editarCupom(null, itens) }, "Novo cupom")),
    h("section", { class: "cartao" },
      tabela([["Cupom"], ["Desconto"], ["Vale para"], ["Validade"], ["Situação"], ["Usos", "valor"], ["Vendeu", "valor"], [""]],
        lista.map((c) => [h("strong", {}, c.code), h("span", {}, descontoCupom(c), h("small", {}, c.appliesTo === "TODAS_COBRANCAS" ? "em todas as cobranças" : "na primeira cobrança")),
          c.productIds.length ? c.productIds.map(nome).join(", ") : "Todos os produtos", validade(c),
          h("span", { class: "selo " + (c.status === "ATIVO" ? "bom" : "") }, c.status === "ATIVO" ? "Ligado" : "Desligado"),
          c.maxUses ? `${inteiro(c.uses)} de ${inteiro(c.maxUses)}` : inteiro(c.uses), reais(c.revenueCents),
          h("button", { onclick: () => editarCupom(c, itens), "aria-label": "Editar " + c.code }, "Editar")]), "Nenhum cupom ainda.")),
  ];
}

function editarCupom(c, itens) {
  const erro = h("p", { class: "erro", role: "alert" });
  const campo = (nome, rotulo, valor, extra = {}, nota) => h("label", {}, rotulo, h("input", { name: nome, value: valor ?? "", ...extra }), nota && h("small", {}, nota));
  const escolha = (nome, rotulo, atual, lista) => h("label", {}, rotulo, h("select", { name: nome }, lista.map(([v, texto]) => h("option", { value: v, selected: v === atual }, texto))));
  abrirJanela(h("form", { onsubmit: async (e) => {
    e.preventDefault();
    const form = new FormData(e.target), d = Object.fromEntries(form), botao = $("button.principal", e.target);
    botao.disabled = true;
    try {
      if (d.discountType === "PERCENTUAL" && !/^[1-9]\d?$/.test(d.discount.replace("%", "").trim())) throw new Error("Escreva a porcentagem de 1 a 99, sem vírgula.");
      await chamar("/admin/coupons" + (c ? "/" + c.id : ""), { method: c ? "PUT" : "POST", body: {
        code: d.code, discountType: d.discountType, discountValue: d.discountType === "PERCENTUAL" ? parseInt(d.discount, 10) : emCentavos(d.discount),
        appliesTo: d.appliesTo, startsOn: d.startsOn || null, endsOn: d.endsOn || null, maxUses: d.maxUses ? Number(d.maxUses) : null,
        oncePerCustomer: d.oncePerCustomer === "true", status: d.status, productIds: form.getAll("productIds"),
      } });
      janela.close();
      navegar();
    } catch (falha) { erro.textContent = falha.message; botao.disabled = false; }
  } },
  h("h2", {}, c ? "Editar cupom" : "Novo cupom"),
  h("div", { class: "campos" },
    campo("code", "Código", c?.code, { required: true, minlength: 3, maxlength: 40, placeholder: "BEMVINDO10", autocapitalize: "characters" }, "O que a pessoa digita"),
    escolha("status", "Situação", c?.status ?? "ATIVO", [["ATIVO", "Ligado"], ["INATIVO", "Desligado"]]),
    escolha("discountType", "Tipo de desconto", c?.discountType ?? "PERCENTUAL", [["PERCENTUAL", "Porcentagem (%)"], ["VALOR", "Valor em reais"]]),
    campo("discount", "Desconto", c && (c.discountType === "VALOR" ? emReais(c.discountValue) : c.discountValue), { required: true, inputmode: "decimal", placeholder: "10" }, "10 = 10% ou R$ 10,00, conforme o tipo"),
    escolha("appliesTo", "No Pix Automático", c?.appliesTo ?? "PRIMEIRA_COBRANCA", [["PRIMEIRA_COBRANCA", "Só na primeira cobrança"], ["TODAS_COBRANCAS", "Em todas as cobranças"]]),
    escolha("oncePerCustomer", "Uso por pessoa", String(c?.oncePerCustomer ?? true), [["true", "Uma vez"], ["false", "Quantas quiser"]]),
    campo("startsOn", "Primeiro dia", c?.startsOn, { type: "date" }, "Vazio: já vale"),
    campo("endsOn", "Último dia", c?.endsOn, { type: "date" }, "Vazio: não vence"),
    campo("maxUses", "Limite de vendas", c?.maxUses, { type: "number", min: 1 }, "Vazio: sem limite"),
    h("fieldset", { class: "inteiro" }, h("legend", {}, "Vale para (nada marcado = todos)"), itens.map((p) =>
      h("label", { class: "marcar" }, h("input", { type: "checkbox", name: "productIds", value: p.id, checked: c?.productIds.includes(p.id) }), p.name)))),
  erro, h("div", { class: "linha fim" }, fechar("Voltar"), h("button", { class: "principal" }, "Salvar"))));
}

/* ----------------------------------------------------------------- woovi */
let paginaWoovi = 0;
async function woovi() {
  const [s, p] = await Promise.all([chamar("/admin/woovi/status"), chamar("/admin/woovi/events?page=" + paginaWoovi)]);
  const modos = { SIMULADO: "Simulado", TESTE: "Teste", PRODUCAO: "Valendo", NAO_CONFIGURADO: "Não ligada" };
  return [
    h("h1", {}, "Woovi"),
    h("section", { class: "numeros" }, numero("Situação", modos[s.mode]), numero("Último aviso de pagamento", s.lastWebhookAt ? data(s.lastWebhookAt) : "Nenhum")),
    h("section", { class: "cartao" }, h("div", { class: "linha" }, h("h2", {}, "Avisos recebidos")),
      tabela([["Quando"], ["Aviso"], ["Resultado"], ["Observação"]], p.items.map((e) => [data(e.receivedAt), e.event, selo(e.outcome), e.reason ?? ""]),
        "Nenhum aviso ainda. Cadastre o webhook na Woovi apontando para " + location.origin + "/api/v1/webhooks/woovi"),
      paginas(p, (n) => { paginaWoovi = n; navegar(); })),
  ];
}

/* ---------------------------------------------------------------- admins */
async function admins() {
  const [lista, eu] = await Promise.all([chamar("/admin/admins"), chamar("/auth/me")]);
  return [
    h("div", { class: "linha" }, h("h1", {}, "Admins"), h("button", { onclick: trocarSenha }, "Trocar minha senha"), h("button", { class: "principal", onclick: novoAdmin }, "Novo admin")),
    h("section", { class: "cartao" }, tabela([["Nome"], ["Último acesso"], ["Situação"], [""]],
      lista.map((a) => [h("span", {}, a.name, h("small", {}, a.email)), data(a.lastLoginAt), h("span", { class: "selo " + (a.active ? "bom" : "") }, a.active ? "Ativo" : "Desligado"),
        a.id === eu.id ? h("span", { class: "suave" }, "você") : a.active
          ? h("button", { class: "perigo", onclick: () => confirmar(`Desligar ${a.name}?`, "A pessoa sai do painel na hora. Dá para ligar de novo depois.", "Desligar", () => ligar(a, false)) }, "Desligar")
          : h("button", { onclick: () => ligar(a, true).then(navegar) }, "Ligar")]), "")),
  ];
}
const ligar = (a, active) => chamar("/admin/admins/" + a.id, { method: "PATCH", body: { active } });

function formulario(titulo, campos, acao, enviar) {
  const erro = h("p", { class: "erro", role: "alert" });
  abrirJanela(h("form", { onsubmit: async (e) => {
    e.preventDefault();
    const botao = $("button.principal", e.target);
    botao.disabled = true;
    try { await enviar(Object.fromEntries(new FormData(e.target))); if (janela.open) janela.close(); }
    catch (falha) { erro.textContent = falha.message; botao.disabled = false; }
  } }, h("h2", {}, titulo), campos.map(([nome, rotulo, extra]) => h("label", {}, rotulo, h("input", { name: nome, required: true, ...extra }))), erro,
  h("div", { class: "linha fim" }, fechar("Voltar"), h("button", { class: "principal" }, acao))));
}
const NOVA = { type: "password", minlength: 10, maxlength: 72, autocomplete: "new-password" };
const novoAdmin = () => formulario("Novo admin", [["name", "Nome", { maxlength: 120 }], ["email", "E-mail", { type: "email" }], ["password", "Senha (10 letras ou mais)", NOVA]], "Criar",
  async (body) => { await chamar("/admin/admins", { method: "POST", body }); navegar(); });
const trocarSenha = () => formulario("Trocar minha senha", [["currentPassword", "Senha atual", { type: "password", autocomplete: "current-password" }], ["newPassword", "Senha nova (10 letras ou mais)", NOVA]], "Trocar",
  async (body) => { await chamar("/auth/password", { method: "POST", body }); sessao.token = null; mostrarLogin("Senha trocada. Entre com a nova."); });

/* ---------------------------------------------------------------- início */
sessao.token ? abrir().catch(() => {}) : mostrarLogin();
