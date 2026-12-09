# Sincronização offline-first

> Especificação da Fase 2. Situação: **implementado para o motorista na Fase 5** (push com as 5 operações do motorista, pull do motorista, fila e banco local, Service Worker); **planejado para a Fase 6** o offline do gestor, o resultado `CONFLITO` e a lista "Pendências da frota". O que a implementação definiu além desta especificação está no §12. Fonte: [PROMPT-MASTER.md](PROMPT-MASTER.md) §9; decisões D-012 a D-016 e D-021 em [DECISOES.md](DECISOES.md).

## 1. Visão geral

```
APARELHO                                                   SERVIDOR (fonte da verdade)
┌──────────────────────────────────────────┐
│ Tela ──lê──► visão local = estado do     │
│              servidor + operações        │
│              pendentes por cima          │
│   │                                      │
│   └─grava──► OUTBOX (fila de operações)  │──── POST /api/sync/push ───►  revalida cada operação,
│                                          │◄─── resultado por operação ──  grava e registra a alteração
│ Estado do servidor (cópia local)         │◄─── GET /api/sync/pull ──────  alterações desde o cursor,
│ PENDÊNCIAS · CONFLITOS · cursor          │                                 já filtradas pelo papel
└──────────────────────────────────────────┘
```

Três ideias sustentam o desenho:

1. **O aparelho nunca envia "o registro inteiro".** Ele envia **operações** com intenção ("iniciar viagem com KM 81.000"). O servidor decide se a operação ainda faz sentido com o estado **atual** (§9.5, revalidação).
2. **O que vem do servidor e o que ainda é local ficam separados.** A tela mostra a combinação dos dois. Exemplo: o motorista lança uma despesa offline; ela aparece na lista com o selo "pendente". Se o cache do servidor precisar ser recarregado do zero (cursor inválido, §4.4), as operações pendentes são reaplicadas por cima e **nada se perde**.
3. **Cada operação tem um UUID gerado no aparelho e é idempotente.** Reenviar a mesma operação nunca duplica o efeito (§9.2).

---

## 2. Armazenamento local (IndexedDB)

### 2.1 Um banco por usuário (§9.8, cenário I)
- `frota-global`: só o `identificador_dispositivo` (UUID gerado na instalação) e a lista de perfis locais (id, nome, papel, último acesso). **Nenhum dado de negócio nem segredo.**
- `frota-u-<usuarioId>`: tudo do usuário. O aplicativo abre **somente** o banco de quem está logado. O motorista B, no celular do motorista A, não consegue ler nem enviar nada de A.

### 2.2 Stores do banco do usuário

| Store | Conteúdo |
|---|---|
| `servidor_viagens`, `servidor_despesas`, `servidor_recebimentos`*, `servidor_caminhoes`, `servidor_usuarios`*, `servidor_historico`, `servidor_conflitos`*, `servidor_pendencias_frota`* | Cópia do estado do servidor, já no formato do papel (* só no aparelho do gestor) |
| `outbox` | Operações ainda não confirmadas, em ordem de criação |
| `confirmadas` | Operações aceitas nos últimos 7 dias, para reenvio após uma restauração de backup (§4.4) |
| `pendencias` | Operações recusadas pelo servidor (§9.7) |
| `historico_sync` | Erros, descartes feitos pelo usuário e resultados recentes, para diagnóstico |
| `meta` | `cursor`, `epoca`, `ultima_sincronizacao`, `versao_formato_operacoes` |
| `anexosNaFila` (versão 3, 10.8b) | Fotos e PDFs esperando envio ou recusados, com os bytes; como a `outbox`, só saem do aparelho depois de enviados ou descartados pela pessoa (§14) |

### 2.3 Migrações do IndexedDB (§9.8)
Cada versão do esquema local tem uma função de migração numerada (Dexie, D-009). As regras são:
- Uma migração **nunca apaga** `outbox` nem `pendencias`. Se o formato das operações mudar, a migração converte as operações existentes.
- Os stores `servidor_*` podem ser descartados numa migração: basta zerar o cursor e baixar tudo de novo.
- Cada migração tem um teste que parte de um banco da versão anterior, com operações pendentes, e confere que elas sobreviveram (`fake-indexeddb`).

---

## 3. Envio: `POST /api/sync/push` (§9.6)

### 3.1 Formato da operação (§9.2)

