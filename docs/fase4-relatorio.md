# Fase 4 — Gestão da frota e financeiro

**Situação:** concluída e publicada no Render em 08/12/2026 (commit `2f78cdd`). O usuário testou o fluxo completo em produção. **Aprovada pelo usuário em 08/12/2026.**

Decisões tomadas no início da fase: D-023 (viagem concluída não pode ser cancelada), D-024 (tabela `alteracoes` preenchida desde já) e D-025 (lucro, margem e indicadores calculados no aparelho com BigInt).

## 1. O que foi feito

**Banco (migração `V2__frota_viagens_financeiro.sql`)**
- Tabelas `caminhoes`, `viagens`, `registros_km`, `despesas`, `recebimentos`, `historico_viagens`, `alteracoes` (+ sequência).
- Regras garantidas pelo próprio banco: placa no formato válido e única; KM final ≥ inicial (V1); campos obrigatórios por estado (V13); cancelamento exige motivo (V12); litros só em combustível (DS3); valores > 0.
- Índices únicos parciais: no máximo **uma** viagem `EM_ANDAMENTO` por caminhão e por motorista (V8/V9). Seguram até duas gravações simultâneas.
- Gatilhos: `viagens`, `despesas` e `recebimentos` recusam `DELETE`; `historico_viagens` recusa `UPDATE`, `DELETE` e `TRUNCATE`.

**Back-end**
- `frota`: cadastro, edição com versão (409 se outra pessoa gravou antes), desativação (recusada com viagem em andamento, C5) e reativação de caminhões.
- `viagens`: criar, editar conforme o estado, trocar motorista ou caminhão (com justificativa se em andamento), cancelar, iniciar e finalizar (pelo motorista ou pelo gestor em nome dele, com justificativa, D-011), corrigir KM, aceitar alerta de KM, histórico.
- `financeiro`: despesas (DS1–DS8) e recebimentos (R1–R6). Todo lançamento bloqueia a linha da viagem (`SELECT … FOR UPDATE`): é a fila única do dinheiro daquela viagem.
- Avisos que **não bloqueiam**: `KM_DIVERGENTE`, `PESO_ACIMA_DA_CAPACIDADE`, `DATA_FORA_DO_PERIODO`. Respostas no formato `{viagem, avisos}`.
- Separação por papel no servidor: dois tipos de resultado diferentes (`ViagemParaGestor` e `ViagemParaMotorista`). O do motorista não tem os campos financeiros: o dado nem sai da camada de aplicação.
- Auditoria em toda alteração; registro em `alteracoes` também nos casos de uso de usuários (D-024).
- Mensagens de erro com valores em formato brasileiro ("R$ 6.000,00").

**Front-end**
- Gestor: abas **Viagens** (lista com filtro por situação, nova viagem, ficha completa), **Caminhões** (cadastro, edição, desativar/reativar, leituras de KM) e **Alertas de KM**.
- Ficha da viagem: resultado financeiro (frete, despesas, lucro, margem, recebido, a receber, frete/km, custo/km, frete/t, consumo), dados, alertas, ações conforme o estado, despesas, recebimentos e histórico.
- Motorista: **Minhas viagens** (atuais e anteriores) e a tela da viagem (iniciar, finalizar, lançar e cancelar as próprias despesas, histórico sem detalhes).
- `financas.ts`: fórmulas com centavos em BigInt e arredondamento meio-para-cima só no resultado (D-025). `formatarMoeda` deixou de usar `Number`.
- Campos de valor aceitam o jeito brasileiro de digitar ("10.000,00", "10.000", "85,4").

## 2. Arquivos principais

