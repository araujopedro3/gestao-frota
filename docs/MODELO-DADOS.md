# Modelo de dados

> Especificação da Fase 2. Situação: **planejado**. As migrações Flyway reais serão escritas a partir deste documento nas fases 3 a 6, uma tabela por vez e cada uma com seus testes. Fonte: [PROMPT-MASTER.md](PROMPT-MASTER.md) §7, regras em [REGRAS-NEGOCIO.md](REGRAS-NEGOCIO.md).

## 1. Convenções

| Convenção | Valor | Por quê |
|---|---|---|
| Identificador | `id UUID` gerado pelo **aparelho** quando o registro nasce offline (`crypto.randomUUID()`), ou pelo servidor no caso contrário | O registro já tem identidade antes de chegar ao servidor: uma despesa criada offline e a operação que a cria apontam para o mesmo ID |
| Dinheiro | `NUMERIC(15,2)`; `BigDecimal` no Java; **texto decimal** no JSON (`"1234.56"`) | §3. O `number` do JavaScript perderia centavos em somas grandes |
| Quilometragem | `INTEGER` (km inteiros do hodômetro) | Até 2,1 bilhões de km, sem casas decimais |
| Peso | `NUMERIC(12,2)` em kg | |
| Litros | `NUMERIC(10,3)` | |
| Datas de negócio | `DATE` (`data_saida`, `data_chegada`, `data` da despesa e do recebimento), informadas pelo usuário, no calendário de São Paulo | É "o dia em que aconteceu", e não um instante |
| Instantes informados pelo aparelho | `TIMESTAMPTZ` com sufixo `_dispositivo` (ex.: `ocorrido_em`) | O relógio do celular pode estar errado; serve só como informação |
| Auditoria e controle | `TIMESTAMPTZ` pelo **relógio do servidor** (`criado_em`, `atualizado_em`, `cancelado_em`, `processado_em`) | §7: "datas de auditoria utilizam o relógio do servidor" |
| Versão otimista | `versao BIGINT NOT NULL DEFAULT 0` (`@Version`) | §7 |
| Enumerações | `VARCHAR` com `CHECK (... IN (...))` | Mais fácil de evoluir com Flyway do que o tipo `ENUM` do PostgreSQL |
| Exclusão | **Nenhuma exclusão física** em viagens, despesas, recebimentos, auditoria e histórico: um gatilho `BEFORE DELETE` gera erro | §8.1.11, §8.3, §8.4 |

**Datas de negócio × instantes de servidor, com um exemplo do projeto:** o motorista inicia a viagem offline no dia 10, às 22h. A `data_saida` é **10/12** (o que ele informou). O servidor só recebe a operação no dia 11, às 7h, e grava `iniciado_em = 11/12 07:00` (quando o sistema soube). E `iniciado_em_dispositivo = 10/12 22:00` (o que o celular disse). Os relatórios usam a `data_saida`; a auditoria usa o `iniciado_em`.

---

## 2. Tabelas

### 2.1 `sistema` (linha única)
| Coluna | Tipo | Regra |
|---|---|---|
| id | SMALLINT PK | `CHECK (id = 1)` |
| gestor_inicial_id | UUID NULL | Preenchido de forma atômica pelo primeiro cadastro (U2) |
| inicializado_em | TIMESTAMPTZ NULL | |
| epoca_sincronizacao | UUID NOT NULL | Muda quando o banco é restaurado de backup; invalida os cursores antigos (SINCRONIZACAO.md §4.4) |

### 2.2 `usuarios` (§7.1)
| Coluna | Tipo | Regra |
|---|---|---|
| id | UUID PK | |
| nome | VARCHAR(120) NOT NULL | |
| email | VARCHAR(254) NOT NULL | normalizado; **UNIQUE** |
| senha_hash | VARCHAR(100) NOT NULL | BCrypt (D-019) |
| telefone | VARCHAR(20) NULL | |
| papel | VARCHAR(10) NOT NULL | `GESTOR`, `MOTORISTA` |
| ativo | BOOLEAN NOT NULL DEFAULT false | |
| aprovado_em / aprovado_por | TIMESTAMPTZ / UUID NULL | |
| desativado_em / desativado_por | TIMESTAMPTZ / UUID NULL | |
| senha_alterada_em | TIMESTAMPTZ NOT NULL | Revoga as sessões criadas antes da troca de senha |
| versao, criado_em, atualizado_em | | |
| criado_por, atualizado_por | UUID NULL | `criado_por` fica nulo no autocadastro |

