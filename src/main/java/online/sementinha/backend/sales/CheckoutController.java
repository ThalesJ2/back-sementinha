package online.sementinha.backend.sales;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.WriterException;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import online.sementinha.backend.catalog.PaymentMethod;
import online.sementinha.backend.coupons.CouponService;
import online.sementinha.backend.coupons.Price;
import online.sementinha.backend.security.Tokens;
import online.sementinha.backend.shared.ApiException;
import online.sementinha.backend.shared.Money;
import online.sementinha.backend.shared.RateLimiter;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/public")
@Tag(name = "Público · Checkout")
public class CheckoutController {

	private final CheckoutService service;
	private final OrderView view;
	private final RateLimiter limiter;

	public CheckoutController(CheckoutService service, OrderView view, RateLimiter limiter) {
		this.service = service;
		this.view = view;
		this.limiter = limiter;
	}

	public record CheckoutRequest(
			@Schema(example = "sementinha-completa") @NotBlank String productSlug,
			@Schema(description = "Uma das `paymentMethods` do produto; vazio = a primeira.", nullable = true) PaymentMethod paymentMethod,
			@Schema(description = "Opcional.", example = "BEMVINDO10", nullable = true) @Size(max = 60) String couponCode,
			@NotNull @Valid BuyerRequest buyer,
			@Schema(description = "O mesmo id das visitas, para saber de onde veio a venda. Opcional.", nullable = true) UUID visitorId) {
	}

	@Schema(description = "O adulto que está comprando. Nunca envie dados da criança.")
	public record BuyerRequest(
			@Schema(example = "Maria Souza") @NotBlank @Size(max = 120) String name,
			@Schema(example = "maria@exemplo.com") @NotBlank @Email @Size(max = 180) String email,
			@Schema(description = "Obrigatório só na assinatura.", example = "529.982.247-25") @Size(max = 20) String cpf,
			@Schema(description = "Com DDD. Obrigatório só na assinatura.", example = "(11) 98888-7777") @Size(max = 25) String phone,
			@Schema(description = "Obrigatório só na assinatura. Vai para a Woovi e não fica guardado.") @Valid AddressRequest address) {
	}

	public record AddressRequest(
			@Schema(example = "04556-300") @NotBlank @Pattern(regexp = "\\d{5}-?\\d{3}", message = "CEP inválido") String zipcode,
			@NotBlank @Size(max = 120) String street,
			@NotBlank @Size(max = 20) String number,
			@NotBlank @Size(max = 80) String neighborhood,
			@NotBlank @Size(max = 80) String city,
			@Schema(example = "SP") @NotBlank @Pattern(regexp = "[A-Za-z]{2}", message = "use a sigla do estado") String state,
			@Size(max = 80) String complement) {
	}

	public record CouponCheckRequest(
			@NotBlank @Size(max = 60) String couponCode,
			@Schema(example = "sementinha-completa") @NotBlank String productSlug,
			@Schema(nullable = true) PaymentMethod paymentMethod) {
	}

	public record CouponCheck(String couponCode, PaymentMethod paymentMethod, long listPriceCents, long discountCents,
			@Schema(description = "O que se paga agora.") long amountCents, @Schema(example = "R$ 17,91") String amount,
			@Schema(description = "As próximas cobranças, no Pix Automático.", nullable = true) Long renewalCents,
			@Schema(nullable = true) String renewal) {
	}

	public record RestoreRequest(
			@NotBlank @Email String email,
			@Schema(description = "O CPF usado na compra ou o código do pedido.", example = "SEM-7K3M9Q2X") @NotBlank @Size(max = 30) String document) {
	}