| Onde | Arquivos |
|---|---|
| Banco | `backend/src/main/resources/db/migration/V2__frota_viagens_financeiro.sql` |
| Compartilhado | `compartilhado/dominio/Dinheiro.java`, `compartilhado/aplicacao/RegistroDeAlteracoes.java` |
| Frota | `frota/dominio/{Caminhao, CaminhaoRepositorio}`, `frota/aplicacao/{GestaoDeCaminhoes, CaminhoesParaViagens, CaminhaoEmUso}`, `frota/api/CaminhoesController` |
| Viagens | `viagens/dominio/{Viagem, RegistroKm, repositórios}`, `viagens/aplicacao/{GestaoDeViagens, ExecucaoDeViagens, ConsultaDeViagens, Quilometragem, HistoricoDeViagens, ViagensParaFinanceiro, RegrasFinanceirasDaViagem, CaminhaoEmUsoPorViagens, Resultado}`, `viagens/api/{ViagensGestorController, ViagensMotoristaController, ViagemDtos}` |
| Financeiro | `financeiro/dominio/{Despesa, Recebimento, repositórios}`, `financeiro/aplicacao/{Despesas, Recebimentos, RegrasFinanceiras}`, `financeiro/api/FinanceiroController` |
| Usuários | `UsuariosParaOutrosModulos` (novo); `CadastroDeUsuario`, `GestaoDeUsuarios`, `UsuarioAutenticado` (alterados) |
| Testes (back) | `operacao/{Cenario, ViagensIntegracaoTest, FinanceiroIntegracaoTest}`, `compartilhado/DinheiroTest`, `ArquiteturaTest` (regras novas) |
| Front-end | `paginas/{Viagens, FichaViagem, Caminhoes, AlertasKm, MinhasViagens, ViagemDoMotorista}.tsx`, `componentes/{Lancamentos, Placa}.tsx`, `componentes/useExecucao.ts`, `servicos/{financas, operacao}.ts` + testes |
| Docs | `API.md` (formato `{viagem, avisos}`, corpos e erros), `MODELO-DADOS.md` (`resolvido_por/em`), `DECISOES.md` (D-023 a D-025), este relatório |

## 3. Decisões técnicas

- **Inversão de dependência entre módulos.** `frota` precisa saber se um caminhão está em viagem (C5), mas não pode depender de `viagens` (que já depende de `frota`). A interface `CaminhaoEmUso` mora em `frota` e é implementada em `viagens`. O mesmo vale para `RegrasFinanceirasDaViagem` (declarada em `viagens`, implementada em `financeiro`). O ArchUnit agora falha se alguém criar a dependência ao contrário.
- **Bloqueio da linha da viagem como fila.** Dois recebimentos de R$ 6.000 chegando juntos num frete de R$ 10.000: sem o bloqueio, os dois somam "0 recebido" e os dois entram. Com `FOR UPDATE`, o segundo espera o primeiro terminar e já o enxerga na soma.
- **Conferência na aplicação + índice no banco (V8/V9).** A aplicação confere antes, para dar mensagem clara; o índice único segura o caso de duas gravações no mesmo instante. A violação do índice é traduzida para `CAMINHAO_EM_USO` / `MOTORISTA_EM_VIAGEM` pelo nome do constraint, com `saveAndFlush` para que o erro aconteça dentro do caso de uso e não no commit.
- **Avisos fora do DTO.** Se `avisos` estivesse dentro da viagem, a lista exata de chaves do motorista mudaria. Por isso as ações respondem `{viagem, avisos}`.
- **Histórico do motorista sem detalhes.** `visivel_motorista` é decidido na gravação (frete alterado nasce invisível), e mesmo nos eventos visíveis o motorista recebe só o tipo e a hora: os detalhes podem conter motivo de cancelamento ou valores.
- **Despesas administrativas.** O gestor pode lançar despesas na viagem (ex.: manutenção). Elas entram no total, mas o motorista não as vê nem as altera (aparecem como 404 para ele).
- **Viagem de outro motorista responde 404, não 403**, para não confirmar que o ID existe.

## 4. Testes executados (com evidência)

| Suíte | Resultado |
|---|---|
| Back-end `./mvnw verify` | **66 testes, 0 falhas** (42 da Fase 3 + 24 novos), PostgreSQL 17 real via Testcontainers |
| Front-end `npm test` | **24 testes, 0 falhas** (15 da Fase 3 + 9 novos) |
| `npm run build`, `tsc -b`, `npx oxlint` | Sem erros nem avisos |
| `docker build` | Imagem construída; subiu em 4,8 s localmente com V1 e V2 aplicadas num banco vazio |