### 2.3 `sessoes` (D-006)
| Coluna | Tipo | Regra |
|---|---|---|
| id | UUID PK | |
| usuario_id | UUID FK | |
| dispositivo_id | UUID FK | Uma sessão ativa por aparelho e usuário |
| token_acesso_hash | BYTEA UNIQUE | SHA-256 do token; o token em si nunca é gravado |
| acesso_expira_em | TIMESTAMPTZ | 30 min |
| token_renovacao_hash | BYTEA UNIQUE | |
| renovacao_anterior_hash | BYTEA NULL | Para detectar o **reuso** de um token de renovação já trocado |
| renovacao_expira_em | TIMESTAMPTZ | 30 dias a partir da última renovação |
| criada_em, ultimo_uso_em | TIMESTAMPTZ | |
| revogada_em, motivo_revogacao | NULL | `LOGOUT`, `REUSO_DETECTADO`, `USUARIO_DESATIVADO`, `DISPOSITIVO_REVOGADO`, `SENHA_ALTERADA` |

**Por que guardar o hash, e não o token:** se o banco vazar (por exemplo, num backup), o atacante não consegue se passar pelos usuários. É o mesmo princípio da senha, mas com SHA-256: o token já é aleatório e longo, então dispensa o BCrypt.

### 2.4 `tentativas_login` (D-020)
`id`, `tipo` (`LOGIN`, `REDEFINICAO`, `CADASTRO`), `email` (normalizado; nulo no cadastro), `ip_prefixo` (IPv4 completo ou IPv6 /64), `sucesso`, `ocorrido_em`. Índices em `(email, ocorrido_em)` e `(ip_prefixo, ocorrido_em)`. Registros com mais de 24 h são apagados (não é dado de negócio).

### 2.5 `codigos_redefinicao` (D-007)
`id`, `usuario_id`, `codigo_hash`, `tipo` (`REDEFINICAO` gerado por um gestor, `EMERGENCIA` do gestor), `expira_em` (nulo nos de emergência), `usado_em`, `invalidado_em` (quando um código novo substitui o anterior), `criado_por`, `criado_em`.

### 2.6 `dispositivos` (§7.6)
| Coluna | Tipo | Regra |
|---|---|---|
| id | UUID PK | |
| usuario_id | UUID FK | |
| identificador_dispositivo | UUID NOT NULL | **Gerado pelo aplicativo** na instalação. Não é IMEI nem número de série (§7.6: "sem identificadores sensíveis") |
| nome | VARCHAR(60) | Ex.: "Android (Chrome)", derivado do navegador e editável |
| plataforma | VARCHAR(10) | `ANDROID`, `IOS`, `DESKTOP`, `OUTRA` |
| ultima_sincronizacao | TIMESTAMPTZ NULL | |
| ativo | BOOLEAN | `false` = revogado pelo gestor |
| revogado_em, revogado_por | NULL | |
| criado_em | TIMESTAMPTZ | |
| | | **UNIQUE (usuario_id, identificador_dispositivo)**: no mesmo celular, dois usuários têm registros diferentes (cenário I) |

### 2.7 `caminhoes` (§7.2)
`id`, `placa VARCHAR(7) UNIQUE` (C1), `modelo VARCHAR(60)`, `ano SMALLINT`, `capacidade_kg NUMERIC(12,2) CHECK (> 0)`, `ativo`, `ultima_km_conhecida INTEGER NULL CHECK (>= 0)`, `versao`, `criado_em`, `atualizado_em`, `criado_por`, `atualizado_por`.

