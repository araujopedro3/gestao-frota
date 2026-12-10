# Contratos da API REST

> Especificação da Fase 2. Situação: **planejado**. Os endpoints entram por fase: autenticação na 3; gestor e motorista online na 4; `/api/sync` nas 5 e 6. Os detalhes de campo podem ser ajustados na implementação, mas **as regras de visibilidade por papel não**. Fonte: [PROMPT-MASTER.md](PROMPT-MASTER.md) §6, §9.6 e §11.

## 1. Convenções

| Item | Convenção | Exemplo |
|---|---|---|
| Prefixo | `/api` | |
| Nomes no JSON | camelCase | `valorFrete`, `kmInicial` |
| Dinheiro | **texto** com duas casas e ponto decimal | `"valorFrete": "10000.00"` |
| Data de negócio | ISO `aaaa-mm-dd`. A tela converte para dd/mm/aaaa | `"dataSaida": "2026-12-10"` |
| Instante | ISO-8601 com fuso | `"criadoEm": "2026-12-11T07:00:12-03:00"` |
| IDs | UUID em texto | |
| Avisos (não bloqueiam) | Ações sobre viagem respondem `{viagem, avisos}`; lançamento de despesa responde `{despesa, avisos}`. Os avisos ficam **fora** do DTO para não mudar a lista exata de chaves do motorista (§5.2) | `{"viagem": {…}, "avisos": ["PESO_ACIMA_DA_CAPACIDADE"]}` |
| Erros | **Problem Details (RFC 9457)**, suportado nativamente pelo Spring, com o campo extra `codigo` | ver §1.1 |

**Por que dinheiro em texto:** `10000.10 + 0.20` em ponto flutuante dá `10000.300000000001`. Em texto, o valor chega exato e vira `BigDecimal` no Java e centavos `BigInt` no TypeScript (D-013).

### 1.1 Códigos HTTP e erros

| HTTP | Quando | Exemplo de `codigo` |
|---|---|---|
| 400 | Dados malformados ou inválidos (Bean Validation) | `DADOS_INVALIDOS`, com a lista de campos |
| 401 | Sem sessão válida | `NAO_AUTENTICADO` |
| 403 | Papel errado para a rota | `PERMISSAO_NEGADA` |
| 404 | Não existe **ou não é do usuário** | `NAO_ENCONTRADO` |
| 409 | Versão desatualizada ou valor único repetido | `VERSAO_DESATUALIZADA`, `PLACA_JA_CADASTRADA`, `CAMINHAO_EM_USO` |
| 410 | Cursor de sincronização inválido | `CURSOR_INVALIDO` |
| 422 | Regra de negócio violada | `FRETE_ABAIXO_DO_RECEBIDO`, `VIAGEM_NAO_EM_ANDAMENTO`, `KM_FINAL_MENOR` |
| 429 | Limite de tentativas | `MUITAS_TENTATIVAS` |

```json
{
  "type": "https://gestao-frota/erros/frete-abaixo-do-recebido",
  "title": "Frete menor que o total já recebido",
  "status": 422,
  "codigo": "FRETE_ABAIXO_DO_RECEBIDO",
  "detail": "O frete não pode ficar abaixo de R$ 6.000,00, que já foram recebidos. Estorne recebimentos antes."
}
```

### 1.2 Concorrência nas rotas online
As edições online (`PATCH`) enviam a `versao` que a tela leu. Se outra pessoa gravou antes, a resposta é **409 `VERSAO_DESATUALIZADA`**, e a tela recarrega e mostra o que mudou. **Offline**, a combinação é feita por campo (SINCRONIZACAO.md §6). São dois mecanismos para duas situações: online, o usuário está vendo dados frescos, e recusar é simples e honesto; offline, a defasagem pode ser de dias, e recusar tudo faria perder trabalho.

### 1.3 Listas
Paginação com `?pagina=0&tamanho=50` (máximo de 200). Filtros de período com `?de=aaaa-mm-dd&ate=aaaa-mm-dd`, inclusivos, aplicados à `dataSaida` (D-017).

---

## 2. Autenticação e conta

