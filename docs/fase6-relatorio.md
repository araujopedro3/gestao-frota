# Fase 6 — Offline do gestor e conflitos

**Situação:** publicada no Render em 09/12/2026 (último commit `cc572eb`, CI verde). O usuário testou em produção. **Aprovada pelo usuário em 09/12/2026.** No teste, o usuário estranhou que o motorista não via as despesas da viagem; eram despesas lançadas pelo gestor, que pela regra não vão para o motorista (SINCRONIZACAO §4.3). O comportamento foi confirmado como correto.

Decisões do plano (aprovado em 08/12/2026): (A) aprovar/desativar usuário, revogar aparelho, promover a gestor e ver a auditoria ficam só online; (B) resolver conflito exige conexão; (C) sem bibliotecas novas; (D) duas etapas: primeiro conflitos e Pendências da frota com o gestor online, depois o gestor offline. Decisões tomadas na implementação: D-031 a D-037.

## 1. O que foi feito

**Etapa 1: conflitos e Pendências da frota (gestor online)**
- Combinação por campo com valor-base (`CamposComBase`) para viagem e despesa. Campos diferentes se combinam; o mesmo campo com um terceiro valor vira **conflito**, que não sobrescreve nada.
- Tabela `conflitos` (V4): um registro por campo, resolvido uma única vez, nunca apagado (gatilho no banco).
- Aba **Decisões (n)** do gestor: cada conflito mostra o valor de antes, o que vale agora e a proposta; o gestor mantém, aplica a proposta ou digita outro valor, sempre com justificativa. Também mostra as Pendências da frota: despesas recusadas de motoristas, que o gestor lança como administrativas ou arquiva.
- Início ou fim de viagem já feitos com outros KM ou data viram conflito em vez de recusa (D-031).

**Etapa 2: gestor offline**
- **Servidor:** pull do gestor com a frota inteira, no mesmo formato das rotas online (D-034); push com criar, alterar e cancelar viagem, aceitar alerta de KM, registrar e estornar recebimento, e cadastrar, alterar, desativar e reativar caminhão.
- **Aparelho:** o gestor usa o mesmo motor de sincronização do motorista. Viagens, Ficha, Caminhões e Alertas de KM abrem e funcionam sem internet, com o selo "Aguardando envio". Os totais são somados no aparelho (D-035). Pendências passou a existir também para o gestor, e o aplicativo abre sem internet para o último perfil conectado, motorista ou gestor.
- **Correções encontradas no caminho:**
  - uma ação feita durante uma rodada de sincronização dizia "guardado no aparelho" mesmo com internet (corrida no provedor, que já existia);
  - uma recusa mostrada no formulário também ia para Pendências (D-037);
  - **achado pelo CI:** a lista de Pendências da frota dava erro 500 sempre que existia uma recusa de motorista apontando para viagem inexistente. A busca do trajeto lançava erro dentro da transação da listagem, e o Spring desfazia tudo mesmo com o erro capturado. Corrigido com `GestaoDeViagens.trajeto`, que não lança erro, e com um teste de regressão que falhava antes da correção.

## 2. Arquivos principais

- **Banco:** `V4__conflitos_e_pendencias.sql`.
- **Servidor:**
  - `compartilhado/aplicacao/{CamposComBase, FormatoDoGestor}`;
  - `sincronizacao/aplicacao/{Conflitos, PendenciasDaFrota, EnvioDeOperacoes, ConsultaDeAlteracoes}`;
  - `sincronizacao/api/ConflitosController`;
  - `*/api/*NoPullDoGestor` (viagens, histórico, financeiro, frota, usuários);
  - alterados `GestaoDeViagens`, `Despesas`, `Recebimentos`, `GestaoDeCaminhoes`, `Quilometragem`, `RegistroDeAlteracoes`.
- **Testes do servidor:** `ConflitosIntegracaoTest` (7) e `GestorOfflineIntegracaoTest` (5); `SincronizacaoIntegracaoTest` ajustado.
- **Aparelho:**
  - `dados-locais/{visaoGestor, useFrota}.ts` (novos);
  - alterados `banco`, `operacoes`, `sincronizacao`, `visao`, `ProvedorDeSincronizacao` e `contexto`;
  - páginas `Decisoes` (nova), `Viagens`, `FichaViagem`, `Caminhoes`, `AlertasKm`, `Pendencias`, `Casca` e `Usuarios`;
  - `servicos/decisoes.ts`.
- **Testes do aparelho:** `visaoGestor.test.ts` (7) e `decisoes.test.ts`.
- **Documentos:** API.md, SINCRONIZACAO.md §13, DECISOES (D-031 a D-037), MODELO-DADOS (V4), ROADMAP.

## 3. Decisões

