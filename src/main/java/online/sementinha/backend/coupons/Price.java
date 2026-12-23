package online.sementinha.backend.coupons;

import online.sementinha.backend.catalog.PaymentMethod;
import online.sementinha.backend.catalog.Product;

/**
 * Quanto custa. A conta do desconto fica toda aqui: a consulta do cupom e a compra usam a mesma.
 *
 * @param amountCents  o que se paga agora
 * @param renewalCents valor das proximas cobrancas; null quando nao renova
 * @param coupon       null sem cupom
 */
public record Price(long listCents, long discountCents, long amountCents, Long renewalCents, Coupon coupon) {

	/** Por maior que seja o desconto, sobra uma cobranca de R$ 1,00. */
	static final long MINIMUM_CENTS = 100;

	public static Price of(Product product, PaymentMethod method, Coupon coupon) {
		long list = product.getPriceCents();
		long discount = coupon == null ? 0 : Math.min(discount(list, coupon), list - MINIMUM_CENTS);
		long amount = list - discount;
		Long renewal = null;
		if (method == PaymentMethod.PIX_AUTOMATICO) {
			renewal = coupon != null && coupon.getAppliesTo() == Coupon.AppliesTo.TODAS_COBRANCAS ? amount : list;
		}
		return new Price(list, discount, amount, renewal, coupon);
	}

	private static long discount(long list, Coupon coupon) {
		return coupon.getDiscountType() == Coupon.DiscountType.VALOR ? coupon.getDiscountValue()
				: (list * coupon.getDiscountValue() + 50) / 100;
	}
}
