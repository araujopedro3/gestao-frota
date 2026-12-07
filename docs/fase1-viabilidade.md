# Fase 1 — Relatório de viabilidade e análise do projeto anterior

**Situação: CONCLUÍDA, aguardando aprovação** (07/12/2026). Testes locais, no Neon e no Render executados (§2.5 a §2.8). Pendências de limpeza em §6.

---

## 1. Fatos verificados nas fontes oficiais (07/12/2026)

| Serviço | Limite (plano gratuito) | Fonte |
|---|---|---|
| Render | **0,1 CPU** e 512 MB de RAM | render.com/docs/free |
| Render | Suspende após 15 min sem tráfego; o aviso oficial é "cerca de 1 minuto" para acordar | idem |
| Render | 750 h de instância por mês por workspace; sem disco persistente; "pode reiniciar a qualquer momento" | idem |
| Render | Portas SMTP (25, 465, 587) bloqueadas para saída | idem |
| Neon | 1 GB por projeto; 100 CU-hora por projeto por mês; escala a zero após 5 min (**não desativável** no free) | neon.com/docs/introduction/plans (atualizada em 07/12/2026) |
| Neon | Ao esgotar as CU-horas, a computação é suspensa até o mês seguinte (erro SQLSTATE 53000, **inclusive para pg_dump**) | idem |
| Neon | Ao atingir 1 GB, as gravações falham; leitura e pg_dump continuam | idem |
| Spring Boot | O Spring Initializr só oferece 4.0.x, 4.1.x e 4.2.x. **A linha 3.x não aparece mais** | start.spring.io (metadados) |

> A tabela de datas de suporte do spring.io é carregada por JavaScript e não pôde ser lida. A ausência da 3.x no Initializr e a própria nota do projeto anterior ("3.5.16 é a última da linha 3.5, sem correções gratuitas") indicam que a **3.x está sem suporte gratuito**. Isso precisa de decisão na Fase 2.

---

## 2. POC executada (`poc/fase1-viabilidade/`)

A POC é descartável e tem as mesmas dependências pesadas do sistema real: Web, JPA/Hibernate, Flyway, Spring Security, Validation e driver PostgreSQL. Uma entidade com UUID, `NUMERIC(15,2)` e `@Version` faz o Hibernate inicializar de verdade.

Endpoints:
- `GET /health`: não toca no banco.
- `GET /health/db`: mede o tempo para obter a conexão e o tempo do `SELECT 1`.
- `GET /poc/memoria`: heap, memória fora do heap, threads e RSS.
- `POST /poc/registros`: grava via JPA, protegido por token.

Configurações principais:
- Pool Hikari com **máximo de 3 e `minimum-idle=0`**. Sem conexões ociosas, o Neon consegue dormir e economiza CU-horas.
- `connection-timeout` de 15 s.
- `initialization-fail-timeout=-1`, para o pool não exigir banco na subida.
- O Hibernate não consulta o banco na inicialização.

JVM: `MaxRAMPercentage=55`, SerialGC, `Xss512k`, `TieredStopAtLevel=1` e tetos de metaspace e de code cache.

### 2.1 Ambiente local que simula o Render
Docker com `--memory=512m --memory-swap=512m --cpus=0.1` (mesmos limites do Render free) e PostgreSQL 17 local. Máquina: Windows 11, Docker Desktop 29.9.2 com WSL2. Evidências brutas em `poc/fase1-viabilidade/resultados/`.

### 2.2 Inicialização (tempo da JVM até a aplicação ficar pronta)

| Variante | CPU | Inicialização | RSS na subida |
|---|---|---|---|
| Imagem simples | 0,1 | **119,9 s / 116,5 s** (2 execuções) | 178 MB |
| Imagem simples | 1,0 | 12,3 s / 8,5 s | 178–180 MB |
| Simples + inicialização preguiçosa | 0,1 | 91,9 s | 170 MB |
| **Com CDS** (Class Data Sharing) | 0,1 | **45,8 s** | 170 MB |
| CDS + inicialização preguiçosa | 0,1 | 46,3 s | 168 MB |

