# Fase 3 — Fundação técnica e autenticação

**Situação:** concluída e publicada no Render em 07/12/2026 (commit `2e66a48`). **Aprovada pelo usuário em 07/12/2026.**

## 1. O que foi feito

**Fundação**
- Migração para o Spring Boot 4.2.0 (D-003): Jackson 3, Hibernate 7.4, Testcontainers 2. Pacote vazio `relatorios` removido (D-022).
- Banco de produção (Neon) limpo dos dados da POC (D-022).
- Migração Flyway `V1__usuarios_e_autenticacao.sql`: `usuarios`, `sistema`, `dispositivos`, `sessoes`, `tentativas_login`, `codigos_redefinicao` e `auditoria` imutável (gatilhos contra UPDATE, DELETE **e TRUNCATE**).
- Erros da API no formato Problem Details com o campo `codigo`. As categorias do domínio (`REGRA_VIOLADA`, `CONFLITO`…) viram status HTTP **só** na camada `api`.
- Módulo `auditoria`: registro na mesma transação da alteração e consulta pelo gestor (`GET /api/gestor/auditoria`).

**Autenticação (D-006, D-007, D-010, D-019, D-020)**
- Cadastro público: o primeiro vira GESTOR ativo, por disputa atômica no banco (`UPDATE sistema ... WHERE gestor_inicial_id IS NULL`). Os demais nascem MOTORISTA inativo. Um papel enviado pelo cliente é ignorado.
- Login com tokens opacos (hash SHA-256 no banco), acesso de 30 min (só em memória no aparelho), renovação de 30 dias em cookie `HttpOnly; SameSite=Strict; Path=/api/auth`, com rotação e detecção de reuso (tolerância de 60 s).
- A cada requisição, uma consulta confere sessão, usuário ativo e aparelho ativo. Desativar o usuário ou revogar o aparelho corta o acesso **na hora**.
- Proteção das rotas de cookie: cabeçalho `X-Frota-Csrf: 1` + conferência do `Origin`.
- Limite de tentativas no PostgreSQL: login e redefinição com 5 falhas por e-mail+IP e 30 por IP em 15 min; cadastro com 10 por IP por hora; resposta 429 com `Retry-After`. IPv6 é agrupado por /64.
- Recuperação sem e-mail: código do gestor (12 caracteres, 24 h, uso único) e 10 códigos de emergência do gestor (16 caracteres).
- Gestor: listar/aprovar/reativar/desativar (não a si mesmo), promover a gestor confirmando a senha, gerar código de recuperação, ver e revogar aparelhos, gerar novos códigos de emergência.
- Conta própria: perfil, troca de senha (encerra as outras sessões), lista e encerramento de sessões.
- Cabeçalhos: CSP restrita (`default-src 'self'`, sem script ou estilo inline), `X-Frame-Options: DENY`, `Referrer-Policy: no-referrer`, `Permissions-Policy`, `Cache-Control: no-store` em toda a API.

**Front-end (D-009)**
- Tailwind 4 e React Router 8. Telas: Entrar, Criar conta (com a placa de códigos de emergência para o primeiro gestor), Aguardando aprovação, Recuperar senha, casca com navegação por papel, Início, Usuários (gestor) e Minha conta.
- Cliente HTTP com token só em memória, renovação automática em 401 (uma só por vez, e entre abas via `navigator.locks`) e tempo limite em toda chamada.
- Visual: sinalização de rodovia (verde de placa, amarelo de faixa, fonte DIN do sistema), alvos de toque de 48 px e sem fontes externas.

