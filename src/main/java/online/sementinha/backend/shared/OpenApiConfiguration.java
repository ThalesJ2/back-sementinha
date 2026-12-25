package online.sementinha.backend.shared;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import io.swagger.v3.oas.models.tags.Tag;

import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;

@Configuration(proxyBeanMethods = false)
public class OpenApiConfiguration {

	private static final String BEARER = "admin";
	private static final String CUSTOMER = "cliente";

	@Bean
	OpenAPI sementinhaOpenApi() {
		return new OpenAPI()
				.info(new Info().title("Sementinha API").version("v1").description("""
						Vendas da Sementinha.

						**Rotas públicas** (`/api/v1/public`): preços, checkout, situação do pedido e visitas. Sem login.

						**Rotas do painel** (`/api/v1/admin`): faça `POST /api/v1/auth/login`, copie o `accessToken` \
						e cole em **Authorize**, no campo `admin`.

						**Rotas do cliente** (`/api/v1/customer`): o login é com Google, em \
						`POST /api/v1/customer/auth/google`; o `accessToken` vai no campo `cliente`.

						Valores em dinheiro vêm em centavos: `1990` = R$ 19,90. Todo erro vem com um `code` fixo e \
						uma mensagem em `detail` que pode ser mostrada para a pessoa."""))
				.tags(List.of(
						new Tag().name("Público · Produtos").description("Preços para o site e o aplicativo"),
						new Tag().name("Público · Checkout").description("Pix avulso e Pix Automático"),
						new Tag().name("Público · Download").description("O ZIP da compra, por um link com prazo"),
						new Tag().name("Desenhos").description("Catálogo e arte para o aplicativo; a paga só com a compra"),
						new Tag().name("Cliente · Conta").description("Login com Google, compras e mensalidades"),
						new Tag().name("Público · Visitas").description("Quem está entrando no site"),
						new Tag().name("Painel · Acesso"),
						new Tag().name("Painel · Vendas"),
						new Tag().name("Painel · Produtos"),
						new Tag().name("Painel · Desenhos"),
						new Tag().name("Painel · Cupons"),
						new Tag().name("Painel · Admins"),
						new Tag().name("Woovi").description("Avisos de pagamento e situação da integração")))
				.components(new Components().addSecuritySchemes(BEARER, new SecurityScheme()
						.type(SecurityScheme.Type.HTTP).scheme("bearer").bearerFormat("JWT")
						.description("accessToken do POST /api/v1/auth/login"))
						.addSecuritySchemes(CUSTOMER, new SecurityScheme()
								.type(SecurityScheme.Type.HTTP).scheme("bearer").bearerFormat("JWT")
								.description("accessToken do POST /api/v1/customer/auth/google")));
	}

	/** O cadeado aparece so onde o login e mesmo exigido, pela propria rota. */
	@Bean
	OpenApiCustomizer lockAdminRoutes() {
		return api -> api.getPaths().forEach((path, item) -> {
			if (path.startsWith("/api/v1/admin") || path.startsWith("/api/v1/auth/") && !path.endsWith("/login")) {
				item.readOperations().forEach(operation -> operation
						.addSecurityItem(new SecurityRequirement().addList(BEARER)));
			}
			if (path.startsWith("/api/v1/customer/") && !path.endsWith("/google")) {
				item.readOperations().forEach(operation -> operation
						.addSecurityItem(new SecurityRequirement().addList(CUSTOMER)));
			}
		});
	}
}
