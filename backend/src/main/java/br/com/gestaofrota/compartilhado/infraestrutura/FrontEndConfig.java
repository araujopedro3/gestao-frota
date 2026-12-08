package br.com.gestaofrota.compartilhado.infraestrutura;

import java.io.IOException;
import java.time.Duration;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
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
        // Arquivos do build têm o conteúdo no nome (index-4qvTk76S.js): podem ficar guardados por um ano.
        registro.addResourceHandler("/assets/**")
            .addResourceLocations("classpath:/static/assets/")
            .setCacheControl(CacheControl.maxAge(Duration.ofDays(365)).cachePublic().immutable());
        // O resto (index.html, sw.js, manifesto) é conferido a cada abertura: é por eles que a versão nova chega.
        registro.addResourceHandler("/**")
            .addResourceLocations("classpath:/static/")
            .setCacheControl(CacheControl.noCache())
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