O que isso significa:
- Com 0,1 CPU, o Spring Boot puro leva cerca de 2 minutos para subir. Para o Render, isso é inaceitável.
- O **CDS** é um arquivo de classes pré-carregadas, gerado num "treino" durante o build da imagem. Ele reduziu a subida em cerca de 62%. Por isso passou a ser o `Dockerfile` padrão da POC.
- A inicialização preguiçosa não acrescenta ganho sobre o CDS e atrasaria erros de configuração para a primeira requisição. Recomendação: **não usar**.
- No Render real, a subida tende a ser maior: além dos ~46 s da JVM, há o tempo de iniciar o container. Só a medição no Render confirma (§6).

### 2.3 Banco, carga e memória (CDS, 0,1 CPU, 512 MB, Postgres local)

| Medição | Resultado |
|---|---|
| 1ª chamada a `/health/db` após subir | 6,3 s na resposta HTTP (aquecimento de classes e JIT com CPU fraca); o banco em si levou 96 ms |
| Chamadas seguintes a `/health/db` | 8–10 ms |
| Carga de 300 requisições (metade leitura, metade gravação JPA) | 300 ok / 0 falhas; média de 40 ms; máximo de 7,5 s (1ª gravação JPA, aquecimento) |
| Carga de 1.000 requisições, no mesmo processo | 1.000 ok / 0 falhas; média de 12 ms; máximo de 891 ms |
| RSS: subida → após 300 → após 1.300 requisições | 179 → 197 → 206 MB, **estabilizando**, contra um limite de 512 MB |
| Heap usado após a carga | 26–29 MB (máximo configurado: 272 MB) |
| `docker stats` ao final | 179,8 MiB / 512 MiB |

### 2.4 Indisponibilidade e reconexão

| Cenário | Resultado medido |
|---|---|
| Banco parado com a aplicação no ar | `/health/db` responde **503 em 15,0 s** (timeout do pool) e a aplicação continua no ar; `/health` responde 200 em 7 ms |
| Banco volta | 1ª chamada 200 em 42 ms (reconectou sozinho, sem reiniciar); gravação JPA OK |
| **Aplicação reinicia com o banco parado** | **A aplicação NÃO sobe** (exit 1): o Flyway, na inicialização, não obtém conexão em 15 s |

O último resultado é crítico. Se o Render reiniciar enquanto o Neon estiver suspenso por cota, a aplicação entra em ciclo de reinício. Alternativas para decidir na Fase 2:
- (a) `spring.flyway.connect-retries` para aguardar o banco acordar;
- (b) Flyway fora da inicialização, como passo separado de deploy;
- (c) aplicação sobe sem migrar e recusa as rotas de dados até migrar.

Recomendo **(a)** para o despertar normal do Neon, com limite de tentativas, somada à documentação do caso "cota esgotada".

### 2.5 Neon real (us-east-1), acessado do Brasil pela POC local (0,1 CPU)

Medido em 07/12/2026. Evidências em `poc/fase1-viabilidade/resultados/neon-local.txt`.

| Medição | Resultado |
|---|---|
| Subida da POC com a migração Flyway aplicada no Neon | 64,2 s (contra 45,8 s com o Postgres local: cada ida e volta Brasil→Virgínia custa cerca de 140 ms) |
| Consulta com o Neon acordado | **cerca de 140 ms por consulta** (latência de rede Brasil → us-east-1) |
| **Neon acordando** (após cerca de 11 min sem uso) | conexão em **2.565 ms** + consulta 145 ms = **2,7 s** na 1ª chamada; 144 ms na seguinte |
| Carga de 100 requisições (metade gravação JPA) | 100 ok / 0 falhas; média de 498 ms (várias consultas × 140 ms); RSS 180 → 194 MB |

**Conclusão:** o Neon acorda em cerca de 2,5 s, bem abaixo dos 15 s de `connection-timeout`. A latência por consulta a partir do Brasil (cerca de 140 ms) mostra por que o **Render deve ficar na mesma região do Neon (Virgínia)**. Lá, cada consulta deve cair para poucos milissegundos, o que precisa ser confirmado no Render.

### 2.6 Imagem de produção (Dockerfile da raiz)

- 1º build: **falhou** no treino do CDS, porque o `ddl-auto=validate` do Hibernate exige banco. A CI do GitHub também falhou no job `imagem`.
- Correção: o treino roda com `ddl-auto=none` e sem acesso a metadados JDBC.
- 2º build: OK. Teste com 0,1 CPU e 512 MB: **subiu em 42,2 s** e usou **136,5 MiB**. `/api/saude`, `/`, `/manifest.webmanifest` e `/icone.svg` responderam 200; `/api/viagens` respondeu 403, como esperado.

