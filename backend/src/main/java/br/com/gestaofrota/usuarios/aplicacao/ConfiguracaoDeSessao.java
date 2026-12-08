package br.com.gestaofrota.usuarios.aplicacao;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Prazos da sessão (docs/SEGURANCA.md §1). Podem ser ajustados por variável de ambiente sem recompilar,
 * ex.: {@code APP_SESSAO_ACESSO=15m}.
 *
 * @param acesso validade do token de acesso
 * @param renovacao validade do token de renovação, contada a partir da última renovação
 * @param toleranciaReuso quanto tempo o token de renovação anterior ainda é aceito depois de uma rotação
 * @param intervaloRegistroUso de quanto em quanto tempo o "último uso" da sessão é gravado (evita uma escrita por requisição)
 * @param cookieSeguro marca o cookie como {@code Secure} (só HTTPS); desligado apenas nos testes locais
 */
@ConfigurationProperties("app.sessao")
public record ConfiguracaoDeSessao(
    @DefaultValue("30m") Duration acesso,
    @DefaultValue("30d") Duration renovacao,
    @DefaultValue("60s") Duration toleranciaReuso,
    @DefaultValue("5m") Duration intervaloRegistroUso,
    @DefaultValue("true") boolean cookieSeguro) {
}