- **D-031:** valores diferentes no mesmo dado viram conflito, não recusa.
- **D-032:** a resolução confere o valor que o gestor viu (`VALOR_MUDOU`).
- **D-033:** a despesa administrativa reaproveita o ID do aparelho.
- **D-034:** o pull do gestor usa os DTOs das rotas online.
- **D-035:** os totais são somados no aparelho.
- **D-036:** caminhão editado em dois aparelhos é recusado, não vira conflito.
- **D-037:** a recusa vista na hora não vai para Pendências do gestor.

Exemplo que guiou o desenho: o gestor muda o frete no celular, sem sinal, e o escritório muda o frete e o destino da mesma viagem. Quando a rede volta, o destino do escritório e o cliente do celular ficam os dois; o frete vira uma decisão na aba Decisões.

## 4. Testes, com evidência

- **Back-end:** `./mvnw verify` → `Tests run: 95, Failures: 0, Errors: 0` e `BUILD SUCCESS`, com PostgreSQL real via Testcontainers e as regras do ArchUnit. Destaques:
  - o contrato compara cada item do pull do gestor com a rota online;
  - um dia offline do gestor (7 operações dependentes) vai em um lote, e reenviar o lote não duplica nada;
  - motorista que tenta operações do gestor recebe `PERMISSAO_NEGADA`;
  - caminhão alterado em dois aparelhos é recusado com explicação;
  - na etapa 1, um teste pegou uma mutação proposital (remover a conferência do `atualVisto`).
- **Front-end:** `vitest` → 59 testes, três rodadas seguidas sem falha; `tsc -b`, `oxlint` e `npm run build` limpos.
- **Roteiro no Chromium (`fase6b.mjs`, imagem Docker local, rede cortada pelo DevTools):**
  - o gestor recarregou o app sem internet e viu as viagens;
  - cadastrou um caminhão, criou uma viagem com ele, iniciou a viagem, lançou um pedágio de R$ 42,50 e um recebimento de R$ 5.000,00, e alterou o frete e o cliente de outra viagem;
  - a ficha mostrou lucro de R$ 14.957,50 e "Aguardando envio" ainda sem rede;
  - com a rede de volta: tudo no servidor, cliente e destino combinados, o frete em conflito, menu "Decisões (1)" e nenhum erro de JavaScript.
- **Roteiros anteriores repetidos com a imagem nova:** Fase 4 (`telas4`, `telas4b`), Fase 5 (`offline5`, incluindo motorista sem ver frete), melhorias e etapa 1. Todos passaram. O aviso "motorista vê frete?" do `telas4` era falso positivo: a busca casou com "26.000 kg".

## 5. O que não foi testado

- Celular de verdade (só Chromium emulando 390 px) e iPhone/Safari.
- Produção (Render + Neon); a etapa 2 não foi publicada.
- Dois gestores reais ao mesmo tempo pela interface (o caso foi coberto por testes de integração e pelo roteiro, com o "escritório" pela API).
- Frota grande: o aparelho do gestor recalcula a lista inteira a cada mudança. Isso basta para dezenas de viagens, mas não foi medido com milhares.

## 6. Problemas conhecidos

- **KM de referência do caminhão:** o último KM (em cinza) só se atualiza no aparelho quando o próprio caminhão muda, e não quando uma viagem dele termina; a referência pode ficar atrasada até a próxima mudança do caminhão.
- **Conflito em motorista ou caminhão** mostra o identificador, não o nome.
- **Dados financeiros sem criptografia** no aparelho do gestor (D-016, já aceito para o motorista).
- **Abas do menu cortadas no celular:** o gestor tem até 7 abas, com rolagem horizontal (comportamento que já existia).
- **Leituras de KM do caminhão** só funcionam com internet.

## 7. Pendências

- Publicar (push e deploy) e o usuário testar.
- Limite de 256 KB por lote (Fase 9).
- `.gitignore` para `.claude/`, `.mcp.json` e `skills-lock.json`.
- Apagar o serviço `gestao-frota-poc` (ação do usuário).

## 8. Como validar

1. **Gestor sem internet:**
   1. Entre como gestor no celular, abra Viagens e ligue o modo avião.
   2. Cadastre um caminhão, crie uma viagem com ele, inicie a viagem, lance uma despesa e um recebimento.
   3. Confira a faixa amarela, os selos "Aguardando envio" e os totais da ficha.
   4. Desligue o modo avião: a faixa deve voltar a "Tudo enviado".
2. **Conflito:**
   1. Sem internet, mude o frete de uma viagem.
   2. Em outro aparelho, com internet, mude o frete e o destino da mesma viagem.
   3. Volte a internet: o destino fica, e o frete aparece em Decisões.
3. **Recusa na hora:** com internet, reduza o frete abaixo do já recebido. O erro aparece no formulário e não em Pendências.

## 9. Situação

Publicada, testada pelo usuário em produção e **aprovada em 09/12/2026**.