### 2.8 `viagens` (§7.3)
| Coluna | Tipo | Regra |
|---|---|---|
| id | UUID PK | |
| motorista_id | UUID FK usuarios | |
| caminhao_id | UUID FK caminhoes | |
| cliente, origem, destino | VARCHAR(120) NOT NULL | |
| carga | VARCHAR(120) NULL | |
| peso_kg | NUMERIC(12,2) NULL | `> 0` quando informado |
| valor_frete | NUMERIC(15,2) NOT NULL | `>= 0` |
| km_inicial, km_final | INTEGER NULL | `km_final >= km_inicial` (V1) |
| data_saida, data_chegada | DATE NULL | `data_chegada >= data_saida` (V2) |
| iniciado_em, finalizado_em | TIMESTAMPTZ NULL | servidor |
| iniciado_em_dispositivo, finalizado_em_dispositivo | TIMESTAMPTZ NULL | aparelho |
| iniciado_por, finalizado_por | UUID NULL | Diferente do motorista quando o gestor opera em nome dele (D-011) |
| status | VARCHAR(12) | `PLANEJADA`, `EM_ANDAMENTO`, `CONCLUIDA`, `CANCELADA` |
| observacoes | VARCHAR(1000) NULL | Do gestor (criação e edição; campo com conflito na sincronização) |
| observacoes_finalizacao | VARCHAR(1000) NULL | **V6, Fase 10 (D-048).** Escrita por quem finaliza; não é editada depois |
| coleta_local, entrega_local | VARCHAR(120) NULL | **V8, Fase 10 (D-050).** Empresa ou local. Origem e destino continuam "Cidade/UF" |
| coleta_endereco, entrega_endereco | VARCHAR(200) NULL | V8 |
| coleta_info, entrega_info | VARCHAR(500) NULL | V8. Informações adicionais |
| data_prevista_entrega | DATE NULL | V8 |
| valor_carga, outros_valores | NUMERIC(15,2) NULL, `CHECK (>= 0)` | V8. **Só o gestor**; informativos (fora do lucro e do "a receber") |
| outros_valores_descricao | VARCHAR(500) NULL | V8. Só o gestor |
| motivo_cancelamento, cancelado_por, cancelado_em | NULL | |
| versao, criado_em, atualizado_em, criado_por, atualizado_por | | |

`CHECK` por estado (V13): `EM_ANDAMENTO` ⇒ `km_inicial` e `data_saida` preenchidos; `CONCLUIDA` ⇒ também `km_final` e `data_chegada`; `CANCELADA` ⇒ motivo, responsável e data do cancelamento.

### 2.9 `registros_km` (§8.2)
`id`, `caminhao_id`, `viagem_id NULL`, `tipo` (`INICIAL`, `FINAL`, `CORRECAO`), `km`, `km_esperado NULL`, `divergencia INTEGER NULL` (km − esperado), `situacao_alerta` (`SEM_ALERTA`, `ABERTO`, `ACEITO`, `CORRIGIDO`), `justificativa NULL`, `registrado_por`, `dispositivo_id NULL`, `registrado_em`, `resolvido_por NULL`, `resolvido_em NULL` (quem aceitou ou corrigiu o alerta, e quando; acrescentados na implementação, Fase 4).

### 2.10 `despesas` (§7.4)
`id`, `viagem_id FK`, `categoria` (DS2), `valor NUMERIC(15,2) CHECK (> 0)`, `litros NUMERIC(10,3) NULL` (DS3: `CHECK (litros IS NULL OR (categoria = 'COMBUSTIVEL' AND litros > 0))`), `data DATE`, `descricao VARCHAR(500) NULL`, `responsavel_id UUID NULL FK usuarios` (V7; `CHECK (responsavel_id IS NULL OR categoria = 'MULTA')`), `ocorrido_em` (aparelho), `criado_em`, `criado_por`, `atualizado_em`, `atualizado_por`, `cancelado_em`, `cancelado_por`, `motivo_cancelamento`, `versao`.

### 2.11 `recebimentos` (§7.5)
`id`, `viagem_id FK`, `valor NUMERIC(15,2) CHECK (> 0)`, `data DATE`, `forma` (R2), `descricao NULL`, `criado_em`, `criado_por`, `atualizado_em`, `atualizado_por`, `cancelado_em`, `cancelado_por`, `motivo_estorno`, `versao`.

