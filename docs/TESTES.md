# Estratégia de testes

> Especificação da Fase 2. Situação: **planejado**. Hoje existem 3 testes no back-end (saúde, segurança base e conexão com PostgreSQL real) e 4 no front-end (formatação). Fonte: [PROMPT-MASTER.md](PROMPT-MASTER.md) §9.11, §16 e §17.

## 1. Níveis

| Nível | Ferramenta | O que cobre | Banco |
|---|---|---|---|
| **Unitário de domínio** (Java) | JUnit 5 | Entidades e regras puras: transições de estado, V1/V2, valor > 0, placa | Nenhum |
| **Integração** (Java) | JUnit 5 + Spring Boot Test + **Testcontainers** | Casos de uso, transações, restrições do banco, gatilhos, bloqueios, Flyway | **PostgreSQL 17 real** em container (§17: mocks não substituem) |
| **API e contrato** (Java) | MockMvc + Testcontainers | Autorização por rota, 401/403/404, formato dos erros, **chaves do JSON por papel** | PostgreSQL real |
| **Unitário** (TypeScript) | Vitest | Fórmulas financeiras, combinação local de dados, máquina de estados da fila | Nenhum |
| **IndexedDB** (TypeScript) | Vitest + `fake-indexeddb` | Outbox, isolamento por usuário, **migrações** de esquema | IndexedDB simulado |
| **Ponta a ponta** | Playwright (Chromium) | Fluxos reais com o navegador, incluindo **offline** (`context.setOffline`) e servidor fora do ar | Aplicação real + PostgreSQL em container |
| **Manual em aparelho** | Android e iPhone reais | Instalação do PWA, persistência local, atualização (Fase 9) | Render + Neon |

O **Mockito** fica para isolar o que é externo de verdade (relógio, gerador de códigos). Ele não substitui o banco.

---

## 2. Testes que provam as regras críticas

| Regra | Tipo de teste | Como prova |
|---|---|---|
| Primeiro gestor atômico (U2) | Integração, **concorrente** | 20 cadastros em paralelo num banco vazio (`ExecutorService` + `CountDownLatch`): exatamente **1** gestor ativo e 19 motoristas inativos |
| Sem elevação de privilégio (U3) | API | Cadastro com `"papel":"GESTOR"` no corpo cria MOTORISTA inativo |
| Usuário inativo (U4) | API | Desativar um usuário logado faz a próxima requisição responder 401 |
| Recebimentos ≤ frete (R3) | Integração, **concorrente** | Dois recebimentos de R$ 6.000 em paralelo numa viagem de R$ 10.000: um aceito e um recusado |
| Uma viagem em andamento por caminhão e por motorista (V8, V9) | Integração, concorrente | Dois inícios simultâneos com o mesmo caminhão: o índice parcial recusa o segundo |
| Sem exclusão física (V11) | Integração | `DELETE` direto no banco em viagens, despesas e recebimentos → erro do gatilho |
| Auditoria só de inserção | Integração | `UPDATE` em `auditoria` → erro do gatilho |
| Sequência de alterações sem buracos (D-014) | Integração, concorrente | N transações gravando em paralelo; um leitor que pagina pelo `seq` durante as gravações nunca perde nenhuma alteração |

---

## 3. Testes de contrato por papel (§6, cenário G)

- **Uma lista exata de chaves permitidas** para cada DTO do motorista (API.md §5.2). O teste percorre o JSON **recursivamente** e falha se aparecer qualquer chave fora da lista.
- Isso vale para **todas** as rotas `/api/motorista/**` **e** para o `GET /api/sync/pull` com token de motorista.
- O teste usa uma viagem com frete, recebimentos e despesas do gestor preenchidos, para que um vazamento apareça. Com os campos vazios, o vazamento poderia passar despercebido.
- Busca textual no corpo bruto da resposta: o valor do frete de referência (ex.: `"10000.00"`) **não pode aparecer** em nenhuma resposta ao motorista.

---

## 4. Fórmulas financeiras (§8.5)

- Os casos ficam num arquivo **JSON** (`casos-financeiros.json`): a entrada (frete, despesas, recebimentos, KM, peso, litros) e a saída esperada como texto. O primeiro caso é o exemplo de REGRAS-NEGOCIO.md §9.3.
- Casos obrigatórios: frete zero (margem indisponível); viagem em andamento (sem KM); despesa e recebimento cancelados ignorados; combustível sem litros (consumo indisponível); arredondamento meio-para-cima (2,885 → 2,89); valores grandes (R$ 9.999.999.999.999,99) sem perda de precisão; agregação "soma antes de dividir" (REGRAS-NEGOCIO.md §9.5).
- Hoje as fórmulas só existem em TypeScript (D-013). Se um dia existirem também em Java, **o mesmo arquivo** testa as duas implementações.

