# Instruções para o Claude Code neste projeto

## Forma de trabalho (definida pelo usuário)
- Responder sempre em **português brasileiro**, explicando as decisões com exemplos do próprio projeto (o usuário estuda Engenharia de Software).
- O projeto avança em **10 fases** (docs/ROADMAP.md). Antes de cada fase: plano resumido e aprovação. Não adiantar fases futuras.
- Ao concluir uma fase: entregar os 10 itens de critério (feito, arquivos, decisões, testes com evidência, não testado, problemas, pendências, como validar, situação, e a pergunta "Posso seguir para a próxima fase?").
- Não afirmar que algo funciona sem ter executado o teste correspondente. Distinguir implementado, parcial e planejado.
- Questionar premissas e apontar riscos; não concordar automaticamente.
- Não introduzir dependências desnecessárias nem serviços pagos sem autorização.

## Regras técnicas fixas
- Dinheiro: `BigDecimal` / `NUMERIC(15,2)` / texto decimal no JSON. Nunca `float`/`double`.
- Fuso `America/Sao_Paulo`; datas exibidas em dd/mm/aaaa; auditoria com o relógio do servidor.
- Separação de dados por papel no **servidor** (DTOs por papel + testes de contrato). O motorista nunca recebe frete, recebimentos ou lucro.
- Sem exclusão física de viagens, despesas ou recebimentos.
- Testes de integração com PostgreSQL real (Testcontainers); mocks não substituem esses testes.
- Migrações somente via Flyway, versionadas.
- Nada de estado importante em disco ou memória do servidor (o Render reinicia e suspende).

## Comandos
- Back-end: `cd backend && ./mvnw verify` (exige Docker). No Windows, `JAVA_HOME` deve apontar para um JDK 21 (ex.: `C:/Users/pedro/.jdks/ms-21.0.12.1`); o `java` padrão da máquina é o 25.
- Front-end: `cd frontend && npm test && npm run build && npx oxlint`.
- Banco local: `docker compose up -d` (PostgreSQL 17 na porta 5433).
- Imagem: `docker build -t gestao-frota .`