## 2. Arquivos principais
- `backend/src/main/resources/db/migration/V1__usuarios_e_autenticacao.sql`
- `backend/src/main/java/br/com/gestaofrota/usuarios/{dominio,aplicacao,infraestrutura,api}/`
- `backend/src/main/java/br/com/gestaofrota/auditoria/`, `compartilhado/{api,dominio,infraestrutura}/`
- Testes: `backend/src/test/java/br/com/gestaofrota/{ArquiteturaTest,RelogioDeTeste}.java`, `usuarios/{AutenticacaoIntegracaoTest,CadastroConcorrenteTest,RegrasPurasTest,ClienteApi}.java`
- `frontend/src/{App.tsx,index.css}`, `servicos/{api,aparelho}.ts`, `sessao/`, `componentes/`, `paginas/`
- Documentação: `SEGURANCA.md`, `MODELO-DADOS.md`, `DECISOES.md` (D-019 medida), `.env.example`

## 3. Decisões tomadas nesta fase
| Decisão | Motivo |
|---|---|
| BCrypt **custo 10** | Medido com 0,1 CPU: 10 = 795 ms, 11 = 1.496 ms, 12 = 2.805 ms. Ver D-019 |
| BCrypt calculado **fora** da transação | Com pool de 3 conexões, segurar uma conexão por 0,8 s travaria o sistema com 3 logins simultâneos |
| Revogação explícita de sessões ao trocar a senha (em vez de comparar com `senha_alterada_em`) | A consulta de cada requisição fica mais simples, com o mesmo efeito. Documentado em SEGURANCA.md §1.3 |
| E-mail validado **depois** de normalizar | Um teste mostrou que `" Ana@X.com "` era recusado pelo `@Email` antes de os espaços serem removidos |
| Gatilho contra `TRUNCATE` na auditoria | O gatilho por linha não pega TRUNCATE, nem um `TRUNCATE usuarios CASCADE` |
| `spring.jpa.database-platform` mantido no treino do CDS | Sem banco no treino, o Hibernate não descobre o dialeto sozinho. O aviso HHH90000025 aparece só durante o build |
| Códigos no alfabeto Base32 de Crockford | Sem I, L, O e U; quem digita "O" no lugar de "0" não erra |

## 4. Testes executados (com evidência)
- **Back-end: `./mvnw verify` com 42 testes, 0 falhas** (`BUILD SUCCESS`, PostgreSQL 17 real via Testcontainers):
  - `CadastroConcorrenteTest` (2): **20 cadastros simultâneos geram exatamente 1 gestor** (conferido direto no banco, inclusive `sistema.gestor_inicial_id` e os 10 códigos); 20 cadastros simultâneos do mesmo e-mail, com grafias diferentes, geram 1 conta e 19 respostas 409.
  - **Prova de que o teste de concorrência detecta o defeito:** trocando temporariamente o UPDATE atômico por "consultar e depois gravar", o teste falhou com *"Expected size: 1 but was: 3"* (3 gestores). O código original foi restaurado.
  - `AutenticacaoIntegracaoTest` (24): papel do cliente ignorado; e-mail duplicado → 409; limites de senha em bytes; situação revelada só com senha correta; motorista recebe 403 nas rotas do gestor; desativar → 401 imediato; gestor não desativa a si mesmo (422); promoção exige senha; expiração do acesso em 30 min e da renovação em 30 dias (relógio controlado); rotação; reuso dentro e fora da tolerância (com registro na auditoria); Origin e cabeçalho CSRF; sair; novo login no mesmo aparelho encerra a sessão anterior; revogação de aparelho; troca de senha; redefinição por código (uso único, expiração em 24 h, digitação normalizada); códigos de emergência; 5 falhas → 429 com `Retry-After: 900`, com liberação após 15 min; cabeçalhos de segurança.
  - `ArquiteturaTest` (4, ArchUnit): camadas, domínio sem dependência de web, módulos falando só pela aplicação, `compartilhado` sem depender de módulos.
  - `RegrasPurasTest` (6) e `PrefixoIpTest` (3).