| Método e rota | Papel | Corpo / resposta |
|---|---|---|
| `POST /api/auth/cadastro` | público | `{nome, email, senha, telefone?}` → 201 `{situacao: "GESTOR_ATIVO" \| "AGUARDANDO_APROVACAO", codigosEmergencia?: [...]}` |
| `POST /api/auth/login` | público | `{email, senha, dispositivo: {identificador, nome, plataforma}}` → 200 `{tokenAcesso, expiraEm, usuario: {id, nome, papel}}` + cookie de renovação |
| `POST /api/auth/renovar` | cookie | cabeçalho `X-Frota-Csrf: 1` → 200 `{tokenAcesso, expiraEm, usuarioId}` + cookie novo. `usuarioId` (correção da 10.5, D-053): de quem é o token; a aba que esperava outra pessoa não o usa |
| `POST /api/auth/sair` | cookie | 204 |
| `POST /api/auth/redefinir` | público | `{email, codigo, novaSenha}` → 204 |
| `GET /api/eu` | logado | `{id, nome, email, telefone, papel}` |
| `POST /api/eu/senha` | logado | `{senhaAtual, novaSenha}` → 204; revoga as outras sessões |
| `GET /api/eu/sessoes`, `DELETE /api/eu/sessoes/{id}` | logado | Sessões e aparelhos do próprio usuário |

---

## 3. Rotas do gestor (`/api/gestor/**`, papel GESTOR)

### Caminhões
`GET /caminhoes` · `POST /caminhoes` · `GET /caminhoes/{id}` · `PATCH /caminhoes/{id}` · `POST /caminhoes/{id}/desativar` · `POST /caminhoes/{id}/reativar` · `GET /caminhoes/{id}/registros-km`

### Usuários e aparelhos
`GET /usuarios?situacao=AGUARDANDO|ATIVO|INATIVO` · `POST /usuarios/{id}/aprovar` · `POST /usuarios/{id}/desativar` · `POST /usuarios/{id}/promover` `{senhaConfirmacao}` · `POST /usuarios/{id}/codigo-redefinicao` → `{codigo, expiraEm}` · `GET /usuarios/{id}/dispositivos` · `POST /dispositivos/{id}/revogar` · `POST /eu/codigos-emergencia` (gera uma lista nova)

### Viagens
| Rota | Observação |
|---|---|
| `GET /viagens?de&ate&status&motoristaId&caminhaoId` | Lista resumida |
| `POST /viagens` | `id` opcional (gerado no aparelho, se vier) → 201 `{viagem, avisos}` |
| `GET /viagens/{id}` | `ViagemGestorDto` completo (§5.1) |
| `PATCH /viagens/{id}` | `{versao, dados?: {cliente, origem, destino, carga, pesoKg, observacoes}, valorFrete?, motoristaId?, caminhaoId?, dataSaida?, dataChegada?, justificativa?}`. Grupo ausente não muda. Versão antiga → 409 `VERSAO_DESATUALIZADA`; frete abaixo do recebido → 422 `FRETE_ABAIXO_DO_RECEBIDO` |
| `POST /viagens/{id}/cancelar` | `{motivo}`. Viagem concluída não pode ser cancelada (D-023): 422 `TRANSICAO_INVALIDA` |
| `POST /viagens/{id}/iniciar`, `/finalizar` | Em nome do motorista: `{km, data, justificativa, ocorridoEm?, observacao?}` (D-011; `observacao` só na finalização, até 1.000 caracteres, Fase 10). Caminhão ou motorista já em viagem → 409 `CAMINHAO_EM_USO` / `MOTORISTA_EM_VIAGEM` |
| `POST /viagens/{id}/corrigir-km` | `{kmInicial?, kmFinal?, justificativa}` |
| `GET /viagens/{id}/historico` | Todos os eventos |
| `GET /viagens/{id}/despesas`, `POST /viagens/{id}/despesas` | |
| `GET /viagens/{id}/recebimentos`, `POST /viagens/{id}/recebimentos` | |

### Despesas e recebimentos
`PATCH /despesas/{id}` · `POST /despesas/{id}/cancelar` `{motivo}` · `POST /recebimentos/{id}/estornar` `{motivo}`

