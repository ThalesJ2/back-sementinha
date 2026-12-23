/*
 * Conta as visitas do site da Sementinha. Não usa cookie e não guarda nome, e-mail nem IP:
 * só um número aleatório neste navegador.
 *
 * Coloque antes do </body>, no site e na página de compra:
 *   <script src="https://ENDERECO-DA-API/rastreio.js" defer></script>
 *
 * Não coloque nas telas em que a criança pinta.
 *
 *   sementinha.produtoVisto("sementinha-completa")    quando a pessoa vê o preço
 *   sementinha.checkoutAberto("sementinha-completa")  quando abre a compra
 *   sementinha.visitorId                              mande no checkout, para saber de onde veio a venda
 */
(function () {
  "use strict";
  var api = new URL(document.currentScript.src).origin + "/api/v1/public/events";
  var CHAVE = "sementinha_visitante";
  var recusou = navigator.globalPrivacyControl === true || navigator.doNotTrack === "1";

  function novoId() {
    if (crypto.randomUUID) return crypto.randomUUID();
    var b = crypto.getRandomValues(new Uint8Array(16));
    b[6] = (b[6] & 15) | 64;
    b[8] = (b[8] & 63) | 128;
    var h = Array.from(b, function (x) { return (x + 256).toString(16).slice(1); }).join("");
    return [h.slice(0, 8), h.slice(8, 12), h.slice(12, 16), h.slice(16, 20), h.slice(20)].join("-");
  }

  function visitante() {
    try {
      var id = localStorage.getItem(CHAVE);
      if (!/^[0-9a-f-]{36}$/.test(id || "")) {
        id = novoId();
        localStorage.setItem(CHAVE, id);
      }
      return id;
    } catch (semArmazenamento) {
      return novoId();
    }
  }

  var id = recusou ? null : visitante();
  var url = new URLSearchParams(location.search);

  function enviar(type, productSlug) {
    if (recusou) return;
    fetch(api, {
      method: "POST",
      keepalive: true,
      credentials: "omit",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({
        visitorId: id,
        type: type,
        path: location.pathname,
        productSlug: productSlug,
        referrer: document.referrer.indexOf(location.origin) === 0 ? null : document.referrer || null,
        utmSource: url.get("utm_source"),
        utmMedium: url.get("utm_medium"),
        utmCampaign: url.get("utm_campaign"),
        utmContent: url.get("utm_content"),
        utmTerm: url.get("utm_term")
      })
    }).catch(function () { /* a visita nunca atrapalha o site */ });
  }

  window.sementinha = {
    visitorId: id,
    produtoVisto: function (slug) { enviar("PRODUTO_VISTO", slug); },
    checkoutAberto: function (slug) { enviar("CHECKOUT_ABERTO", slug); }
  };

  enviar("PAGINA_VISTA");
  setInterval(function () {
    if (document.visibilityState === "visible") enviar("SINAL_DE_VIDA");
  }, 45000);
})();