	@PostMapping("/checkout")
	@ResponseStatus(HttpStatus.CREATED)
	@Operation(summary = "Compra um produto e recebe o Pix", description = """
			O preço vem sempre do cadastro, nunca do site.

			**AVULSO:** nome e e-mail bastam. Vem um Pix que vale 1 hora.

			**ASSINATURA com PIX_AUTOMATICO:** pede também CPF, telefone e endereço. A pessoa lê o QR Code, paga a \
			primeira cobrança e autoriza as próximas no banco.

			**ASSINATURA com PIX** (se o plano aceitar): nome e e-mail bastam. Paga um período e não renova.

			O login é opcional. Com o token do cliente em `Authorization`, a compra já fica na conta dele.

			Depois, consulte `GET /orders/{id}` a cada 3 ou 5 segundos até `status` ser `PAGO`.""")
	OrderView.PublicOrder checkout(@Valid @RequestBody CheckoutRequest request,
			@Parameter(description = "Um UUID por tentativa de compra. Repetir a mesma chave devolve o mesmo pedido.")
			@RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKey, @Parameter(hidden = true) @AuthenticationPrincipal Jwt jwt,
			HttpServletRequest http) {
		limiter.acquire("checkout", http.getRemoteAddr(), 10);
		return view.of(service.checkout(request, idempotencyKey, Tokens.customerId(jwt)));
	}

	@PostMapping("/coupons/check")
	@Operation(summary = "Mostra o preço com o cupom, antes de comprar", description = "Não guarda o cupom: quem vale é o checkout. Se não puder usar, 400 com `code` CUPOM_INVALIDO e o motivo em `detail`.")
	CouponCheck coupon(@Valid @RequestBody CouponCheckRequest request,
			@Parameter(hidden = true) @AuthenticationPrincipal Jwt jwt, HttpServletRequest http) {
		limiter.acquire("coupon", http.getRemoteAddr(), 20);
		CheckoutService.Quote quote = service.quote(request.productSlug(), request.paymentMethod(), request.couponCode(),
				new CouponService.Person(null, null, Tokens.customerId(jwt)));
		Price price = quote.price();
		return new CouponCheck(price.coupon().getCode(), quote.method(), price.listCents(), price.discountCents(),
				price.amountCents(), Money.format(price.amountCents()), price.renewalCents(),
				price.renewalCents() == null ? null : Money.format(price.renewalCents()));
	}

	@GetMapping("/orders/{id}")
	@Operation(summary = "Situação do pedido e o que ele libera", description = "Não mostra nenhum dado de quem comprou.")
	ResponseEntity<OrderView.PublicOrder> order(@PathVariable UUID id) {
		return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(view.of(service.get(id)));
	}

	@GetMapping(path = "/orders/{id}/qrcode.svg", produces = "image/svg+xml")
	@Operation(summary = "Imagem do QR Code do Pix")
	ResponseEntity<String> qrCode(@PathVariable UUID id) {
		Order order = service.get(id);
		if (order.getStatus() != OrderStatus.PENDENTE || order.getBrCode() == null) {
			throw ApiException.notFound("Esse pedido não tem Pix para pagar.");
		}
		return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(svg(order.getBrCode()));
	}

	@PostMapping("/purchases/restore")
	@Operation(summary = "Recupera as compras em outro aparelho", description = "E-mail da compra mais o CPF ou o código do pedido. Lista vazia quando nada confere.")
	List<OrderView.PublicOrder> restore(@Valid @RequestBody RestoreRequest request, HttpServletRequest http) {
		limiter.acquire("restore-ip", http.getRemoteAddr(), 5);
		limiter.acquire("restore-email", request.email().strip().toLowerCase(), 5);
		return service.restore(request.email(), request.document()).stream().map(view::of).toList();
	}

	private static String svg(String text) {
		try {
			BitMatrix matrix = new QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0,
					Map.of(EncodeHintType.MARGIN, 4, EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.M));
			StringBuilder path = new StringBuilder();
			for (int y = 0; y < matrix.getHeight(); y++) {
				for (int x = 0; x < matrix.getWidth(); x++) {
					if (matrix.get(x, y)) {
						path.append('M').append(x).append(' ').append(y).append("h1v1h-1z");
					}
				}
			}
			return """
					<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 %1$d %1$d" shape-rendering="crispEdges">\
					<path fill="#fff" d="M0 0h%1$dv%1$dH0z"/><path d="%2$s"/></svg>"""
					.formatted(matrix.getWidth(), path);
		}
		catch (WriterException tooLong) {
			throw new IllegalStateException(tooLong);
		}
	}
}