### Quilometragem, conflitos, pendências e auditoria
`GET /alertas-km` · `POST /registros-km/{id}/aceitar` `{justificativa}` · `GET /auditoria?entidade&entidadeId&usuarioId&de&ate` (online, D-008)

**Conflitos e Pendências da frota (implementados na Fase 6, etapa 1; só online, decisão B):**
- `GET /atencao` → `{conflitos, pendencias}`: números para o menu "Decisões".
- `GET /conflitos` → conflitos abertos: `{id, entidade (VIAGEM|DESPESA), entidadeId, viagemId, viagem ("Origem → Destino"), campo, base, servidor (valor quando surgiu), atual (lido agora), proposto, propostoPor, criadoEm, servidorAlteradoPor, servidorAlteradoEm, contexto}`. Valores em texto no formato da API, ou `null`.
- `POST /conflitos/{id}/resolver` `{resolucao: MANTER_SERVIDOR|APLICAR_PROPOSTO|VALOR_MANUAL, valor?, atualVisto, justificativa}`. Aplica pelo mesmo caso de uso da tela (as regras valem: frete abaixo do recebido → 422). `atualVisto` diferente do valor atual → 409 `VALOR_MUDOU`; já resolvido → 409 `CONFLITO_JA_RESOLVIDO`. Gera auditoria `CONFLITO/RESOLUCAO`.
- `GET /pendencias-da-frota` → recusas de motoristas ainda não tratadas: `{id, motorista, tipo, entidade, entidadeId, viagemId, viagem, codigo, mensagem, dados, criadoEmDispositivo, processadoEm, podeLancar}`.
- `POST /pendencias-da-frota/{id}/lancar-como-administrativa` `{justificativa}` → `{despesaId}` (só `REGISTRAR_DESPESA`, senão 422 `NAO_E_DESPESA`; mesmo ID da despesa do aparelho). `POST /pendencias-da-frota/{id}/arquivar` `{justificativa}`. Tratada duas vezes → 409 `PENDENCIA_JA_TRATADA`.

**Anexos (etapa 10.8, D-057; o aplicativo envia pela fila do aparelho desde a 10.8b, D-058):**
- `GET /api/anexos?viagemId=` → `{ativo, anexos: [{id, alvo: DESPESA|RECEBIMENTO, alvoId, tipo, tamanhoBytes, nomeOriginal, enviadoEm, enviadoPorVoce}]}`. `ativo: false` quando o Drive não foi configurado. O motorista recebe só os anexos de despesas das viagens dele (viagem de outro: 404).
- `POST /api/anexos` (multipart): `id` (UUID gerado no aparelho), `alvo`, `alvoId` e `arquivo` → 201 com o anexo. Reenvio com o mesmo `id` e o mesmo conteúdo devolve o mesmo anexo; com outro conteúdo, 409 `ID_JA_USADO`.
  - O motorista anexa só nas despesas que ele lançou. Lançamento cancelado ou de outra pessoa: 422 `ANEXO_NAO_PERMITIDO`.
  - Tipo pelo conteúdo: 400 `TIPO_NAO_ACEITO`. Mais de 5 MB: 413 ou 400 `ARQUIVO_GRANDE`. Mais de 10 por lançamento: 422 `LIMITE_DE_ANEXOS`.
  - Drive desligado: 422 `ANEXOS_DESLIGADOS`. Drive fora do ar: 503 `ARMAZENAMENTO_INDISPONIVEL`, e nada é gravado.
- `GET /api/anexos/{id}/arquivo` → o arquivo, com `nosniff`, `sandbox` e `Cache-Control: private, no-store`. Quem não pode ver (inclusive o motorista, para anexo de recebimento) ou anexo removido: 404.
- `POST /api/anexos/{id}/remover` `{motivo}` (de 5 a 500 caracteres) → 204. Pode remover o gestor ou quem enviou. O anexo some das listas; o arquivo continua no Drive, e a remoção fica na auditoria.

