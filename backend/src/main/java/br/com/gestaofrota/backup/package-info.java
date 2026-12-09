/**
 * Módulo backup (Fase 8). Duas partes que não se misturam:
 * <ul>
 *   <li>{@code ferramenta}: o programa de linha de comando que o GitHub Actions executa todo dia (exporta o banco,
 *       cifra, envia ao Google Drive, confere, aplica a retenção e testa a restauração). Não sobe o Spring nem
 *       depende de outros módulos: roda com o mesmo .jar do sistema, mas por outra classe principal.</li>
 *   <li>{@code aplicacao} e {@code api}: só leitura da tabela {@code backups}, para avisar o gestor quando o último
 *       backup falhou ou está atrasado.</li>
 * </ul>
 * Procedimentos completos em docs/BACKUP.md.
 */
package br.com.gestaofrota.backup;
