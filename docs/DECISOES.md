# Registro de decisões técnicas

Formato: contexto → decisão → consequências. Decisões **pendentes** aguardam aprovação na fase indicada.

## Tomadas

### D-001 — Monorepo com `backend/` e `frontend/` (07/12/2026)
**Contexto:** um único artefato de produção serve API e front-end.
**Decisão:** um repositório com as duas pastas; o `Dockerfile` da raiz compila os dois e embute o front-end no jar.
**Consequências:** versionamento e deploy juntos, com uma única CI. O front-end não é publicado separadamente.

### D-002 — CDS na imagem Docker (07/12/2026)
**Contexto:** o Render free tem 0,1 CPU. Medido localmente nesse limite, o Spring Boot levava cerca de 120 s para subir.
**Decisão:** gerar um arquivo CDS (Class Data Sharing) por treino no build da imagem.
**Consequências:** a subida caiu para cerca de 46 s (−62%); o build fica um pouco mais longo. O arquivo é específico da imagem, gerado a cada build.

### D-004 — Pool pequeno e sem conexões ociosas (07/12/2026)
**Decisão:** Hikari com no máximo 3 conexões, `minimum-idle=0` e `max-lifetime` de 4 min.
**Motivo:** permite ao Neon escalar a zero (economiza as 100 CU-horas mensais) e evita reutilizar conexões mortas após a suspensão.

### D-005 — Flyway com novas tentativas de conexão (07/12/2026)
**Contexto:** medido na Fase 1: sem banco na subida, o Flyway derruba a aplicação.
**Decisão:** `connect-retries=6` a cada 10 s (até cerca de 1 min esperando o Neon acordar).
**Consequências:** se o Neon estiver suspenso por cota esgotada, a aplicação ainda falha após cerca de 1 min. Isso está documentado em LIMITACOES.md.

## Pendentes (Fase 2)

### D-003 — Versão do Spring Boot: 3.5 (exigida) × 4.x (recomendada)
A linha 3.x não aparece mais no Spring Initializr (que oferece só 4.0, 4.1 e 4.2) e está sem correções gratuitas de segurança. O esqueleto usa **3.5.16** para respeitar o prompt. **Recomendação: migrar para 4.x antes da Fase 3 de fato começar**, enquanto quase não há código.

### D-006 — Modelo de autenticação
O modelo do projeto anterior (sessão HTTP em memória) é incompatível com as suspensões do Render. As alternativas, como tokens com renovação ou sessão persistida no PostgreSQL, serão decididas na Fase 2.

### D-007 — Envio de e-mail (recuperação de senha)
O Render free bloqueia as portas SMTP. Será preciso um provedor por API HTTP (dependência nova, sujeita a aprovação).

### D-008 — Escopo offline do gestor
Avaliar se o gestor precisa de operações financeiras offline completas (Fase 6) ou se basta leitura offline mais operações simples.

### D-009 — Biblioteca de interface, gráficos e exportação
A escolha fica para a Fase 2, com critério de peso no pacote e funcionamento offline.