```json
{
  "id": "6f1c…",                       // UUID gerado no aparelho = chave de idempotência
  "usuarioId": "a1b2…",                // conferido com o token; não pode ser outro
  "dispositivoId": "d4e5…",            // conferido com a sessão
  "tipo": "REGISTRAR_DESPESA",
  "entidade": "DESPESA",
  "entidadeId": "9a8b…",               // UUID da despesa, também gerado no aparelho
  "dependeDe": ["5c4d…"],             // operações que precisam ser processadas antes (§3.4)
  "criadoEmDispositivo": "2026-12-10T22:14:03-03:00",
  "versaoFormato": 1,
  "dados": { "viagemId": "…", "categoria": "PEDAGIO", "valor": "37.40", "data": "2026-12-10" }
}
```

### 3.2 Catálogo de operações

| Tipo | Papel | Observação |
|---|---|---|
| `INICIAR_VIAGEM` | Motorista; gestor em nome (D-011) | `kmInicial`, `dataSaida`; o gestor envia também `justificativa` |
| `FINALIZAR_VIAGEM` | Motorista; gestor em nome | `kmFinal`, `dataChegada`, `observacao?` (Fase 10; não entra na comparação de repetição, D-027: vale a primeira) |
| `REGISTRAR_DESPESA` | Motorista (viagem própria em andamento); gestor (qualquer viagem) | |
| `CORRIGIR_DESPESA` | Motorista (própria, viagem em andamento); gestor | Campos com valor-base (§6) |
| `CANCELAR_DESPESA` | Idem | `motivo` |
| `CRIAR_VIAGEM`, `ALTERAR_VIAGEM`, `CANCELAR_VIAGEM` | Gestor | `ALTERAR_VIAGEM` leva os campos com valor-base. Desde a V8 (Fase 10), também os campos de coleta, entrega, `dataPrevistaEntrega` e os valores da carga, com conflito campo a campo; o pull do motorista leva os detalhes, nunca os valores |
| `CORRIGIR_KM`, `ACEITAR_DIVERGENCIA_KM` | Gestor | `justificativa` |
| `REGISTRAR_RECEBIMENTO`, `ESTORNAR_RECEBIMENTO` | Gestor | |
| `CRIAR_CAMINHAO`, `ALTERAR_CAMINHAO`, `DESATIVAR_CAMINHAO`, `REATIVAR_CAMINHAO` | Gestor | |
| `APROVAR_USUARIO`, `DESATIVAR_USUARIO`, `REVOGAR_DISPOSITIVO` | Gestor | |
| `RESOLVER_CONFLITO` | Gestor | §6.3 |

Ficam **fora do push** e exigem conexão (D-008): login, criação de conta, redefinição de senha, promoção a gestor, geração de códigos de redefinição e consulta da auditoria completa.

### 3.3 Idempotência (§7.7, cenários B e H)
1. O servidor calcula o **hash SHA-256 do conteúdo canônico**: `tipo` + `entidadeId` + `dados`, com chaves em ordem alfabética, sem espaços e com valores em R$ normalizados para duas casas (`"37.4"` e `"37.40"` dão o mesmo hash). A ideia vem do `Idempotencia.java` do projeto anterior (relatório da Fase 1, §3, item 6).
2. Ele procura `(usuario_id, operacao_id)` em `operacoes_processadas`:
   - **não existe:** processa a operação;
   - **existe com o mesmo hash:** devolve o **resultado guardado**, marcado `repetida: true`, sem executar nada de novo;
   - **existe com hash diferente:** recusa com `CONTEUDO_DIVERGENTE` e registra a ocorrência na auditoria (cenário H).
3. O efeito da operação **e** a linha em `operacoes_processadas` são gravados **na mesma transação**. Por isso não existe "gravou a despesa mas não registrou que processou", nem o contrário.
4. Se duas requisições trouxerem a mesma operação ao mesmo tempo, o índice único faz a segunda transação falhar. O servidor então devolve o resultado da primeira.

**Cenário B, passo a passo:** o aparelho envia um lote de 10 operações; o servidor grava as 6 primeiras e a conexão cai. O aparelho não recebeu resposta nenhuma e reenvia as 10. O servidor devolve as 6 primeiras como `repetida` e processa as 4 restantes. Resultado: nenhuma duplicata.

### 3.4 Ordem e dependências (§9.3)
- O aparelho envia as operações **na ordem em que foram criadas**, e o servidor processa o lote **em sequência**, cada operação na **sua própria transação**. Uma recusa não desfaz as outras.
- `dependeDe` lista as operações pendentes de que esta depende, por exemplo `REGISTRAR_DESPESA` depende de `INICIAR_VIAGEM` se a viagem foi iniciada offline. O aparelho preenche isso automaticamente.
- No servidor:
  - se uma dependência **ainda não foi processada** (não está no lote nem em `operacoes_processadas`), a operação volta como `ADIADA`, sem efeito e sem registro, e o aparelho reenvia depois;
  - se a dependência **já foi processada**, com qualquer resultado, a operação é **revalidada contra o estado atual** (§9.5).

  Exemplo: `INICIAR_VIAGEM` foi recusada porque o gestor cancelou a viagem. A despesa que dependia dela é processada, encontra a viagem cancelada e é recusada com `VIAGEM_CANCELADA`, que é o motivo verdadeiro, em vez de um genérico "dependência falhou".
