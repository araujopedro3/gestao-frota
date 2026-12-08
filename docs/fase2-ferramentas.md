# Fase 2 — Skills, ferramentas e recursos (§13)

Levantamento feito em 07/12/2026 na máquina de desenvolvimento (Windows 11) e no ambiente do Claude Code. **Nenhuma ferramenta foi instalada ou conectada** para este levantamento.

## 1. Ferramentas instaladas na máquina

| Ferramenta | Versão encontrada | Uso no projeto |
|---|---|---|
| JDK 21 (Microsoft) | `~/.jdks/ms-21.0.12.1` | Build e testes do back-end. O `java` padrão é o **25**: o `JAVA_HOME` precisa apontar para o 21 (já está no CLAUDE.md) |
| Node.js / npm | 24.16.0 / 11.13.0 | Front-end |
| Docker Desktop | 29.9.2 | Testcontainers, PostgreSQL local, build da imagem. **Precisa estar aberto**: na Fase 1 foi preciso iniciá-lo |
| Git / GitHub CLI (`gh`) | 2.53 / 2.106 | Versionamento, CI, futuramente os *secrets* do backup |
| Neon CLI (`neon`) | 9.15.3, autenticada | Branches, connection strings, API do Neon (usada na Fase 1) |
| Python | 3.14.6 | Scripts auxiliares (não faz parte do produto) |
| Navegadores do Playwright | Chromium 1255 em cache | Testes ponta a ponta. O pacote `@playwright/test` **não está** no projeto; a versão precisa casar com o navegador em cache ou baixar outro |
| **rclone** | **não instalado** | Backup para o Google Drive (Fase 8). No GitHub Actions ele é instalado no próprio job |
| **pg_dump / psql** | **não instalados** | Backup e restauração (Fase 8). Alternativa sem instalar nada: rodar pelo container `postgres:17` |

## 2. Skills e recursos do Claude Code disponíveis

| Área (§13.4) | Recurso disponível | Para que serve aqui |
|---|---|---|
| Design de interface | `frontend-design` | Direção visual e tipografia das telas mobile (Fases 3–4, 9) |
| Desenvolvimento React | Sem skill específica; leitura de código + `run` (executar e ver o aplicativo) | Fases 3–9 |
| Desenvolvimento Spring Boot | Sem skill específica; `superpowers:test-driven-development` e `systematic-debugging` como método | Fases 3–6 |
| Testes automatizados | `superpowers:test-driven-development`, `verification-before-completion` | Escrever o teste antes e só afirmar "funciona" com a saída na mão (§1) |
| Testes em navegador | `webapp-testing` (Playwright); Claude in Chrome (o Chrome real do usuário) | Cenários offline A, F, I e J; inspeção visual |
| Gráficos | `dataviz` | Paleta, escolha de gráfico e acessibilidade do painel (Fase 7) |
| Exportação Excel/PDF | `xlsx` e `pdf` | **Não geram** as exportações do aplicativo (isso é código do front-end, D-009). Servem para **abrir e conferir** os arquivos exportados nos testes da Fase 7 |
| Google Drive | Conector do Google Drive: **existe, mas não está autenticado** | Opcional para conferir o backup no Drive na Fase 8. O backup em si usa rclone no GitHub Actions, e **não** este conector |
| Backup | Nenhum recurso específico além do rclone (ausente) e dos containers do PostgreSQL | Fase 8 |
| Banco | Skill `neon` + servidor MCP do Neon (configurado em `.mcp.json`, **não autenticado**) | A CLI do Neon já cobre o necessário; o MCP é opcional |
| Revisão | `code-review`, `security-review`, `simplify` | Revisão ao fim de cada fase, especialmente a de segurança na Fase 3 |
| Planejamento | `superpowers:writing-plans`, `brainstorming` | Planos de fase |

## 3. O que **não** está disponível

- Aparelho **iPhone** e **Android** para testes automatizados: os testes da Fase 9 serão **manuais**, nos aparelhos do usuário.
- rclone e cliente PostgreSQL instalados localmente (há alternativas acima).
- Nenhuma skill específica de Spring Boot ou de React além das gerais.

## 4. Recomendação

Seguir com a stack definida. Nenhuma instalação é necessária agora. As próximas fases pedirão autorização para:
- **Fase 3:** dependências do front-end (Tailwind, React Router) e de teste (Testing Library).
- **Fase 5:** Dexie, `fake-indexeddb` e Playwright.
- **Fase 7:** Chart.js e write-excel-file.
- **Fase 8:** rclone no GitHub Actions e acesso ao Google Drive.