---

## 5. Cenários obrigatórios de sincronização (§9.11)

| Cenário | Back-end (integração) | Front-end (Vitest + `fake-indexeddb`) | Ponta a ponta (Playwright) |
|---|---|---|---|
| **A.** Motorista offline: inicia, lança despesas, finaliza | Lote `INICIAR → 3×DESPESA → FINALIZAR` com `dependeDe` → tudo aceito, sem duplicata; reenvio do lote → tudo `repetida` | Fila monta as dependências | Navegador offline → 5 operações → online → servidor com 1 viagem concluída e 3 despesas |
| **B.** Queda de rede no meio do lote | Processa as 6 primeiras de 10; reenvia as 10 → 6 `repetida` + 4 novas; contagem final exata | Requisição abortada → as operações continuam na outbox | Interrupção da rota do push no meio da resposta |
| **C.** Frete do gestor × finalização do motorista | As duas operações, nas **duas ordens** de chegada → ambas aplicadas, sem conflito; frete ≥ recebido conferido | — | (Fase 6) dois contextos de navegador |
| **D.** Dois aparelhos do gestor, mesmo campo | Segunda operação → `CONFLITO` com base, atual e proposta; resolução → auditoria | Tela de conflito exibe as três versões | (Fase 6) |
| **E.** Viagem cancelada com despesa pendente | Despesa após o cancelamento → `REJEITADA VIAGEM_CANCELADA` + registro em `operacoes_processadas.dados` | Vai para `pendencias`, não some | Pendência visível para o motorista e para o gestor |
| **F.** Servidor suspenso | — | Ciclo com servidor fora: espera crescente, fila intacta | Rota bloqueada → aplicativo continua operando → rota liberada → sincroniza |
| **G.** Motorista nunca recebe frete | Testes de contrato (§3) no pull e na API | IndexedDB do motorista sem campos financeiros | — |
| **H.** Mesmo UUID, conteúdo diferente | `CONTEUDO_DIVERGENTE` + auditoria; o efeito original permanece | — | — |
| **I.** Troca de usuário no aparelho | Operação com `usuarioId` de outro → `IDENTIDADE_INVALIDA` | Bancos separados; B não lê a fila de A | A offline com fila → sai → B entra → A volta → fila de A enviada com o token de A |
| **J.** Atualização do PWA com fila | — | Migração de esquema v1 → v2 com outbox preservada | Build v1 com fila → servir build v2 → atualizar → fila intacta e enviada |
| **K.** Cursor inválido | Cursor antigo, malformado ou de outra época → 410. Restauração simulada (banco de volta a um estado anterior + época nova) → reenvio das `confirmadas` recupera o que faltava, sem duplicar | 410 → recarga dos stores `servidor_*` com outbox preservada | — |

**Critério de "testado":** um cenário só conta como testado quando o teste **executou e passou**, com a saída registrada no relatório da fase (§16, item 4).

---

## 6. O que roda onde

| Onde | O quê |
|---|---|
| A cada push (CI no GitHub Actions) | Back-end completo (`mvnw verify`, com Testcontainers), front-end (`npm test`, `build`, `oxlint`), build da imagem Docker |
| Por fase, na máquina de desenvolvimento | Playwright ponta a ponta (a decisão de rodá-lo também na CI fica para a Fase 5, conforme o tempo de execução) |
| Por fase, no ambiente real | Smoke test no Render + Neon depois do deploy (saúde, login, uma leitura) |
| Fase 9 | Testes manuais em Android e iPhone reais, com roteiro e prints |
| Mensal, a partir da Fase 8 | Teste de restauração do backup (§12) |

---

## 7. Limitações conhecidas dos testes

- **O iPhone real não pode ser automatizado** neste ambiente. O Playwright WebKit aproxima o Safari, mas não reproduz as regras de armazenamento de um PWA instalado no iOS. O teste manual da Fase 9 é obrigatório.
- O comportamento do Render (suspensão, reinício) **não é reproduzível na CI**. Ele foi medido na Fase 1 e volta a ser conferido por smoke test a cada deploy relevante.
- `fake-indexeddb` simula a API, mas não os limites de cota do navegador.
