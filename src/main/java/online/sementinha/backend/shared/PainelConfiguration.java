package online.sementinha.backend.shared;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.ViewControllerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** /painel e a tela dos admins; /conta, a de quem comprou (arquivos em resources/static). */
@Configuration(proxyBeanMethods = false)
public class PainelConfiguration implements WebMvcConfigurer {

	@Override
	public void addViewControllers(ViewControllerRegistry registry) {
		registry.addRedirectViewController("/", "/painel/");
		registry.addRedirectViewController("/painel", "/painel/");
		registry.addViewController("/painel/").setViewName("forward:/painel/index.html");
		registry.addRedirectViewController("/conta", "/conta/");
		registry.addViewController("/conta/").setViewName("forward:/conta/index.html");
	}
}