### 2.7 Render real (Virginia, plano free) + Neon (us-east-1)

Medido em 07/12/2026. Dois serviços no Render: o **backend de produção** (`gestao-frota`, Dockerfile da raiz) e a **POC temporária** (`gestao-frota-poc`), esta ligada a uma **branch `poc` do Neon** para não sujar o banco de produção. Evidências: `render-subida.txt`, `render-acordando.txt` e `render-poc.txt` em `poc/fase1-viabilidade/resultados/`.

| Medição | Resultado |
|---|---|
| Subida do backend no Render (log do painel) | **22,3 s** (`Started FrotaApplication in 22.277 seconds`; processo em 24,3 s). Local com 0,1 CPU: ~42 s. Hipótese: o Render permite pico de CPU na subida (não confirmado; a margem segura continua sendo o valor local) |
| **Render acordando** após 17 min sem tráfego | **33,6 s** na 1ª requisição (container + Spring + Flyway conectando no Neon, que provavelmente também dormia); seguintes ~0,22 s |
| Consulta Render → Neon (mesma região) | **2 a 4 ms** por consulta; conexão nova 2 a 5 ms. Do Brasil eram ~140 ms (§2.5): **cerca de 70× menos** |
| **Neon acordando visto do Render** (~9 min sem consultas, Render mantido acordado só com `/health`) | conexão em **2.243 ms** + consulta 19 ms; a seguinte 1 ms. Igual ao medido do Brasil: o tempo é do Neon, não da rede |
| Carga de 100 requisições (metade gravação JPA), disparada do Brasil | 100 ok / 0 falhas; média **232 ms**, máx. 492 ms (do Brasil direto ao Neon: média 498, máx. 6.010). Os ~220 ms são a rede Brasil → Virgínia, uma vez por requisição |
| Memória (RSS) | 178 MB ociosa → 194–196 MB após carga e reconexão (limite 512 MB) |
| **Banco indisponível** (endpoint da branch `poc` desabilitado pela API do Neon) | `/health/db` → **503 em 15,2 s**; `/health` continua 200 em ~0,2 s |
| **Reconexão** (endpoint reabilitado) | 1ª chamada 200 em 4,0 s (Neon acordando); seguintes ~0,2 s. O pool reconectou sozinho, sem reiniciar |

Também confirmado no log do Render: fuso `-03:00` (`TZ=America/Sao_Paulo`) e porta vinda de `$PORT` (10000).

### 2.8 Reinício com o banco fora do ar (imagem de produção, local, 0,1 CPU)

O Render não oferece um jeito seguro de derrubar o banco de produção, então este cenário foi testado localmente com a **mesma imagem** (`gestao-frota:local`) e um PostgreSQL em container. Evidência: `local-reinicio-banco-parado.txt`.

| Cenário | Resultado |
|---|---|
| Aplicação sobe com o banco parado; banco aparece ~40 s depois | **Sobe normalmente** em 55,2 s: o Flyway esperou (`connect-retries=6`) e seguiu assim que o banco respondeu |
| Banco nunca aparece | 6 tentativas (espera de 1, 2, 4, 8, 10, 10 s, cada uma com timeout de 15 s do pool) e **desiste em 176 s com exit 1** |

Isso resolve o ponto crítico da §2.4: o despertar normal do Neon (~2,5 s) fica muito dentro da janela de ~3 min. Se o Neon estiver fora por cota esgotada, o Render reinicia o container a cada ~3 min, um ciclo com prazo definido, até o banco voltar.

---

## 3. Análise do Sistema-Gestao-Loja (código real, commit `b3d7c21`, versão 0.4.6)

**Diferença estrutural:** o projeto anterior usa **MySQL 8**, **um único papel (ADMIN)**, **IDs `BIGINT` autoincrementais** e **sessão em memória do servidor**. Ele roda em **um computador da loja**, não em nuvem. Por isso quase nada pode ser copiado sem adaptação.