**Notificações (etapa 10.7, D-056; qualquer pessoa logada, cada uma só a própria inscrição):**
- `GET /api/notificacoes/chave` → `{chavePublica}` (VAPID, base64 de URL), ou `null` quando o envio está desligado no servidor.
- `GET /api/notificacoes/inscricao?endpoint=` → `{ativo}`: este aparelho está ativo para quem pergunta.
- `POST /api/notificacoes/inscricao` com o `PushSubscription.toJSON()` do navegador (`{endpoint, keys: {p256dh, auth}}`) → 204. Endereço fora dos serviços de push conhecidos ou chave inválida → 400 `INSCRICAO_INVALIDA`; envio desligado → 422 `NOTIFICACOES_DESLIGADAS`. Se o aparelho já era de outra pessoa, a inscrição passa para quem ativou.
- `POST /api/notificacoes/inscricao/cancelar` `{endpoint}` → 204 (só desativa a inscrição de quem pede).
- Mensagem entregue ao aparelho (cifrada, aes128gcm): `{titulo, corpo, url, tag}`. Sem valores.

**Painel (Fase 7, D-038; só online):**
- `GET /painel?de=AAAA-MM-DD&ate=AAAA-MM-DD[&caminhaoId=][&motoristaId=]` → `{de, ate, resultado, caixa, aReceberGeral, emAndamento, planejadas, mensal[], porCategoria[], porCaminhao[], porMotorista[], viagens[]}`.
  - `resultado` = `{viagens, frete, despesas, lucro, margemPercentual, km, fretePorKm, custoPorKm, consumoKmPorLitro}`: só viagens **concluídas**, pela data da **chegada**, ou pelo dia da finalização (Brasília, relógio do servidor) quando a chegada informada é posterior a ele (D-054). É essa a data que `viagens[].dataChegada` traz; despesas não canceladas da viagem, de qualquer data.
  - `caixa` = `{recebimentos, despesasPagas, saldo}`: pela data de cada lançamento, no período, de qualquer viagem.
  - `aReceberGeral`: posição de hoje (frete − recebido das viagens não canceladas), sem período.
  - `emAndamento`/`planejadas` = `{viagens, frete}`, sem período.
  - `mensal[]` = `{mes: "AAAA-MM", frete, despesas, lucro}`, um por mês do período, inclusive vazio.
  - `porCategoria[]` = `{categoria, total}`; `porCaminhao[]`/`porMotorista[]` = `{id, nome, detalhe (modelo), resultado}`, maior lucro primeiro.
  - `viagens[]` = `{id, dataChegada, origem, destino, placa, motorista, frete, despesas, lucro, recebido, km}`, mais recente primeiro.
  - Dinheiro em texto decimal; indicador sem base para o cálculo → `null`. Arredondamento meio-para-cima, 2 casas.
  - Erros 400: `PERIODO_OBRIGATORIO`, `PERIODO_INVERTIDO`, `PERIODO_LONGO` (mais de 60 meses). Motorista → 403.
- `GET /viagens/{id}/planilha` (etapa 10.6, D-055) → `.xlsx` de UMA viagem, com as abas Viagem (dados e resultado), Despesas e Recebimentos. Despesas canceladas e recebimentos estornados aparecem marcados, fora dos totais. 404 se a viagem não existe; 403 para o motorista.
- `GET /painel/planilha` (mesmos parâmetros) → arquivo `.xlsx` com as abas Resumo, Mensal, Despesas por categoria, Por caminhão, Por motorista e Viagens. Dinheiro como número com formato de moeda.

**Backup (Fase 8, D-041; só online):**
- `GET /backup` → `{situacao (OK|NUNCA|FALHOU|ATRASADO), ultimoSucessoEm, ultimaExecucao {em, sucesso, etapa}, ultimoTesteRestauracao {em, sucesso, etapa}}`. `ATRASADO` = último sucesso há mais de 36 h; a falha mais recente tem prioridade. A mensagem técnica do erro **não** sai na API (fica no log do Actions). Motorista → 403.
- `GET /espaco` (Fase 9) → `{situacao (OK|ATENCAO|CRITICO), usadoBytes, limiteBytes, percentual}`. `usadoBytes` = `pg_database_size` do banco atual; `limiteBytes` vem de `BANCO_LIMITE_MB` (padrão 1024). `ATENCAO` a partir de 70%, `CRITICO` a partir de 90%. Motorista → 403.

