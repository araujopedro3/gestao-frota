# Fase 5 — Offline do motorista

**Situação:** publicada no Render em 08/12/2026 (commit `1bdda93`). O usuário testou em produção. **Aprovada pelo usuário em 08/12/2026**, com quatro melhorias pedidas na aprovação (§9).

Decisões aprovadas no plano: (1) operação offline que bate com uma mudança do gestor — mesmos valores, aceita sem efeito; valores diferentes, recusa com mensagem clara (na Fase 6 vira conflito); (2) o servidor guarda os dados da operação recusada, e a tela "Pendências da frota" do gestor fica para a Fase 6; (3) Dexie 4 no aplicativo e fake-indexeddb só nos testes, sem Playwright; (4) dados offline sem senha no celular (D-016); (5) push do commit de aprovação da Fase 4 junto com o da Fase 5. Decisões tomadas na implementação: D-026 a D-029.

## 1. O que foi feito

**Banco (`V3__sincronizacao.sql`)**
- Tabela `operacoes_processadas`: único `(usuario_id, operacao_id)`, hash de 32 bytes, `dados` só em operação não aceita, gatilho que proíbe alterar ou apagar.

**Servidor (módulo `sincronizacao`)**
- `POST /api/sync/push`: até 100 operações; identidade conferida com o token (`IDENTIDADE_INVALIDA` + auditoria); idempotência por hash canônico (`repetida: true`; conteúdo diferente → `CONTEUDO_DIVERGENTE` + auditoria); `dependeDe` não processada → `ADIADA`; **uma transação por operação**, com o efeito e o registro juntos; duas requisições simultâneas com a mesma operação → um efeito só.
- Operações: iniciar e finalizar viagem, lançar, corrigir (por campo, com valor-base) e cancelar despesa. Todas passam pelos **mesmos casos de uso** da tela online.
- `GET /api/sync/pull`: primeira carga em páginas e incremental pela tabela `alteracoes`; só os dados do motorista e no formato dele; viagem passada a outro motorista chega como `REMOVIDA`; cursor com época → 410 `EPOCA_ALTERADA`/`CURSOR_INVALIDO`.
- Ajustes nos casos de uso: transição repetida com os mesmos valores é aceita sem efeito (D-027); cancelar despesa já cancelada idem; mensagem própria para despesa em viagem cancelada.
- Nova categoria de erro `EXPIRADO` → HTTP 410. Cabeçalhos de cache: `assets/` por 1 ano (`immutable`); `index.html` e `sw.js` sempre conferidos.

**Aparelho**
- Banco local por usuário (Dexie), fila de operações com dependências automáticas, visão combinada com o selo "Aguardando envio".
- Ciclo de sincronização com gatilhos, uma rodada por vez, espera crescente com sorteio, tempo limite de 90 s e aviso de "servidor acordando".
- Telas do motorista (lista e viagem) leem e gravam no aparelho; nova aba **Pendências** (corrigir e reenviar ou descartar com confirmação); faixa de situação (sem conexão, enviando, N aguardando, última atualização, aviso de mais de 24 h).
- Sessão: abrir sem internet com o perfil local; sessão expirada não apaga a fila; "Sair" com registros pendentes pede confirmação; armazenamento persistente pedido no login.
- Service Worker escrito à mão, gerado no build, com aviso "Nova versão disponível" (sem troca automática).

## 2. Arquivos principais