| # | Componente (arquivo original) | Funcionalidade encontrada | Estado real | Testes | Dependências | Adaptações necessárias | Decisão | Justificativa |
|---|---|---|---|---|---|---|---|---|
| 1 | Estrutura Spring Boot (`backend/pom.xml`, pacotes por módulo) | Spring Boot 3.5.16, Java 21, Web, JPA, Validation, Security, Flyway; pacotes por funcionalidade | Implementado | Suíte de integração com MySQL real (ver §3.1) | MySQL (`flyway-mysql`, `mysql-connector-j`) | Trocar para PostgreSQL; separar domínio, aplicação, infraestrutura e apresentação; decidir a versão do Boot | **Adaptar** (só o padrão) | Organização por módulo e `open-in-view=false` são boas práticas; a pilha de banco é outra |
| 2 | Estrutura React (`frontend/`) | React 19, Vite 8, TS 5.9, Tailwind 4, React Query, React Router 7, Vitest, Playwright | Implementado | 47 testes Vitest (declarados) + 28 jornadas E2E | — | Telas e domínio diferentes; reaproveitar a configuração (Vite, TS estrito, Vitest, Playwright) | **Adaptar** (configuração) | A pilha é a desejada; as telas de loja não servem para frota |
| 3 | Segurança (`security/SecurityConfig.java`) | Sessão HTTP com cookie, CSRF por cookie `XSRF-TOKEN`, CSP, cabeçalhos, BCrypt (`DelegatingPasswordEncoder`), respostas 401/403 em JSON | Implementado | `AutenticacaoApiTest` e outros | Sessão em memória (`SessionRegistryImpl`) | **Sessão em memória se perde a cada suspensão ou reinício do Render** (vários por dia), o que obrigaria novo login. Precisa de autenticação que sobreviva ao reinício (tokens ou sessão no PostgreSQL) e papéis GESTOR/MOTORISTA | **Adaptar** (CSP, cabeçalhos, BCrypt e tratamento de erros) / **reescrever** (modelo de sessão) | No Render free, o estado em memória não é confiável |
| 4 | Autenticação (`AutenticacaoService`, `AuthController`, `AdministradorInicial`) | Login com e-mail normalizado, comparação em tempo constante (hash fictício), recusa se a senha mudou durante a verificação, limite de 72 bytes do BCrypt, troca de senha que expira outras sessões, admin inicial por variável de ambiente | Implementado | `AutenticacaoServiceTest` + testes de API | `LimitadorDeLogin`, auditoria | O primeiro gestor deve vir do **cadastro público, de forma atômica** (não de variável de ambiente); cadastro de motorista inativo; aprovação; recuperação de senha (não existe); papéis; dispositivos | **Adaptar** | As técnicas defensivas são boas e testadas; o fluxo de cadastro é outro |
| 5 | Limite de tentativas (`LimitadorDeLogin`) | Janela por (rede + e-mail) e por rede; IPv6 agrupado por /64; teto de memória | Implementado (em memória) | `LimitadorDeLoginTest` | `Clock` | Em memória, zera a cada reinício do Render (aceitável, mas deve ser documentado); atrás do proxy do Render, é preciso confiar no `X-Forwarded-For` corretamente | **Reutilizar com adaptação** | Lógica sólida e testada |
| 6 | Idempotência (`shared/Idempotencia.java`) | Chave UUID + hash SHA-256 do conteúdo canônico (BigDecimal normalizado), gravada **na mesma transação** da operação; mesma chave com outro conteúdo → 409 | Implementado | Coberto nos testes de PDV e regressão | `JdbcClient`, tabela `operacao_idempotente` | Escopo por **usuário + dispositivo**; registrar rejeições (exigência 7.7: hoje a rejeição não é gravada); resultado por operação dentro de lote (`/sync/push`); PostgreSQL | **Adaptar** | É exatamente o núcleo exigido pelo cenário H; a ideia e o canônico do BigDecimal valem ouro |
| 7 | Fila offline do PDV (`services/offline/fila.ts`, `sync.ts`) | Outbox com UUID por evento, envio em ordem que **para no primeiro "indisponível"**, classificação ok/indisponível/falha/sessão/recusado, `navigator.locks` entre abas, descarte sem apagar, reenvio com o mesmo UUID | Implementado | `fila.test.ts` (Vitest, com adaptador simulado) | IndexedDB, API REST por operação | Envia **uma operação por requisição** para endpoints comuns, enquanto o novo sistema exige **lote** (`/sync/push`), **pull incremental com cursor**, conflitos e dependências entre operações. **Recusa de servidor é descartada** quando a tela está aberta (`registrar` → `descartado`), o que contraria "nunca descartar silenciosamente" para operações offline. Sem isolamento por usuário | **Adaptar** (a fila) / **reescrever** (protocolo de sincronização) | A máquina de estados e a ordenação são reaproveitáveis; o protocolo é outro |
| 8 | IndexedDB (`offline/armazenamento.ts`) | Banco `loja-pdv` v1, stores `eventos` e `catalogo`; grava antes de enviar; `limparAoSair` preserva pendentes | Implementado | Indireto (fila usa `ArmazenamentoMemoria` nos testes) | — | **Um banco só para todos os usuários** (falha nos requisitos 9.8 e I); sem migrações reais (só `onupgradeneeded` v1); sem cache de entidades nem cursor | **Reescrever** (com a interface `Armazenamento` como inspiração) | O isolamento por usuário e as migrações mudam a estrutura |
| 9 | Sessão offline (`offline/index.ts`) | Último usuário no `localStorage` por 8 h; operações feitas com a aba aberta offline aguardam "confirmação" do admin | Implementado | `sessao.test.ts` (2 testes) | — | No novo sistema, a identidade precisa ficar vinculada a usuário e dispositivo, e a fila só sai com autenticação válida do **dono** | **Reescrever** | Regra específica de PDV com um único operador |
| 10 | PWA / Service Worker (`public/sw.js`, manual) | Cache da "casca" (HTML, JS, CSS, ícones); rede primeiro na navegação; `/assets` cache primeiro; **nunca guarda `/api`**; `skipWaiting` + `clients.claim` | Implementado | Não há teste automatizado do SW | — | `skipWaiting` imediato troca a versão com a fila aberta (cenário J precisa ser testado); falta controle de versão do cache por build | **Adaptar** | É simples, correto e sem dependências; ajustar a estratégia de atualização |
| 11 | Dockerfile | Multi-stage (Node → Maven → JRE 21), usuário sem root, `MaxRAMPercentage=70`, `HEALTHCHECK` com curl, `VOLUME` para uploads; imagem separada de backup com mysql-client + rclone | Arquivo existe; **o próprio projeto declara que as imagens Docker não foram executadas** (docs/STATUS.md) | Nenhum | — | Sem `VOLUME` (o Render não tem disco); JVM para 0,1 CPU (CDS etc., ver §2); o Render ignora o `HEALTHCHECK` do Dockerfile (usa o próprio *health check path*), mas o `curl` existe na imagem (verificado); sem imagem de backup | **Adaptar** (a estrutura multi-stage) | Base boa, nunca validada |
| 12 | Flyway (`db/migration/V1..V3`) | Migrações MySQL; `ddl-auto=validate`; `clean-disabled` | Implementado | Executado pelos testes | MySQL | SQL é específico de MySQL; o novo modelo é outro | **Reescrever** (manter as práticas: validate e clean desabilitado) | Domínio e dialeto diferentes |
| 13 | FerramentaBackup (`backup/*.java`) | CLI dentro do jar: `mysqldump` → ZIP + manifesto SHA-256 → AES-256-GCM em blocos (STREAM) → rclone com `.parcial` + conferência MD5 → baixa, decifra e confere → retenção 7/4/6 → teste de restauração → webhook de falha. Agendada pelo Windows ou como serviço Docker | Implementado | `CriptoTest` (6 testes), `RetencaoTest` (5), `BackupIntegracaoTest` (10, **exige rclone** e é pulado sem `RCLONE_EXE`), `EstadoBackupApiTest` (3) | MySQL, rclone | Trocar `mysqldump` por `pg_dump`; rodar no **GitHub Actions** (hoje é Windows ou Docker); a chave sai de arquivo local para *secret* do Actions | **Adaptar** (Cripto, Retencao e Pacote quase como estão) / **reescrever** (MySql→PostgreSQL e agendamento) | A criptografia e a retenção são a parte difícil e estão testadas |
| 14 | `docs/BACKUP.md` | Procedimento completo de recuperação | Documentação coerente com o código lido | — | — | Reescrever para Neon + Actions | **Adaptar** | Boa estrutura de documento |
| 15 | Utilitários (`shared/Dinheiro`, `DinheiroPositivo`, `Agora`, `TratadorDeErros`, `ApiException`, `Periodo`) | BigDecimal com escala 2, relógio injetável no fuso de São Paulo, erros em JSON padronizados | Implementado | `TratadorDeErrosTest` | — | Pequenas | **Reutilizar** | Genéricos, sem regra de loja |
| 16 | Auditoria (`AuditoriaService`) | Tabela só de inserção: ação, entidade, id, `detalhes` (texto até 1.000) e IP | Implementado | Indireto | `JdbcClient` | Faltam valores anteriores e posteriores, dispositivo e justificativa (exigências 7.8 e 11) | **Reescrever** (o conceito se mantém) | O modelo exigido é mais rico |

