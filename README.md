# Sementinha · back-end de vendas

Preços, planos, cupons, checkout com Pix e Pix Automático (Woovi), login do cliente com Google, contagem de visitas
e painel dos admins.

Java 21, Spring Boot 4, PostgreSQL. Swagger em `/swagger-ui.html`, painel em `/painel/`, conta do cliente em `/conta/`.

## Rodar no computador

```sh
./rodar-local.sh
```

Na primeira vez ele cria o `.env` com senhas aleatórias, sobe um banco só deste projeto (porta 5435) e abre em
http://localhost:8090/painel/. O login inicial está no `.env` (`ADMIN_EMAIL` e `ADMIN_PASSWORD`).

Começa em **modo simulado**: nenhum Pix é de verdade. Para fingir que um pedido foi pago:
`POST /api/v1/dev/orders/{id}/pay`, no Swagger. Para entrar na conta do cliente
sem o Google: o botão de teste em `/conta/`. Nada disso existe fora do modo simulado.

Testes (sobem um PostgreSQL próprio, sem Docker): `./mvnw test`

## Rotas públicas (site e aplicativo)

| Rota | Para quê |
|---|---|
| `GET /api/v1/public/products` e `/{slug}` | Preço dos produtos |
| `POST /api/v1/public/checkout` | Compra: devolve o Pix copia e cola e o QR Code |
| `POST /api/v1/public/coupons/check` | Preço com o cupom, antes de comprar |
| `GET /api/v1/public/orders/{id}` | Situação do pedido e o que ele libera (`access.granted`) |
| `GET /api/v1/public/orders/{id}/qrcode.svg` | Imagem do QR Code |
| `GET /api/v1/public/downloads/{token}` e `/file` | O ZIP da compra (a página `/baixar/` usa sozinha) |
| `POST /api/v1/public/purchases/restore` | Recupera a compra em outro aparelho (e-mail + CPF ou código) |
| `GET /api/v1/public/login-config` | ID do Google para o botão de login |
| `POST /api/v1/public/events` | Visitas (o `/rastreio.js` chama sozinho) |

Exemplo no site:

```js
const API = "https://ENDERECO-DA-API/api/v1/public";
const chave = crypto.randomUUID();          // uma por tentativa de compra: clique duplo não gera dois pedidos
const pedido = await (await fetch(`${API}/checkout`, {
  method: "POST",
  headers: { "Content-Type": "application/json", "Idempotency-Key": chave },
  body: JSON.stringify({
    productSlug: "sementinha-completa",
    paymentMethod: "PIX",                   // uma das paymentMethods do produto; sem isso, vale a primeira
    couponCode: "BEMVINDO10",               // opcional
    buyer: { name, email },                 // no PIX_AUTOMATICO: também cpf, phone e address
    visitorId: window.sementinha?.visitorId // para saber de onde veio a venda
  })
})).json();
// Mostre pedido.pix.copyPaste e a imagem de pedido.pix.qrCodePath, e consulte
// GET /orders/{pedido.id} a cada 3 a 5 segundos até status === "PAGO".
```

## Planos e formas de pagamento

Os planos mensal, trimestral, semestral e anual já estão cadastrados, **escondidos e com preços de exemplo**. Em
**Produtos**, confira o preço e mude para "À venda".

| Forma | Como funciona | Dados pedidos |
|---|---|---|
| `PIX_AUTOMATICO` | O banco cobra sozinho a cada período | nome, e-mail, CPF, telefone e endereço |
| `PIX` | Um Pix paga um período; não renova. Pagar de novo antes do fim soma os dias | nome e e-mail |

## Desenhos

A arte paga fica **no banco**, nunca no site nem no aplicativo. O back-end entrega cada arquivo só depois de conferir a
compra.

| Rota | Para quê |
|---|---|
| `GET /api/v1/drawings` | Catálogo: textos, capa, preço e o que a pessoa já pode pintar |
| `GET /api/v1/drawings/{slug}/files/{arquivo}` | `capa.webp` (aberta), `linhas.webp`, `mapa.bin`, `mapa.raw`, `areas.json` |

| A pessoa | Recebe a arte |
|---|---|
| Qualquer uma | só dos desenhos grátis |
| Comprou um desenho | daquele, para sempre, mesmo se ele sair do catálogo |
| Tem a assinatura em dia (ou a Completa) | de todos os que estão no catálogo |