- Limite por lote: 100 operações ou 256 KB. Acima de 256 KB o servidor responde **413 `CORPO_GRANDE`** (Fase 9). O aparelho monta lotes de até **200 KB** (`loteQueCabe`), sem mudar a ordem, e sempre com pelo menos uma operação; com isso, uma fila longa de textos grandes vira vários envios em vez de um 413 eterno.

### 3.5 Resposta

```json
{
  "resultados": [
    { "id": "…", "situacao": "ACEITA",    "avisos": ["PESO_ACIMA_DA_CAPACIDADE"] },
    { "id": "…", "situacao": "ACEITA",    "repetida": true },
    { "id": "…", "situacao": "REJEITADA", "codigo": "VIAGEM_CANCELADA",
      "mensagem": "A viagem foi cancelada pelo gestor em 11/12/2026.",
      "sugestao": "Avise o gestor; ele pode lançar a despesa como administrativa." },
    { "id": "…", "situacao": "CONFLITO",  "conflitos": ["c0f1…"], "aplicados": ["cliente"] },
    { "id": "…", "situacao": "ADIADA",    "codigo": "DEPENDENCIA_PENDENTE" }
  ]
}
```

### 3.6 Segurança do push (§9.8, §11)
- A identidade vem **do token**, nunca do corpo. Uma operação com `usuarioId` diferente do usuário do token é recusada com `IDENTIDADE_INVALIDA`, sem processar, e a tentativa é registrada.
- `dispositivoId` precisa ser o aparelho da sessão. Um aparelho revogado não envia nada.
- A permissão é conferida **por operação**: o motorista que envia `REGISTRAR_RECEBIMENTO` recebe `PERMISSAO_NEGADA`.

---

## 4. Recebimento: `GET /api/sync/pull?cursor=` (§9.6, §7.11)

### 4.1 Resposta

```json
{
  "cursor": "djE6Y2E…",          // opaco para o aparelho
  "temMais": true,
  "alteracoes": [
    { "entidade": "VIAGEM",  "id": "…", "tipo": "ATUALIZADA", "dados": { /* DTO do papel */ } },
    { "entidade": "VIAGEM",  "id": "…", "tipo": "REMOVIDA" }
  ]
}
```

- `ATUALIZADA` traz o **estado atual completo** da entidade, no DTO do papel. Cancelamentos e desativações chegam assim (§9.6, "propagar cancelamentos"): a viagem vem com `status: "CANCELADA"`.
- `REMOVIDA` significa "este registro **saiu da sua visão**", e não que foi apagado. Exemplo: o gestor passa a viagem do motorista A para o B; A recebe `REMOVIDA` e B recebe `ATUALIZADA`.
- Página de até 200 alterações. Se a mesma entidade mudou várias vezes, só o estado final é enviado.

### 4.2 Cursor e sequência monotônica
- Cada gravação sincronizável insere uma linha em `alteracoes` com o próximo `seq`, sob bloqueio, para que a ordem dos números seja a ordem de confirmação (D-014). **Timestamps não são usados** para decidir o que mudou (§7.11).
- O cursor é um texto opaco que codifica `(versão do formato, época, seq)`. O aparelho só guarda e devolve esse texto, sem interpretá-lo.
- O aparelho salva o cursor **depois de aplicar cada página**. Se o pull for interrompido, recomeça da última página aplicada (§9.6, "recuperação de sincronizações interrompidas"). Reaplicar uma página é inofensivo, porque cada alteração substitui o registro pelo estado atual.

### 4.3 Filtro por papel (§6, cenário G)

| Entidade | Gestor | Motorista |
|---|---|---|
| Viagem | Todas, DTO completo | Só as suas, **DTO do motorista**, sem frete, recebimentos, lucro, a receber nem margem; com placa e modelo do caminhão |
| Despesa | Todas | **Todas as despesas das viagens dele**, inclusive as do gestor e as canceladas (Fase 10, D-051), com `lancadaPorVoce`. O responsável pela multa só aparece quando é ele mesmo. Na troca de motorista, as despesas da viagem chegam ao novo e saem do anterior (`REMOVIDA`). `REGISTRAR_DESPESA` e `CORRIGIR_DESPESA` aceitam o campo `responsavelId` só do gestor |
| Recebimento | Todos (Fase 6) | **Nunca** |
| Caminhão | Todos | Só os dados embutidos nas viagens dele |
| Usuário | Todos | Só o próprio perfil |
| Histórico da viagem | Tudo | Só eventos com `visivel_motorista = true` |
| Conflitos e pendências da frota | Todos | Não |