### 2.12 `historico_viagens` (§7.9)
`id`, `viagem_id`, `evento` (`CRIADA`, `INICIADA`, `FINALIZADA`, `CANCELADA`, `MOTORISTA_ALTERADO`, `CAMINHAO_ALTERADO`, `KM_CORRIGIDO`, `FRETE_ALTERADO`, `DADOS_ALTERADOS`, `AVISO`), `detalhes JSONB`, `visivel_motorista BOOLEAN`, `usuario_id`, `dispositivo_id NULL`, `ocorrido_em` (servidor).

`visivel_motorista` é calculado **no servidor** na gravação. `FRETE_ALTERADO`, por exemplo, nasce com `false`, e o pull do motorista filtra por essa coluna. É mais um lugar em que a separação acontece no servidor (§6).

### 2.13 `auditoria` (§7.8)
`id`, `usuario_id`, `dispositivo_id NULL`, `entidade`, `entidade_id`, `operacao`, `valores_anteriores JSONB NULL`, `valores_posteriores JSONB NULL`, `justificativa NULL`, `data_servidor`. **Somente inserção:** gatilho contra `UPDATE` e `DELETE`.

### 2.14 `alteracoes` (§7.11, controle de alterações para o pull)
| Coluna | Tipo | Regra |
|---|---|---|
| seq | BIGINT PK | Gerado sob `pg_advisory_xact_lock` (D-014) |
| entidade | VARCHAR(20) | `VIAGEM`, `DESPESA`, `RECEBIMENTO`, `CAMINHAO`, `USUARIO`, `HISTORICO_VIAGEM`, `CONFLITO`, `PENDENCIA` (recusa de operação, para a lista "pendências da frota" do gestor) |
| entidade_id | UUID | |
| motorista_id | UUID NULL | De quem é o dado, para filtrar o pull do motorista |
| motorista_anterior_id | UUID NULL | Preenchido quando a viagem troca de motorista; o anterior recebe uma **remoção** |
| registrado_em | TIMESTAMPTZ | |

Índices: `(seq)` e `(motorista_id, seq)`. A tabela guarda só "o que mudou"; o pull lê o **estado atual** da entidade. Retenção: 180 dias (SINCRONIZACAO.md §4.4).

### 2.15 `operacoes_processadas` (§7.7)
| Coluna | Tipo | Regra |
|---|---|---|
| id | UUID PK | |
| usuario_id, dispositivo_id | UUID FK | |
| operacao_id | UUID | **UNIQUE (usuario_id, operacao_id)** |
| tipo_operacao, entidade, entidade_id | | |
| hash_operacao | BYTEA | SHA-256 do conteúdo canônico (SINCRONIZACAO.md §3.3) |
| status_processamento | VARCHAR(10) | `ACEITA`, `REJEITADA`, `CONFLITO` |
| resultado | JSONB NULL | Resposta devolvida ao aparelho, repetida se a operação for reenviada |
| codigo_erro, mensagem_erro | NULL | |
| dados | JSONB NULL | Conteúdo da operação, guardado **só quando rejeitada**, para a lista de pendências do gestor |
| criado_em_dispositivo, processado_em | TIMESTAMPTZ | |
| tratada_em, tratada_por, tratamento, justificativa_tratamento | NULL | Como o gestor tratou a pendência: `LANCADA_COMO_ADMINISTRATIVA` ou `ARQUIVADA` (SINCRONIZACAO.md §7) |

Retenção: **sem apagar**. Se uma linha `ACEITA` fosse removida, um reenvio tardio da mesma operação seria processado de novo e **duplicaria** o efeito. Pela estimativa da §4, o volume é pequeno.

**Implementado na Fase 5** (`V3__sincronizacao.sql`), com estas definições:
- `dispositivo_id` é o `id` interno do aparelho da sessão (FK para `dispositivos`); na operação enviada pelo aparelho vai o identificador do aplicativo (D-026).
- `resultado` é `NOT NULL` (toda linha guarda a resposta devolvida). `CHECK`: `hash_operacao` com 32 bytes; `dados` só quando a operação **não** foi aceita.
- Gatilho `proibir_alteracao()` em `UPDATE` e `DELETE` na Fase 5. **Fase 6 (`V4`):** as colunas `tratada_*` existem (com `CHECK`: todas preenchidas ou nenhuma, e só em `REJEITADA`), e o gatilho de `UPDATE` passou a liberar só elas, uma vez. `DELETE` continua proibido.