### 3.1 Testes do projeto anterior (execução real)
Executados em 07/12/2026 com JDK 21 e MySQL 8.4 em container isolado (porta 3317, removido ao final):

| Suíte | Resultado |
|---|---|
| `mvnw test` (backend) | **222 executados, 0 falhas, 0 erros, 10 pulados**: os 10 de `BackupIntegracaoTest`, que exigem `RCLONE_EXE`. BUILD SUCCESS |
| `vitest run` (frontend) | **47/47 aprovados** em 8 arquivos |
| Playwright E2E, backup com rclone e imagens Docker | **Não executados** nesta análise |

Conclusão: o código lido é real e os testes passam. As alegações do `docs/STATUS.md` sobre backend e frontend se confirmaram. O backup de ponta a ponta não foi verificado aqui.

---

## 4. Riscos identificados

1. **0,1 CPU no Render:** com CDS, a subida local fica em cerca de 46 s; no Render real, o serviço acordou em 33,6 s (§2.7). A 1ª sincronização após um período parado leva de 30 s a 1 min. O PWA offline-first absorve isso para o usuário, **desde que a interface nunca bloqueie esperando o servidor**.
2. **Flyway na subida + banco indisponível:** mitigado com `connect-retries` (§2.8). A aplicação espera ~3 min e, se o banco não voltar, sai com exit 1 e o Render reinicia o container.
3. **Spring Boot 3.x sem suporte gratuito** (§1): o prompt exige 3.x; a recomendação técnica é 4.x. Decidir na Fase 2.
4. **Sessão em memória** (modelo do projeto anterior) é incompatível com as suspensões do Render.
5. **Neon com CU-horas esgotadas bloqueia também o `pg_dump`**: o backup falha junto com o sistema.
6. **Render bloqueia SMTP** (25/465/587): a recuperação de senha por e-mail exigirá um provedor por API HTTP (há planos gratuitos, mas é dependência nova; decidir na Fase 2).