**No aplicativo, quando for refatorado:**

1. Tire `public/arte` e `arte-fonte` do projeto e monte as telas com `GET /drawings`.
2. O adulto entra com o Google na área da família; mande o token em `Authorization` no catálogo e em cada arquivo pago.
   Imagem paga não abre num `<img src>` direto: baixe com `fetch` e use `URL.createObjectURL`.
3. Guarde os arquivos no aparelho para pintar sem internet. Depois de `offlineUntil`, consulte o catálogo de novo antes
   de abrir; se vier `unlocked: false`, apague a cópia. `null` = pode abrir sempre.
4. Para comprar, use `offer.productSlug` no checkout. `slug` e `version` são os mesmos de hoje: as pinturas salvas continuam.

**Desenho novo:** aba **Desenhos** do painel, com os 5 arquivos que o `npm run arte` do aplicativo gera. O pago já ganha
um produto próprio, escondido, para você conferir o preço e pôr à venda.

**Colocar os 12 primeiros no servidor:** `node scripts/enviar-desenhos.mjs https://ENDERECO-DA-API`, com `ADMIN_EMAIL` e
`ADMIN_PASSWORD` de lá. Envia a pasta `desenhos/`, que não vai para o git. Para refazer a pasta:
`node scripts/copiar-desenhos-do-app.mjs ../AppSementinha-Desenho`.

Cada conta baixa até 200 arquivos pagos por dia (`DRAWINGS_DAILY_DOWNLOADS`). Quem pagou ainda pode copiar o que recebeu;
o que o sistema impede é baixar sem pagar.

## ZIP da compra

Em **Produtos**, escolha o ZIP que a compra entrega (até 100 MB). Ele fica no banco, sem endereço público. Produto que só
vende o ZIP precisa de uma chave própria em "Libera no aplicativo": com `completa`, a compra abre todos os desenhos.

Depois de pago, `GET /public/orders/{id}` traz `download.path`. No site, mostre o botão:

```js
if (pedido.download) botao.href = "https://ENDERECO-DA-API" + pedido.download.path;
```

O mesmo link está em `/conta/` e, para o atendimento, na aba **Vendas > Ver > Copiar o link**.

- O link é assinado e vale 24 horas (`DOWNLOAD_LINK_TTL`). Venceu, é só pegar outro: a compra não vence junto.
- A compra é conferida a cada clique. Assinatura encerrada para de baixar.
- Cada compra baixa até 10 vezes por dia (`DOWNLOAD_DAILY_LIMIT`), somando todos os links dela.
- Trocar o ZIP entrega o novo também a quem já comprou. Tirar o ZIP corta o download de todos.
- Quem recebe o link consegue baixar enquanto ele vale; o que o sistema impede é baixar sem compra.

## Cupons

Em **Cupons**: porcentagem ou valor em reais, validade, limite de vendas, uma vez por pessoa e produtos em que vale.
No Pix Automático o desconto pode ser só na primeira cobrança (depois o sistema pede à Woovi para voltar ao preço
cheio, e insiste até ela aceitar) ou em todas. A cobrança nunca fica abaixo de R$ 1,00.

## Login do cliente com Google

1. Em https://console.cloud.google.com, no projeto da Sementinha: **APIs e serviços > Credenciais > Criar credenciais >
   ID do cliente OAuth > Aplicativo da Web**.
2. Em **Origens JavaScript autorizadas**, coloque o endereço do site e o da API. Para testar aqui: `http://localhost` e
   `http://localhost:8090`.
3. Copie o ID do cliente para `GOOGLE_CLIENT_IDS` no `.env` e reinicie. A chave secreta do Google não é usada.

A página `/conta/` já está pronta: compras, forma de pagamento, mensalidades pagas e cancelamento. Para fazer a sua, mande
o `credential` do botão do Google para `POST /api/v1/customer/auth/google` e use o `accessToken` como `Bearer`:

| Rota | Para quê |
|---|---|
| `GET /api/v1/customer/me` | Quem está logado |
| `GET /api/v1/customer/purchases` | Compras, forma de pagamento e mensalidades pagas |
| `GET /api/v1/customer/access` | O que o aplicativo pode liberar |
| `POST /api/v1/customer/purchases/{id}/cancel` | Cancela o próprio Pix Automático |
| `POST /api/v1/customer/purchases/claim` | Traz uma compra feita com outro e-mail |
| `POST /api/v1/customer/auth/logout` | Sai em todos os aparelhos |

