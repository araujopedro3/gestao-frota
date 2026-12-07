/**
 * Módulo compartilhado: utilitários transversais (dinheiro em BigDecimal, relógio do servidor, tratamento de erros, segurança base).
 *
 * <p>Organização interna (criada conforme a necessidade, nas fases de implementação):
 * <ul>
 *   <li>{@code dominio}: entidades, regras e invariantes (sem Spring Web; sem detalhes de banco além do JPA).</li>
 *   <li>{@code aplicacao}: casos de uso e transações; orquestra o domínio.</li>
 *   <li>{@code infraestrutura}: repositórios, integrações e configurações técnicas.</li>
 *   <li>{@code api}: controllers REST e DTOs (separados por papel quando houver dados restritos).</li>
 * </ul>
 * Outros módulos só devem usar o que este módulo expõe em {@code aplicacao} (nunca o {@code dominio} diretamente).
 */
package br.com.gestaofrota.compartilhado;