---

## 4. Rotas do motorista (`/api/motorista/**`, papel MOTORISTA)

Todas as consultas são filtradas pelo motorista logado. Um ID de outro motorista responde **404**.

| Rota | Observação |
|---|---|
| `GET /viagens?situacao=ATUAIS\|HISTORICO` | Só as próprias |
| `GET /viagens/{id}` | `ViagemMotoristaDto` (§5.2) |
| `POST /viagens/{id}/iniciar` | `{kmInicial, dataSaida, ocorridoEm?}` → 200 `{viagem, avisos}` (ex.: `KM_DIVERGENTE`) |
| `POST /viagens/{id}/finalizar` | `{kmFinal, dataChegada, ocorridoEm?, observacao?}` → 200 `{viagem, avisos}`. `observacao` (Fase 10): até 1.000 caracteres, senão 400 `TEXTO_LONGO` |
| `GET /viagens/{id}/despesas` | Todas as despesas da viagem dele, inclusive as do gestor e as canceladas (D-051), com `lancadaPorVoce` |
| `POST /viagens/{id}/despesas` | Só com a viagem `EM_ANDAMENTO` |
| `PATCH /despesas/{id}`, `POST /despesas/{id}/cancelar` | Só as próprias, com a viagem em andamento |
| `GET /viagens/{id}/historico` | Só eventos operacionais, no formato `{id, evento, ocorridoEm}` (sem `detalhes` nem autor) |

---

## 5. DTOs por papel (§6, cenário G)

### 5.1 `ViagemGestorDto`
```json
{
  "id": "…", "versao": 7, "status": "CONCLUIDA",
  "motorista": { "id": "…", "nome": "João" },
  "caminhao": { "id": "…", "placa": "ABC1D23", "modelo": "Scania R450", "ultimaKm": 100000 },
  "cliente": "Cooperativa X", "origem": "Rio Verde/GO", "destino": "Santos/SP",
  "carga": "Soja", "pesoKg": "25000.00",
  "kmInicial": 81000, "kmFinal": 82250,
  "dataSaida": "2026-12-10", "dataChegada": "2026-12-12",
  "valorFrete": "10000.00",
  "totalDespesas": "3600.00", "totalRecebido": "6000.00",
  "observacoes": null, "motivoCancelamento": null,
  "iniciadoPor": "…", "finalizadoPor": "…", "alertas": [],
  "observacoesFinalizacao": "Descarga atrasou 2 h.",
  // Fase 10 (V8, D-050): coleta e entrega detalhadas (opcionais; origem e destino continuam "Cidade/UF")
  "coletaLocal": "Armazém Comigo", "coletaEndereco": "Rod. BR-060, km 388", "coletaInfo": "Portão 3",
  "entregaLocal": "Terminal XYZ", "entregaEndereco": "Av. Portuária, 1000", "entregaInfo": null,
  "dataPrevistaEntrega": "2026-12-20",
  // Só o gestor. Informativos: não entram no lucro nem no "a receber"
  "valorCarga": "350000.00", "outrosValores": "1200.50", "outrosValoresDescricao": "Seguro da carga"
}
```
Os indicadores (lucro, margem, por KM) **não vêm** no DTO: são calculados no aparelho a partir destes campos (D-013).

### 5.2 `ViagemMotoristaDto`: lista **exata** de chaves permitidas
```json
{
  "id": "…", "versao": 7, "status": "EM_ANDAMENTO",
  "caminhao": { "placa": "ABC1D23", "modelo": "Scania R450", "ultimaKm": 100000 },  // ultimaKm: último KM conhecido, só referência ao digitar
  "cliente": "Cooperativa X", "origem": "Rio Verde/GO", "destino": "Santos/SP",
  "carga": "Soja", "pesoKg": "25000.00",
  "kmInicial": 81000, "kmFinal": null,
  "dataSaida": "2026-12-10", "dataChegada": null,
  "observacoes": null,
  "observacoesFinalizacao": null,  // Fase 10 (D-048): o que quem finalizou escreveu; não é dado financeiro
  "coletaLocal": "…", "coletaEndereco": "…", "coletaInfo": "…",   // Fase 10 (D-050): ele precisa chegar ao lugar
  "entregaLocal": "…", "entregaEndereco": "…", "entregaInfo": "…",
  "dataPrevistaEntrega": "2026-12-20",
  "encerradaEm": null   // desde 09/12/2026: momento (servidor) em que foi finalizada ou cancelada; ordena as "Anteriores"
}
```