- Banco: `backend/src/main/resources/db/migration/V3__sincronizacao.sql`.
- Servidor: `sincronizacao/api/SincronizacaoController.java`; `sincronizacao/aplicacao/{EnvioDeOperacoes, ConsultaDeAlteracoes, HashDeOperacao}.java`; `viagens/aplicacao/ViagensParaSincronizacao.java`; `financeiro/aplicacao/DespesasParaSincronizacao.java`; alterados `ExecucaoDeViagens`, `Despesas`, `RegistroDeAlteracoes`, `UsuariosParaOutrosModulos`, `ErroAplicacao`, `TratadorDeErros`, `FrontEndConfig`.
- Testes do servidor: `operacao/SincronizacaoIntegracaoTest.java` (13); `ArquiteturaTest` (+2 regras).
- Aparelho: `frontend/src/dados-locais/{banco, operacoes, visao, sincronizacao, contexto}.ts`, `ProvedorDeSincronizacao.tsx`; `paginas/{Pendencias, MinhasViagens, ViagemDoMotorista, Casca, Entrar}.tsx`; `componentes/{Lancamentos, AvisoDeVersao}.tsx`; `servicos/servicoOffline.ts`; `sessao/SessaoContexto.tsx`; `frontend/sw/sw.js`; `vite.config.ts` (gera o `sw.js`).
- Testes do aparelho: `dados-locais/{visao, sincronizacao}.test.ts`, `paginas/ViagemDoMotorista.test.tsx` (reescrito).
- Documentos: SINCRONIZACAO.md (§12 novo), API.md §6, MODELO-DADOS.md §2.15, DECISOES.md (D-026 a D-029), ROADMAP.md.

## 3. Testes executados (com evidência)

- **Servidor:** `./mvnw -o verify` → `Tests run: 81, Failures: 0, Errors: 0` e `BUILD SUCCESS` (eram 66; +13 de sincronização, +2 de arquitetura). Os cenários cobertos são:
  - A: dia inteiro offline num lote;
  - B: reenvio do lote, com `"1250.4"` igual a `"1250.40"`;
  - ADIADA;
  - E: gestor finalizou antes, com valores iguais e com valores diferentes;
  - despesa em viagem cancelada;
  - H: mesmo ID com outro conteúdo;
  - I: identidade e aparelho de outro;
  - K: correção por campo, com e sem conflito, mais o cancelamento repetido;
  - 4 envios simultâneos da mesma operação;
  - limites do lote e tipo desconhecido;
  - G: contrato do pull, com o JSON idêntico ao da API online e sem frete nem despesa administrativa;
  - incremental com `REMOVIDA`;
  - 410 e 403 do gestor.
- **Mutação:** troquei o tratamento da corrida por "relançar o erro" e o teste de envios simultâneos falhou (500 em vez de 200). O código original foi restaurado.
- **Aparelho:** `npx vitest run` → 39 testes passando (eram 24). Cobrem visão combinada, dependências, ciclo de envio e recebimento, ADIADA sem laço, falta de rede, 410 com reenvio, isolamento por usuário, fila sobrevivendo a reabrir e a tela do motorista online, offline e com KM inválido. `tsc -b`, `oxlint` (código de saída 0, sem avisos) e `npm run build` sem erros.
- **Roteiro real (Chromium + imagem Docker, rede cortada de verdade: emulação offline e container pausado):**
  - offline, iniciou, lançou R$ 87,30 e finalizou; o servidor continuava `PLANEJADA`;
  - reaberto sem internet, a página veio do Service Worker e a conta abriu pelo perfil local;
  - com a rede de volta, a fila saiu sozinha e o banco ficou `CONCLUIDA 100050 100900`, com a despesa de 87,30 e as 3 operações `ACEITA`;
  - a despesa offline em viagem cancelada foi parar em Pendências (1);
  - sem erros de JavaScript e sem frete visível. Capturas no scratchpad da sessão (`offline5/`).

## 4. O que não foi testado

- **Celular de verdade** (Android/iPhone) e rede móvel instável: só o Chromium no computador. Em especial o Safari do iPhone, que apaga dados de sites pouco usados depois de 7 dias sem `persist()` concedido.
- **Produção** (Render + Neon): ainda não publicada.
- Duas abas abertas ao mesmo tempo sincronizando (a trava `navigator.locks` existe, mas não foi exercitada num teste).
- Migração do banco local para uma `version(2)`: ainda não existe; só a persistência ao fechar e reabrir foi testada.
- Aviso "Nova versão disponível" com um segundo build publicado por cima (o mecanismo existe; o roteiro não publicou duas versões).