O login é opcional para comprar. Mandando o token no checkout, a compra já entra na conta. Compra sem login aparece
sozinha quando o e-mail é Gmail ou Google Workspace; nos outros, a pessoa informa o CPF ou o código do pedido, porque o
Google não garante quem é o dono do e-mail. O login é do adulto: não peça na tela da criança.

## Contar as visitas

No site e na página de compra, antes do `</body>`:

```html
<script src="https://ENDERECO-DA-API/rastreio.js" defer></script>
```

Quando a pessoa vê o preço, `sementinha.produtoVisto("sementinha-completa")`; quando abre a compra,
`sementinha.checkoutAberto("sementinha-completa")`. Os links para divulgar saem prontos da aba
**Origens** do painel: `utm_source` (rede), `utm_medium` (lugar do link), `utm_campaign` (série ou promoção) e
`utm_content` (o vídeo). A mesma aba mostra visitantes, vendas e faturamento de cada um
(`GET /api/v1/admin/acquisition?groupBy=ORIGEM,CAMPANHA,CONTEUDO`).

A venda é da última origem conhecida nos 30 dias antes da compra, desde que a página de compra mande o `visitorId`.

O script guarda só um número aleatório no navegador. Não grava nome, e-mail nem IP. **Não coloque nas telas em que a
criança pinta**: o site promete que o aplicativo não pede dados.

## Ligar a Woovi

1. Na conta da Sementinha, em **API/Plugins**, crie um AppID.
2. No `.env`: `WOOVI_SIMULATED=false`, `WOOVI_APP_ID=...` e `WOOVI_BASE_URL` (teste: `https://api.woovi-sandbox.com`;
   valendo: `https://api.openpix.com.br`).
3. Cadastre um webhook para `https://ENDERECO-DA-API/api/v1/webhooks/woovi` em cada evento:
   `OPENPIX:CHARGE_COMPLETED`, `OPENPIX:CHARGE_COMPLETED_NOT_SAME_CUSTOMER_PAYER`, `OPENPIX:CHARGE_EXPIRED`,
   `PIX_AUTOMATIC_APPROVED`, `PIX_AUTOMATIC_REJECTED`, `PIX_AUTOMATIC_COBR_COMPLETED`, `PIX_AUTOMATIC_COBR_REJECTED`.
4. Confira na aba **Woovi** do painel se os avisos chegam.

O sistema confere a assinatura de todo aviso. Se um aviso se perder, ele pergunta à Woovi a cada poucos minutos.

## Colocar no ar

`Dockerfile` pronto (Railway, Render, servidor próprio). Precisa de um PostgreSQL e das variáveis do `.env.example`;
em `CORS_ALLOWED_ORIGINS`, o endereço do site e do aplicativo. As tabelas são criadas sozinhas na primeira subida.

## Regras que vale conhecer

- **Dinheiro em centavos** (`1990` = R$ 19,90). O preço vem sempre do cadastro, nunca do site.
- **Mudar o preço** vale só para vendas novas. Pedido e assinatura já feitos não mudam.
- **Mudar ou desligar um cupom** não mexe em quem já comprou.
- **Pagamento menor que o valor** não libera nada e aparece como Rejeitado na aba Woovi.
- **Assinatura:** o acesso vai até o fim do período pago, mais 8 dias enquanto o banco tenta cobrar de novo.
  Cancelada, vai só até o fim do período pago.
- **Devolver dinheiro** ainda é feito no site da Woovi, e a devolução não aparece no painel.

## Pastas

```
catalog/   produtos e preços
sales/     checkout, pedidos, assinaturas; SalesLedger é o único que muda a situação de um pedido
woovi/     chamadas à Woovi, avisos (webhook) e conferência automática
drawings/  desenhos: catálogo, arte e quem pode baixar
downloads/ ZIP dos produtos e o link de quem comprou
tracking/  visitas
reports/   números do painel
coupons/   cupons e a conta do desconto
customers/ login com Google
security/  login dos admins e tokens
resources/static/painel/   tela do painel (HTML, CSS e JS puros)
resources/static/conta/    conta do cliente
resources/static/baixar/   página do link de download
resources/db/changelog/    tabelas
```
