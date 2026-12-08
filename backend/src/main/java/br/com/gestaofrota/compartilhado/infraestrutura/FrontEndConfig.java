package br.com.gestaofrota.compartilhado.infraestrutura;

import java.io.IOException;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.springframework.web.servlet.resource.PathResourceResolver;

/**
 * Serve o front-end compilado (copiado para {@code static/} no build da imagem). As rotas do React
 * (ex.: {@code /gestor/usuarios}) não existem como arquivo: qualquer caminho sem extensão, fora de
 * {@code /api}, devolve o {@code index.html} e o React Router decide a tela.
 */
@Configuration
class FrontEndConfig implements WebMvcConfigurer {

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registro) {
        registro.addResourceHandler("/**")
            .addResourceLocations("classpath:/static/")
            .resourceChain(true)
            .addResolver(new PathResourceResolver() {
                @Override
                protected Resource getResource(String caminho, Resource local) throws IOException {
                    Resource arquivo = local.createRelative(caminho);
                    if (arquivo.exists() && arquivo.isReadable()) {
                        return arquivo;
                    }
                    boolean rotaDoAplicativo = !caminho.startsWith("api/") && !caminho.contains(".");
                    Resource indice = new ClassPathResource("/static/index.html");
                    return rotaDoAplicativo && indice.exists() ? indice : null;
                }
            });
    }
}