### 4.4 Primeira carga, cursor inválido e restauração de backup (cenário K)
- **Sem cursor (primeira carga):** o servidor anota o `seq` atual, devolve **todo** o conjunto visível em páginas e, no fim, entrega um cursor incremental a partir do `seq` anotado. O que mudar durante a carga vem nas páginas seguintes; repetições são inofensivas.
- **Cursor inválido** responde **410 Gone** com o código `CURSOR_INVALIDO`. Isso acontece quando:
  1. o cursor está malformado;
  2. o `seq` é mais antigo que a retenção de 180 dias, ou seja, o aparelho ficou meses sem sincronizar;
  3. a **época** mudou porque o banco foi restaurado de um backup. Os números de `seq` voltaram para trás, e um cursor antigo pularia dados.
- Diante do 410, o aparelho **descarta só os stores `servidor_*`**, mantém `outbox`, `pendencias` e conflitos, faz a primeira carga de novo e reaplica as operações pendentes por cima. Nenhuma operação local se perde.
- **Restauração de backup (motivo `EPOCA_ALTERADA`):** o aparelho guarda por **7 dias** as operações já confirmadas (store `confirmadas`). Quando a época muda, ele **reenvia** essas operações antes da nova carga. As que o backup restaurado já contém voltam como `repetida` (mesmo ID e mesmo hash); as que se perderam com a restauração são aplicadas de novo. Como o backup é diário, 7 dias cobrem a restauração do último backup com folga.

---

## 5. O ciclo de sincronização no aparelho (§9.9)

**Quando sincroniza:**
- ao abrir o aplicativo;
- no evento `online`;
- quando o aplicativo volta a ficar visível;
- no botão "Sincronizar agora";
- 2 s depois de uma operação nova (para agrupar várias);
- a cada 5 min com o aplicativo aberto (para receber o que o gestor mudou).

**Não há sincronização em segundo plano**, nem no Android. O iPhone não oferece, e manter um único comportamento reduz os casos a testar.

**Passos**, sob um bloqueio `navigator.locks` por usuário, para que duas abas não sincronizem juntas:
1. Garante uma sessão válida, renovando o token se preciso (SEGURANCA.md). Sem sessão, mostra **"Sessão expirada"** e **não envia nada**, mas a fila fica intacta.
2. **Push** em lotes até esvaziar a outbox. As operações `ADIADA` ficam para a próxima rodada.
3. **Pull** até `temMais = false`.
4. Grava `ultima_sincronizacao`.

**Falhas:** tenta de novo com espera crescente (2 s, 4 s, 8 s… até 5 min, com variação aleatória para os aparelhos não baterem juntos no servidor). **Servidor acordando:** o Render levou **33,6 s** para acordar na Fase 1, então o tempo limite da primeira requisição é de **90 s**, e após 5 s a tela mostra "servidor acordando, pode levar até 1 minuto". A interface **nunca trava** esperando (§3): tudo é lido e gravado localmente.

---

## 6. Conflitos (§9.5)

### 6.1 Combinação por campo
Nas operações de edição, cada campo vem como `{ "base": <valor que o aparelho via>, "novo": <valor desejado> }`. Para cada campo:

| Valor atual no servidor | Resultado |
|---|---|
| igual à `base` | Aplica o `novo` |
| igual ao `novo` | Nada a fazer: as duas pontas chegaram ao mesmo valor |
| diferente dos dois | **Conflito** neste campo, com `base`, valor do servidor e valor proposto guardados em `conflitos` |

Os campos sem conflito **são aplicados**, e os conflitantes **esperam** a resolução. Nenhum valor é sobrescrito em silêncio.

Os **comandos de estado** seguem a mesma lógica. `FINALIZAR_VIAGEM` com KM 82.250, numa viagem que o gestor já finalizou em nome do motorista com o **mesmo** KM e a mesma data, é aceito sem efeito. Com KM **diferente**, vira conflito em `km_final`.

### 6.2 O exemplo obrigatório (cenário C)
1. Gestor offline: `ALTERAR_VIAGEM` com `valorFrete: { base: "10000.00", novo: "11000.00" }`.
2. Motorista offline: `FINALIZAR_VIAGEM` com `kmFinal: 82250`, `dataChegada: 2026-12-12`.