Destaques dos testes novos:
- **Contrato do motorista:** compara as chaves da viagem com a lista exata da API.md §5.2 e varre **todas** as respostas do motorista, em qualquer profundidade, atrás de `valorFrete`, `totalRecebido`, `lucro`, `detalhes` e outras; confere também que o valor do frete não aparece no texto.
- **Concorrência real:** 4 motoristas iniciam viagem com o mesmo caminhão ao mesmo tempo → exatamente 1 consegue (3 recebem 409). 5 recebimentos de R$ 6.000 simultâneos num frete de R$ 10.000 → exatamente 1 entra.
- **Teste de mutação:** troquei o bloqueio dos recebimentos por uma leitura comum e o teste de concorrência **falhou** (entraram 2 recebimentos, R$ 12.000 num frete de R$ 10.000). Código restaurado, teste passando. Isso prova que o teste detecta o defeito que deveria detectar.
- Regras: placa normalizada e duplicada, versão desatualizada (409), C5, V1, V3, V5, V8, V9, V12, D-011, D-023, K1, K4, DS3–DS8, R1–R6, exclusão física recusada pelo banco, registros em `alteracoes`.
- Fórmulas: exemplo da especificação (lucro 6.400,00; margem 64,00%; frete/km 8,00; custo/km 2,88; frete/t 400,00; consumo 2,08 km/L), exatidão onde ponto flutuante erra, arredondamento com prejuízo, divisão por zero evitada.

**Roteiro no navegador** (imagem Docker local + Chromium headless, celular 390 px e computador 1280 px): o gestor aprovou o motorista, cadastrou caminhão e viagem (aviso de peso apareceu) e registrou R$ 6.000. O motorista iniciou com KM diferente do esperado (aviso apareceu, sem bloquear), lançou combustível com litros e pedágio, e finalizou. Na ficha do gestor: lucro R$ 6.400,00, margem 64,00%, consumo 2,50 km/L. Depois, pela tela: redução do frete abaixo do recebido foi recusada com mensagem clara; o estorno liberou a redução; a correção do KM fechou o alerta; "Cancelar viagem" não aparece em viagem concluída. Achei e corrigi nesse roteiro a mensagem "R$ 6000.00" (agora "R$ 6.000,00").

## 5. O que não foi testado

- Em produção (Render + Neon): a fase ainda não foi publicada. Falta medir a subida com as tabelas novas.
- Aparelho físico real (testado só em Chromium emulando 390 px).
- Desempenho com volume grande (centenas de viagens). As listas trazem no máximo 50 por padrão, e a tela ainda não pagina.
- Telas sem conexão: são da Fase 5.

## 6. Problemas encontrados

- Na primeira execução, todos os testes novos falharam: o cenário de teste cadastrava um motorista antes do gestor, e num banco vazio o primeiro cadastro vira gestor (a regra U2 funcionando). Corrigido no cenário.
- Mensagens de erro com valor no formato da máquina ("R$ 6000.00"). Corrigido (`Dinheiro.exibir`).
- Uma conferência minha no roteiro acusou "frete visível ao motorista". Era falso positivo: a expressão casou "6.000" dentro de "26.000 kg". Verificado; o contrato do motorista é garantido pelo teste de back-end.

## 7. Pendências e limitações

- **Na tela** ainda não existe: corrigir o valor de uma despesa (só cancelar e lançar de novo), corrigir as datas de saída e chegada, e filtrar viagens por período, motorista ou caminhão. A API já faz tudo isso, e está testada.
- Paginação das listas na tela (hoje mostra as 50 mais recentes).
- O motorista vê "Aviso" no histórico sem saber de quê (por desenho ele não recebe os detalhes). Pode virar um texto genérico melhor numa fase futura.
- Pendências antigas: decidir se `.claude/`, `.mcp.json` e `skills-lock.json` vão para o `.gitignore`; apagar o serviço `gestao-frota-poc` no Render.

## 8. Como validar

1. `cd backend && ./mvnw verify` (Docker ligado; `JAVA_HOME` no JDK 21) → 66 testes.
2. `cd frontend && npm test && npm run build && npx oxlint` → 24 testes, build e lint limpos.
3. Depois do deploy: entrar como gestor → Caminhões → cadastrar; Viagens → nova viagem; entrar como motorista num celular → iniciar, lançar uma despesa, finalizar; voltar ao gestor e conferir a ficha.

## 9. Situação

Publicada (CI verde nos três jobs, `/api/saude` UP com a migração V2 aplicada no Neon), testada pelo usuário em produção e aprovada.