### 2.16 `conflitos` (§9.5)
`id`, `entidade`, `entidade_id`, `campo`, `valor_base JSONB`, `valor_servidor JSONB`, `valor_proposto JSONB`, `operacao_id`, `proposto_por`, `dispositivo_id`, `servidor_alterado_por`, `situacao` (`ABERTO`, `RESOLVIDO`), `resolucao` (`MANTER_SERVIDOR`, `APLICAR_PROPOSTO`, `VALOR_MANUAL`), `valor_final JSONB`, `resolvido_por`, `resolvido_em`, `justificativa`, `criado_em`.

**Implementado na Fase 6** (`V4__conflitos_e_pendencias.sql`), com `viagem_id` (a viagem do conflito, para a tela) e `servidor_alterado_em`. Valores em JSONB guardam texto no formato da API. `CHECK` de resolução completa; gatilho permite só ABERTO → RESOLVIDO nas colunas da resolução; `DELETE` proibido.

### 2.17 `log_sincronizacao` (§7.10)
`id`, `usuario_id`, `dispositivo_id`, `tipo` (`PUSH`, `PULL`), `inicio`, `fim`, `resultado` (`OK`, `PARCIAL`, `ERRO`), `enviados`, `aceitos`, `rejeitados`, `conflitos`, `mensagens JSONB`. Retenção: 90 dias.

### 2.18 `backups` (Fase 8, D-041)
`id UUID DEFAULT gen_random_uuid()`, `tipo` (`BACKUP`, `TESTE_RESTAURACAO`), `sucesso`, `iniciado_em` (relógio do executor do Actions), `registrado_em DEFAULT now()` (relógio do banco: é o oficial), `arquivo`, `bytes`, `etapa` (obrigatória na falha), `mensagem` (até 500, sem segredos). Escrita só pela ferramenta de backup, com o papel `backup_frota` (`pg_read_all_data` + `INSERT` só aqui). Não entra na sincronização. Implementada em `V5__backups.sql`.

---

## 3. Índices para as consultas frequentes (§7)

| Consulta | Índice |
|---|---|
| Viagens do motorista, por período | `viagens (motorista_id, data_saida)` |
| Viagens do caminhão, por período | `viagens (caminhao_id, data_saida)` |
| Painel por período | `viagens (data_saida) WHERE status IN ('EM_ANDAMENTO','CONCLUIDA')` |
| Viagem em andamento única (V8, V9) | `UNIQUE viagens (caminhao_id) WHERE status = 'EM_ANDAMENTO'` e `UNIQUE viagens (motorista_id) WHERE status = 'EM_ANDAMENTO'` |
| Despesas e recebimentos da viagem | `despesas (viagem_id)`, `recebimentos (viagem_id)` |
| Histórico da viagem | `historico_viagens (viagem_id, ocorrido_em)` |
| Auditoria por registro e por usuário | `auditoria (entidade, entidade_id)`, `auditoria (usuario_id, data_servidor)` |
| Pull incremental | `alteracoes (seq)`, `alteracoes (motorista_id, seq)` |
| Sessão por token | `UNIQUE sessoes (token_acesso_hash)` e `UNIQUE sessoes (token_renovacao_hash)` |

---

## 4. Volume e o limite de 1 GB do Neon

Estimativa para uma frota de **10 caminhões e 200 viagens por mês**, com 15 despesas por viagem:

| Tabela | Linhas por ano | Tamanho aproximado com índices |
|---|---|---|
| viagens | 2.400 | ~2 MB |
| despesas | 36.000 | ~15 MB |
| operacoes_processadas | ~45.000 | ~20 MB |
| auditoria + histórico | ~60.000 | ~40 MB |
| alteracoes (180 dias) | ~50.000 | ~10 MB |

**Total: menos de 100 MB por ano.** O limite de 1 GB não é o gargalo; a cota de computação (100 CU-horas por mês) é. Essa conta é uma **estimativa**: o tamanho real será medido na Fase 7 com dados de carga, e um aviso de uso de armazenamento entra na Fase 9.