Os dois mexem em **campos diferentes**, então os dois são aplicados, em qualquer ordem de chegada. As invariantes financeiras são reconferidas em cada um: o novo frete precisa continuar ≥ total recebido (R5). Se não estiver, a alteração do frete é **recusada**, porque isso é uma regra violada e não um conflito, e vai para as Pendências do gestor.

### 6.3 Cenário D e a resolução manual
Os aparelhos 1 e 2 do gestor mudam o frete de R$ 10.000,00 para R$ 11.000,00 e para R$ 12.000,00, respectivamente. O primeiro a chegar é aplicado. O segundo encontra 11.000 ≠ base 10.000 ≠ 12.000 e vira **conflito**. A tela "Conflitos" mostra as três versões: **base** (10.000), **atual** (11.000, com quem e quando alterou) e **proposta** (12.000, com o aparelho de origem). O gestor escolhe manter, aplicar a proposta ou digitar outro valor, e informa uma justificativa. Isso vira a operação `RESOLVER_CONFLITO`, que passa pelas mesmas validações e **gera auditoria** (§9.5).

### 6.4 E o `@Version`?
Continua em todas as entidades. Ele protege contra duas **transações do servidor** gravando o mesmo registro ao mesmo tempo (por exemplo, o push de dois aparelhos em paralelo). O valor-base por campo resolve o problema **entre aparelhos**, que o `@Version` sozinho não resolveria. O motorista que ficou dois dias offline teria uma versão antiga, e qualquer mudança do gestor, mesmo em outro campo, viraria conflito à toa. Por isso o §9.5 diz para "não depender exclusivamente dele".

---

## 7. Pendências com erro (§9.7)

- Uma operação `REJEITADA` sai da outbox e vai para `pendencias`, com operação, data local, entidade, motivo (`mensagem`) e possível solução (`sugestao`).
- **Corrigir:** abre o formulário preenchido. Salvar gera **uma operação nova** (novo UUID), e a antiga fica marcada como "substituída". A antiga não é reenviada: no servidor, ela já está registrada como recusada, e reenviá-la daria sempre o mesmo resultado.
- **Descartar:** só por ação explícita do usuário, com confirmação. O descarte fica em `historico_sync` e o servidor já guarda a recusa. **Nada é descartado automaticamente** (§9.7).
- Recusas de operações do motorista, como uma despesa numa viagem cancelada, também aparecem para o gestor em **"Pendências da frota"**, com os dados da operação (`operacoes_processadas.dados`). O gestor pode lançar a despesa como administrativa (regra DS8 de REGRAS-NEGOCIO.md) ou arquivar a pendência com justificativa.

---

## 8. Sessão, troca de usuário e perda do aparelho (§9.8, §11)

| Situação | Comportamento |
|---|---|
| Token de acesso expira offline | Nada muda: o uso offline **não depende** de token. Ao voltar a conexão, o aparelho renova o token e sincroniza |
| Renovação falha (30 dias sem conexão, sessão revogada ou usuário desativado) | Aparece **"Sessão expirada"**. O usuário continua usando os dados locais, mas a fila **só sai depois de um novo login do mesmo usuário** |
| Logout | Encerra a sessão no servidor, se houver conexão. **Não apaga** a outbox nem as pendências. Se houver operações pendentes, avisa: "N operações ficarão guardadas neste aparelho até você entrar de novo" |
| Outro usuário entra no mesmo aparelho (cenário I) | Exige conexão. Abre o banco **dele**; o banco do anterior continua intacto e fechado |
| O dono anterior volta | Faz login, o aplicativo reabre o banco dele, e a fila retoma de onde parou |
| Duas abas no mesmo navegador e troca de conta (correção da 10.5, D-053) | As abas dividem o cookie. A renovação diz de quem é o token: a aba que esperava outra pessoa não usa o token e volta para a entrada ("Outra conta entrou neste aparelho"). Cada página do pull diz para quem é, e o aparelho não grava no banco de outra pessoa. Quando uma aba apaga o banco do gestor ao sair, as outras abas fecham esse banco **sem reabrir** e também saem ("Você saiu desta conta em outra aba") |
| Aparelho perdido | O gestor revoga o aparelho, o que revoga as sessões dele; o próximo push vindo de lá é recusado. **Operações que nunca foram enviadas se perdem com o aparelho** (LIMITACOES.md) |
| Armazenamento apagado pelo sistema ou pelo usuário | O aplicativo pede `navigator.storage.persist()` no primeiro login. Se mesmo assim os dados sumirem, o aparelho volta como uma instalação nova. Para reduzir o risco, o aplicativo **avisa quando há operações não enviadas há mais de 24 h** |