O teste de contrato (TESTES.md §3) compara as chaves **recursivamente** com esta lista. A resposta do motorista **nunca** pode conter: `valorFrete`, `totalRecebido`, `recebimentos`, `lucro`, `margem`, `aReceber`, `saldo`, `totalDespesas` (desde a D-051 o aparelho do motorista soma a própria lista; o campo continua fora do DTO), `motivoCancelamento`, `iniciadoPor`/`finalizadoPor` (campos administrativos) e `valorCarga`, `outrosValores`, `outrosValoresDescricao` (Fase 10). A criação (`POST`) e a edição (`PATCH`, grupo `dados`) do gestor aceitam os mesmos 10 campos novos, todos opcionais; valores negativos dão `VALOR_INVALIDO`.

**Pontos de decisão nesta lista, para a sua revisão:**
- O **cliente** e o **peso** ficam visíveis ao motorista porque são operacionais: ele precisa saber o que leva e para quem. O §9.4 dá esses campos ao gestor como **dono da edição**, não como segredo.
- Numa viagem cancelada, o motorista vê `status: "CANCELADA"`, mas **não** o motivo, que é administrativo.

### 5.3 `DespesaDto` (os dois papéis veem o mesmo formato)
`{id, versao, viagemId, categoria, valor, litros, data, descricao, ocorridoEm, cancelada, motivoCancelamento, responsavelId}`. Desde a Fase 10 (D-051), o motorista recebe **todas as despesas das viagens dele**, inclusive as do gestor e as canceladas, com o campo extra `lancadaPorVoce` (`true` nas que ele lançou; o gestor não recebe esse campo). Ele continua alterando só as que lançou: nas outras, 422 `DESPESA_DE_OUTRA_PESSOA`; despesa de viagem de outro motorista continua 404 (SINCRONIZACAO.md §4.3). `responsavelId` (desde a V7) só existe em multa: o gestor o envia ao lançar ou corrigir (em outra categoria, ele é descartado; usuário inexistente dá 400 `RESPONSAVEL_INVALIDO`); se o motorista o enviar, 422 `RESPONSAVEL_SO_GESTOR`. Para o motorista, o campo vem nulo, a não ser quando o responsável é ele mesmo. `litros` é texto com até 3 casas (`"480.5"`). Lançar responde `{despesa, avisos}` (ex.: `DATA_FORA_DO_PERIODO`).

### 5.4 `RecebimentoDto` (só gestor)
`{id, versao, viagemId, valor, data, forma, descricao, estornado, motivoEstorno, criadoEm}`. Recebido acima do frete → 422 `RECEBIDO_ACIMA_DO_FRETE`; viagem cancelada → 422 `VIAGEM_CANCELADA` (estorno continua permitido).

---

## 6. Sincronização (`/api/sync`, os dois papéis)

| Rota | Contrato |
|---|---|
| `POST /api/sync/push` | Lote de operações → resultado por operação (SINCRONIZACAO.md §3) |
| `GET /api/sync/pull?cursor=` | Alterações desde o cursor, filtradas pelo papel (SINCRONIZACAO.md §4) |

**Situação (Fase 5):** implementado para o motorista. Detalhes do que foi definido na implementação: SINCRONIZACAO.md §12.