## 5. Problemas encontrados e corrigidos

- O aparelho não conhecia o `id` interno do dispositivo, só o identificador que ele mesmo gera → a operação usa o identificador (D-026).
- `"dados": null` nos itens removidos do pull → campos nulos omitidos.
- Método `repetida()` com o mesmo nome do campo do `record` → renomeado.
- Mensagem genérica ("viagem em andamento") quando a viagem estava cancelada → mensagem própria; e o botão "Corrigir e enviar de novo" não aparece quando reenviar não adiantaria.
- Uma barra invertida no heredoc virou quebra de linha (problema já conhecido) → corrigido com o editor.

## 6. Pendências

- Fase 6: offline do gestor, `CONFLITO` e tela de resolução, "Pendências da frota", colunas `tratada_*` (e troca do gatilho de `operacoes_processadas`).
- Limite de 256 KB por lote (só o de 100 operações está implementado) → Fase 9.
- Testes em celular real → antes de liberar para os motoristas (Fase 10, piloto).
- Antigas: `.gitignore` para `.claude/`, `.mcp.json` e `skills-lock.json`; apagar o serviço `gestao-frota-poc` no Render; telas pendentes da Fase 4 (corrigir valor de despesa, corrigir datas, filtros e paginação).

## 7. Como validar

1. Entre como motorista com internet e espere "Tudo enviado".
2. Desligue o Wi-Fi e os dados (ou use o modo avião). Inicie a viagem, lance uma despesa e finalize. Cada registro aparece na hora, com "Aguardando envio", e a faixa amarela mostra quantos faltam.
3. Feche o aplicativo e abra de novo, ainda sem internet: ele abre com tudo o que você registrou.
4. Religue a internet: em segundos a faixa muda para "Tudo enviado", e o gestor vê a viagem concluída e a despesa.
5. Para ver uma recusa: com o motorista sem internet, lance uma despesa; como gestor, cancele essa viagem; religue o motorista e abra **Pendências**.

## 8. Situação

Implementado e testado localmente (servidor, aparelho e roteiro com rede cortada). Não publicado.

## 9. Melhorias pedidas na aprovação

- **KM em cinza:** o campo de KM de saída mostra o último KM conhecido do caminhão como texto de exemplo, só como referência; o de chegada mostra o KM de saída. A viagem passou a trazer `caminhao.ultimaKm` (gestor e motorista; não é dado financeiro). Quando uma viagem termina, as viagens planejadas do mesmo caminhão voltam no pull com o KM novo. No aparelho, vale também o KM de chegada de outra viagem da mesma placa feita offline.
- **Autocompletar de cidade** em origem e destino: lista oficial do IBGE (5.571 municípios em `frontend/src/dados/municipios.json`, baixada uma vez com autorização, D-030), carregada só quando o campo aparece; ignora acentos; nome exato primeiro; cidades já usadas pela frota no topo. O texto continua livre.
- **"Opcional" dentro do campo vazio** (carga, peso, observações, litros, descrição, KM do cadastro de caminhão, justificativa quando não obrigatória). Na revisão apareceu que o **cliente é obrigatório** no servidor e não estava marcado no formulário: agora está.
- **Pontos e vírgula ao digitar** em KM, peso, capacidade, valores em R$ e litros ("100050" → "100.050"; "1250,4" → "1.250,4"; o ponto digitado no lugar da vírgula vira vírgula). O cursor fica no lugar ao corrigir no meio do número.
- Testes: back-end 82 (contrato do motorista atualizado com `ultimaKm` + teste do KM novo no pull); front-end 49 (formatação ao digitar, sugestões de cidade, KM em cinza). Roteiro no Chromium digitando tecla por tecla: sugestões corretas, viagem gravada como `Rio Verde/GO -> São Paulo/SP`, peso 24000.00, frete 102500.50, KM em cinza 182.450.