---

## 9. Indicadores na tela (§9.10)

| Estado | Quando aparece |
|---|---|
| Offline / Online | `navigator.onLine` **e** o resultado da última tentativa (o Wi-Fi pode estar conectado sem internet) |
| Sincronizando | Ciclo em andamento |
| N operações pendentes | Tamanho da outbox |
| Última sincronização | Horário (dd/mm/aaaa hh:mm) da última sincronização completa |
| Sessão expirada | Renovação recusada |
| Erro de sincronização | Última tentativa falhou por motivo diferente de offline |
| Conflito pendente | Há conflitos abertos (gestor) ou operações próprias em conflito (motorista) |
| Dados desatualizados | Última sincronização completa há mais de 24 h |

---

## 10. Atualização do PWA com operações pendentes (cenário J)

- O cache do Service Worker (arquivos do aplicativo) e o IndexedDB (dados) são **independentes**: trocar a versão do aplicativo não apaga dados.
- Uma versão nova **espera** (sem `skipWaiting` automático, D-021). O aplicativo mostra "Nova versão disponível" e só aplica quando o usuário toca **e** não há sincronização em andamento.
- Operações criadas pela versão antiga continuam válidas: o servidor aceita o `versaoFormato` atual **e o anterior**, e as migrações do IndexedDB convertem a outbox quando o formato mudar (§2.3).

---

## 11. Onde cada cenário obrigatório é garantido (§9.11)

| Cenário | Mecanismo | Seção |
|---|---|---|
| A. Motorista offline inicia, lança despesas e finaliza | Outbox ordenada, `dependeDe`, idempotência | 3.3, 3.4 |
| B. Queda de rede no meio do lote | Uma transação por operação + resultado guardado | 3.3 |
| C. Frete do gestor × finalização do motorista | Combinação por campo | 6.2 |
| D. Dois aparelhos do gestor, mesmo campo | Conflito por campo + resolução manual | 6.3 |
| E. Viagem cancelada com despesa pendente | Revalidação → Pendências (aparelho e gestor) | 3.4, 7 |
| F. Servidor suspenso | Uso 100% local, espera crescente, tempo limite de 90 s | 5 |
| G. Motorista nunca recebe frete ou recebimentos | DTO por papel no pull e na API + testes de contrato | 4.3 |
| H. Mesmo UUID com outro conteúdo | Hash canônico → `CONTEUDO_DIVERGENTE` | 3.3 |
| I. Troca de usuário no aparelho | Um banco por usuário + identidade conferida no servidor | 2.1, 3.6, 8 |
| J. Atualização do PWA com fila | Atualização controlada + migrações que preservam a outbox | 10 |
| K. Cursor inválido | 410 → nova carga mantendo a fila | 4.4 |

Os testes de cada cenário estão em [TESTES.md](TESTES.md).

---

## 13. O que a Fase 6 implementou (etapa 1: conflitos e Pendências da frota; etapa 2: gestor offline)

**Servidor.**
- `CamposComBase` (módulo compartilhado) faz a combinação por campo da §6.1. `GestaoDeViagens.editarPorCampos` e `Despesas.corrigirPorCampos` aplicam os campos sem disputa e devolvem os conflitantes, sem gravá-los. As regras continuam: frete abaixo do recebido é **recusa** (`FRETE_ABAIXO_DO_RECEBIDO`), não conflito.
- Push: `ALTERAR_VIAGEM` (gestor) entrou. `CORRIGIR_DESPESA` com terceiro valor e transição já feita com outros valores viram `CONFLITO`, substituindo D-027/D-028 (D-031). Na transição, um conflito **por campo** que difere (KM e/ou data), com base vazia. Conflitos e registro da operação na mesma transação do efeito.
- Tabela `conflitos` (V4): um por campo; só muda **uma vez**, de ABERTO para RESOLVIDO e só nas colunas da resolução (gatilho); nunca se apaga.
- Resolução (`Conflitos.resolver`, online): o gestor manda o valor atual que viu; se mudou, 409 `VALOR_MUDOU`. Aplica pelo mesmo caso de uso, com justificativa, e gera auditoria `CONFLITO/RESOLUCAO`.
- Pendências da frota (`PendenciasDaFrota`): recusas de **motoristas** ainda não tratadas. Lançar como despesa administrativa (DS8, mesmo ID da despesa do aparelho, para um reenvio não duplicar) ou arquivar, sempre com justificativa. O tratamento grava as colunas `tratada_*` (V4), uma única vez; o gatilho novo libera só elas.