- `POST /api/sync/push` com `{"operacoes": [ … ]}` (até 100; mais que isso → 400 `LOTE_GRANDE`). Resposta 200 `{"resultados": [{"id", "situacao", "repetida"?, "avisos"?, "codigo"?, "mensagem"?, "sugestao"?, "conflitos"?, "aplicados"?}]}`, na ordem do lote. Recusas de regra **não** viram erro HTTP: vêm como `REJEITADA` dentro do 200. Um erro inesperado devolve 500 e o aparelho reenvia o lote inteiro (as já gravadas voltam como `repetida`).
- Códigos próprios do push: `IDENTIDADE_INVALIDA`, `CONTEUDO_DIVERGENTE`, `DEPENDENCIA_PENDENTE` (com `ADIADA`), `TIPO_NAO_SUPORTADO`, `FORMATO_NAO_SUPORTADO`, `OPERACAO_INVALIDA`; os demais são os mesmos das rotas online (`VIAGEM_CANCELADA`, `NAO_ENCONTRADO`…).
- `GET /api/sync/pull` sem cursor = primeira carga. Resposta `{"cursor", "temMais", "usuarioId", "alteracoes": [{"entidade": "VIAGEM|DESPESA|HISTORICO_VIAGEM|USUARIO", "id", "tipo": "ATUALIZADA|REMOVIDA", "dados"?}]}`. 410 com `EPOCA_ALTERADA` ou `CURSOR_INVALIDO` (nova categoria `EXPIRADO` de erro). Desde a Fase 6 (etapa 2) o gestor também sincroniza: recebe a frota inteira (`USUARIO`, `CAMINHAO`, `VIAGEM`, `DESPESA`, `RECEBIMENTO`, `HISTORICO_VIAGEM`), e cada item tem **exatamente** o formato da rota online correspondente (`GET /api/gestor/viagens/{id}`, as listas de despesas, recebimentos, caminhões e usuários, e o histórico com `viagemId`). Teste de contrato: `GestorOfflineIntegracaoTest`.
- **Fase 6, etapa 1:** a situação `CONFLITO` passou a existir (código `CONFLITO`, com `conflitos` = IDs abertos e `aplicados` = campos aplicados mesmo assim). Viram conflito: `CORRIGIR_DESPESA` com um terceiro valor no campo (antes `DESPESA_ALTERADA`), início/fim de viagem já feitos com outros KM ou data (antes `VIAGEM_JA_INICIADA`/`VIAGEM_JA_FINALIZADA`) e a nova operação `ALTERAR_VIAGEM` (gestor) `{"campos": {"valorFrete": {"base", "novo"}, …}, "justificativa"?}`, com os campos `cliente, origem, destino, carga, pesoKg, observacoes, valorFrete, motoristaId, caminhaoId, dataSaida, dataChegada, kmInicial, kmFinal` (KM exige justificativa).
- **Fase 6, etapa 2 (gestor offline):** novas operações, todas do gestor (o caso de uso confere o papel; motorista recebe `PERMISSAO_NEGADA`):
  - `CRIAR_VIAGEM` (`VIAGEM`, ID gerado no aparelho) `{motoristaId, caminhaoId, cliente, origem, destino, carga?, pesoKg?, observacoes?, valorFrete}`;
  - `CANCELAR_VIAGEM` (`VIAGEM`) `{motivo}`;
  - `ACEITAR_DIVERGENCIA_KM` (`REGISTRO_KM`, ID do alerta) `{justificativa}`;
  - `REGISTRAR_RECEBIMENTO` (`RECEBIMENTO`) `{viagemId, valor, data, forma, descricao?}`;
  - `ESTORNAR_RECEBIMENTO` (`RECEBIMENTO`) `{motivo}`;
  - `CRIAR_CAMINHAO` (`CAMINHAO`) `{placa, modelo, ano, capacidadeKg, kmAtual?}`;
  - `ALTERAR_CAMINHAO` (`CAMINHAO`) `{campos: {placa|modelo|ano|capacidadeKg: {base, novo}}}`. Caminhão não tem tela de conflitos: o mesmo campo mudado em outro aparelho é **recusado** com `CAMINHAO_ALTERADO`;
  - `DESATIVAR_CAMINHAO` e `REATIVAR_CAMINHAO` (`CAMINHAO`) `{}`.
  - `INICIAR_VIAGEM`/`FINALIZAR_VIAGEM` e `REGISTRAR_DESPESA` aceitam `justificativa` (obrigatória para o gestor, como na tela online).
  - Continuam **só online** (decisão A): aprovar/desativar usuário, revogar aparelho, promover a gestor, auditoria e resolver conflitos e pendências (decisão B).