- **Front-end:** `npm test` com 15 testes (renovação única para chamadas simultâneas, repetição após 401, sessão perdida, sem rede, identificação do aparelho, tela Entrar), `npm run build` ok (88 kB comprimido) e `oxlint` sem avisos.
- **Imagem Docker real com 0,1 CPU e 512 MB**, contra um PostgreSQL local vazio: Flyway aplicou a V1; fluxo por `curl` (cadastro → login → `/api/eu` → renovar sem cabeçalho 403 → renovar 200 → token antigo 401) e percurso num **Chromium headless** (senha errada, entrada, aprovação, código de recuperação, Minha conta no computador, **sessão mantida ao recarregar a página**, saída). **Nenhuma violação de CSP** no console; os únicos erros foram os 401 esperados.

- **Produção (Render + Neon), depois do deploy:** `/api/saude` 200 em 0,4 s; migração V1 aplicada (login com e-mail inexistente consultou o banco e respondeu `CREDENCIAIS_INVALIDAS`); com `FORWARD_HEADERS_STRATEGY=native`, a renovação com Origin correta passa da conferência (responde `SESSAO_INVALIDA` por falta de cookie, não `ORIGEM_INVALIDA`), e o servidor envia HSTS (sinal de que reconhece o HTTPS); Origin de outro site → 403; CSP e demais cabeçalhos presentes. **O usuário criou a conta de gestor em produção e confirmou que o fluxo funcionou.**
- **Subida no Render** (log `Started FrotaApplication`): versão anterior 23,4 s; **Fase 3: 31,7 s** (+35%, mesma proporção da medição local de 45 s → 61 s com 0,1 CPU).

## 5. O que NÃO foi testado
- Navegadores reais de celular (Android Chrome, iPhone Safari); só a simulação de tamanho no Chromium.
- Cookie `Secure` em HTTPS de verdade (localmente o teste foi em http com `COOKIE_SEGURO=false`).
- Telas Criar conta (caminho do gestor), Recuperar senha e Aguardando, por navegador: os fluxos foram testados pela API, e as telas só por captura de tela.
- Acessibilidade com leitor de tela.

## 6. Problemas encontrados
- **A subida ficou 35% mais lenta**: no Render, de 23,4 s para 31,7 s (localmente com 0,1 CPU, de ~45 s para 61 s), por causa de mais classes de segurança, JPA e repositórios. Memória local: 172 MiB. Isso soma à espera de quem abre o app com o Render dormindo; mitigações possíveis na Fase 9.
- Primeiro login após a subida: 2,5 s (JVM fria + BCrypt).
- Corrigidos durante a fase: validação do e-mail antes de normalizar; `"[\s-]"` em Java (que é um espaço literal, não a classe de espaços); filtros da aba Usuários quebrando linha em 390 px; condição de corrida ao trocar de filtro rápido.

## 7. Pendências
- A variável `FORWARD_HEADERS_STRATEGY=native` está cadastrada no Render e é **obrigatória**: sem ela, o limite de tentativas veria só o IP do proxy (30 erros de qualquer pessoa bloqueariam todos) e a conferência do `Origin` recusaria toda renovação de sessão. Ela precisa constar em qualquer novo ambiente (ex.: VPS).
- Decidir se `.claude/`, `.mcp.json` e `skills-lock.json` vão para o `.gitignore`.
- Apagar o serviço `gestao-frota-poc` no Render (usuário).

## 8. Como validar
1. `docker compose up -d` e, em `backend`, `./mvnw verify` (JDK 21 e Docker): espere 42 testes e `BUILD SUCCESS`.
2. Em `frontend`: `npm test && npm run build && npx oxlint`.
3. Depois do deploy: abrir o endereço do Render, criar a **primeira conta** (ela vira gestor), **guardar os 10 códigos**, criar uma segunda conta em outro navegador, aprová-la na aba Usuários e entrar com ela.

## 9. Situação
Concluída: testada localmente e em produção, com a conta do gestor criada pelo usuário. **Aprovada em 07/12/2026.**