---

## 5. Recomendação

**Continuar com Render + Neon, com ajustes**: CDS na imagem, pool pequeno com `minimum-idle=0`, Flyway com novas tentativas, autenticação sem estado em memória. As medições locais indicam que a **memória não é problema** (~200 MB de RSS contra 512 MB). O gargalo é a **CPU na inicialização**.

**Confirmado com as medições reais (§2.7, §2.8): Render (Virginia) + Neon (us-east-1) são viáveis.** Consulta em 2 a 4 ms na mesma região, memória abaixo de 200 MB, reconexão automática e subida resiliente ao banco dormindo. O custo é a espera de ~35 s quando o Render acorda, que o PWA offline-first precisa esconder do usuário.

---

## 6. Pendências desta fase (dependem do usuário)

- [x] Conta e projeto Neon (us-east-1), ligados ao repositório com `neon init` (07/12/2026).
- [x] Conta Render conectada ao GitHub (app do GitHub limitado ao repositório privado `gestao-frota`).
- [x] Neon acordando: cerca de 2,5 s (§2.5); visto do Render, 2,2 s (§2.7).
- [x] Medições no Render: subida, Render acordando, Neon acordando, banco indisponível, memória após carga, reconexão (§2.7).
- [x] Reinício com o banco fora do ar: testado localmente com a imagem de produção (§2.8). **Não** testado no Render real.
- [ ] Limpeza após a aprovação da fase: apagar o serviço `gestao-frota-poc` no Render e a branch `poc` no Neon.
- [ ] **Antes da Fase 3:** limpar o banco de produção (branch `production` do Neon). A POC aplicou lá a migração `V1__poc_registro.sql` (tabela `poc_registro` e registro em `flyway_schema_history`). Quando o backend ganhar o seu próprio `V1__...`, o Flyway vai acusar checksum diferente e a aplicação não vai subir. Ainda não há dados reais, então basta apagar a tabela e o histórico.