**Aparelho do motorista.** `CONFLITO` não é recusa: sai da fila como confirmada, e a tela mostra o aviso "o gestor vai decidir qual valor fica". Não aparece nas Pendências do motorista.

**Gestor (online).** Aba "Decisões (n)" com os conflitos (antes das mudanças / fica agora / proposta; manter, usar a proposta ou digitar outro valor, com justificativa) e as Pendências da frota (lançar como administrativa ou arquivar).

**Etapa 2 (gestor offline).**
- *Pull do gestor.* Cada módulo fornece, na própria camada `api`, um `FormatoDoGestor` que monta os itens com os **mesmos DTOs** das rotas online (D-034). O módulo de sincronização só conhece a interface (no módulo compartilhado), e por isso não depende dos DTOs de ninguém (ArchUnit). Primeira carga: todas as entidades, na ordem pessoas → caminhões → viagens → despesas → recebimentos → histórico. Incremental: a tabela `alteracoes` inteira. Aceitar um alerta de KM agora registra a viagem, para o alerta sumir dos outros aparelhos.
- *Push do gestor.* As operações administrativas listadas em API.md passam pelos mesmos casos de uso da tela. `ALTERAR_CAMINHAO` combina por campo; no mesmo campo, recusa (`CAMINHAO_ALTERADO`) em vez de conflito (D-036).
- *Aparelho do gestor.* O banco local ganhou `recebimentos`, `caminhoes` e `usuarios` (Dexie `version(2)`, só tabelas novas: a fila fica intacta). As telas Viagens, Ficha, Caminhões e Alertas de KM leem do aparelho e gravam pela fila. A visão combinada (`visaoGestor.ts`) aplica a fila e **soma os totais** de despesas e recebimentos no próprio aparelho (D-035). Ao mudar de papel (motorista promovido), o aparelho apaga os dados baixados e baixa de novo no formato novo; a fila fica.
- *Resposta na tela.* Com internet, a ação espera até 4 s pela resposta: recusa aparece no formulário e **não** vai para Pendências (D-037); sem internet, aviso "ficou guardado neste aparelho". O que for recusado depois (feito offline) aparece na aba Pendências, que agora existe também para o gestor (só aparece quando há algo).
- *Corrida corrigida.* Uma ação feita durante uma rodada de sincronização esperava essa mesma rodada, que já tinha lido a fila antes dela; a tela dizia "guardado no aparelho" mesmo com internet. Agora espera a rodada terminar e roda outra.
- *Continua online:* Usuários, Decisões, leituras de KM do caminhão e auditoria. Depois de uma ação em Usuários ou Decisões, o aparelho sincroniza na hora.

**Limites conhecidos.** O último KM do caminhão (referência em cinza) só se atualiza quando o caminhão muda, e não quando uma viagem dele termina. Conflito em `motoristaId`/`caminhaoId` mostra o identificador, não o nome. O aparelho do gestor guarda dados financeiros sem criptografia (D-016).

## 12. O que a Fase 5 implementou e definiu

**Servidor** (`sincronizacao/aplicacao`: `EnvioDeOperacoes`, `ConsultaDeAlteracoes`, `HashDeOperacao`; migração `V3__sincronizacao.sql`).
- Operações aceitas no push: `INICIAR_VIAGEM`, `FINALIZAR_VIAGEM`, `REGISTRAR_DESPESA`, `CORRIGIR_DESPESA`, `CANCELAR_DESPESA`. Qualquer outro tipo volta `REJEITADA` com `TIPO_NAO_SUPORTADO` (o gestor continua usando as rotas online até a Fase 6).
- Cada operação chama **o mesmo caso de uso** da tela online (`ExecucaoDeViagens`, `Despesas`): as regras valem igual com ou sem internet.
- `dispositivoId` na operação é o **identificador gerado pelo aplicativo** (`frota.aparelho`), o único que o aparelho conhece; o servidor compara com o aparelho da sessão (D-026).
- Transição repetida (D-027): iniciar/finalizar uma viagem que já está nesse estado **com os mesmos KM e data** é aceito sem efeito; com valores diferentes é recusado com `VIAGEM_JA_INICIADA`/`VIAGEM_JA_FINALIZADA` e a mensagem traz o que ficou registrado ("A viagem já foi finalizada com KM 100.800 em 08/12/2026."). Cancelar despesa já cancelada é aceito sem efeito.
- `CORRIGIR_DESPESA` leva `{"campos": {"valor": {"base": "300.00", "novo": "320.00"}}}`. Campo com o valor-base → aplica; já com o valor novo → nada a fazer; com um terceiro valor → `REJEITADA` com `DESPESA_ALTERADA` (D-028; na Fase 6 vira `CONFLITO`).
- Recusas guardam `dados` em `operacoes_processadas` para a lista do gestor (Fase 6).
- Pull só para o motorista nesta fase (o gestor recebe 403 `SINCRONIZACAO_SO_MOTORISTA`). Itens: `{entidade, id, tipo: ATUALIZADA|REMOVIDA, dados}`; `dados` some quando `REMOVIDA`. Formatos idênticos aos da API online do motorista (o teste compara um com o outro).
- Cursor: base64url de `v1|<época>|S|<seq>` (incremental) ou `v1|<época>|I|<seqAnotado>|<posição>` (primeira carga em páginas de 200). Época diferente → 410 `EPOCA_ALTERADA`; cursor malformado ou à frente do servidor → 410 `CURSOR_INVALIDO`.
- **Implementado na Fase 9:** o limite de 256 KB por lote (servidor) e o corte por tamanho no aparelho (§3.4).

**Aparelho** (`frontend/src/dados-locais/`).
- `banco.ts`: Dexie 4, um banco `frota-u-<id>` por usuário com `viagens`, `despesas`, `historico`, `fila`, `confirmadas`, `pendencias`, `meta`; `frota-global` só com perfis (id, nome, papel).
- `operacoes.ts`: monta as operações e o `dependeDe` (despesa depende do início pendente; fim depende de tudo da viagem; correção/cancelamento dependem do lançamento). Operação criada nunca é alterada.
- `visao.ts`: visão combinada pura (servidor + fila) com o selo "Aguardando envio".
- `sincronizacao.ts`: envia em lotes de 100, recebe página a página gravando o cursor na mesma transação, trata 410 (com reenvio das confirmadas dos últimos 7 dias quando a época muda).
- `ProvedorDeSincronizacao.tsx`: gatilhos (abrir, `online`, voltar ao aplicativo, botão, depois de cada registro, a cada 5 min), uma rodada por vez (trava do navegador por usuário), espera crescente de 2 s a 5 min com sorteio, aviso "servidor acordando" depois de 5 s.
- Sessão: sem conexão na abertura, entra o último motorista que não tocou em "Sair" (perfil local). Sessão expirada volta à tela de entrada **sem apagar a fila**. "Sair" com registros pendentes pede confirmação. No login, `navigator.storage.persist()`.
- Service Worker (`frontend/sw/sw.js`, gerado no build com a lista de arquivos): navegação tenta a rede por até 3 s e depois usa a cópia guardada (D-029); arquivos do build vêm do cache; `/api` nunca passa por ele; versão nova só assume quando a pessoa toca em "Atualizar agora".
- **Ainda não há version(2)** do banco local; o teste cobre a fila sobrevivendo a fechar e reabrir o banco. O teste de migração real entra junto com a primeira mudança de formato.

## 14. Anexos sem sinal (etapa 10.8b, D-058)
- **Fluxo:** a pessoa escolhe a foto → o aparelho reduz (1600 px, JPEG) → grava em `anexosNaFila` com um ID gerado no aparelho → tenta enviar (`POST /api/anexos`, multipart), sempre com o mesmo ID. Com internet, isso leva um instante; sem internet, a foto fica "Guardado neste aparelho".
- **Quando envia:** depois de cada sincronização que deu certo (abrir o app, voltar a rede, voltar ao app, a cada 5 min) e logo depois de anexar. É um processo separado da fila de operações, com a trava `frota-anexos-<usuário>` entre abas, para um envio demorado não segurar os registros.
- **Ordem:** um anexo cujo lançamento ainda está na `outbox` ou em `pendencias` espera.
- **Falhas:** passageiras (sem rede, 401, 408, 429, 5xx, `ANEXOS_DESLIGADOS`) esperam a próxima rodada; sem rede, a rodada para. As definitivas viram `RECUSADO`, com o motivo na linha do lançamento e o botão "Descartar".
- **Limites:** 20 arquivos esperando por pessoa no aparelho; 10 por lançamento, contando o servidor e a fila.
- **Indicadores:** a faixa do topo soma "N anexos aguardando envio" e avisa os recusados; "Sair" pede confirmação se houver anexo na fila; o gestor não apaga o aparelho ao sair se houver anexo na fila (D-043).
- **Migração:** a versão 3 só acrescenta a tabela (teste em `banco.test.ts`, que parte de um banco da versão 2 com fila e pendência).
