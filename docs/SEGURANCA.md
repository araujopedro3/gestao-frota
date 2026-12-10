# Segurança, autenticação e auditoria

> Especificação da Fase 2. Situação: **planejado**; a implementação é da Fase 3. Fonte: [PROMPT-MASTER.md](PROMPT-MASTER.md) §6, §9.8 e §11; decisões D-006, D-007, D-010, D-016, D-019 e D-020 em [DECISOES.md](DECISOES.md).

## 1. Modelo de autenticação (D-006)

### 1.1 Os dois tokens

| | Token de acesso | Token de renovação |
|---|---|---|
| O que é | 256 bits aleatórios (texto base64url) | 256 bits aleatórios |
| Validade | **30 min** | **30 dias**, contados a partir da última renovação |
| Onde fica no aparelho | **Só na memória** do aplicativo (some ao fechar) | Cookie `frota_renovacao`: `HttpOnly`, `Secure`, `SameSite=Strict`, `Path=/api/auth` |
| Como vai ao servidor | Cabeçalho `Authorization: Bearer …` | Enviado pelo navegador automaticamente, só para `/api/auth/*` |
| No banco | `sessoes.token_acesso_hash` (SHA-256) | `sessoes.token_renovacao_hash` (SHA-256) |

**Por que dois tokens:** o token de acesso é o que circula em toda requisição. Se ele vazar, vale no máximo 30 min. O de renovação, que vale 30 dias, fica num cookie que o JavaScript **não consegue ler** (`HttpOnly`), então não é roubado por um script malicioso injetado na página (XSS).

**Por que o motorista não precisa de token para trabalhar offline:** o uso offline lê e grava no IndexedDB. O token só é necessário para **falar com o servidor**. Se o motorista ficou 3 dias sem sinal, ao reconectar o aplicativo renova o token com o cookie (que vale 30 dias) e envia a fila.

### 1.2 Fluxos

| Fluxo | Endpoint | Detalhes |
|---|---|---|
| Criar conta | `POST /api/auth/cadastro` | Sem campo de papel (U3). O primeiro cadastro vira gestor ativo (U2) e recebe na resposta, **uma única vez**, os 10 códigos de emergência (D-007). Os demais recebem "aguardando aprovação" |
| Login | `POST /api/auth/login` | E-mail, senha e dados do aparelho (`identificador`, `nome`, `plataforma`). Cria ou reaproveita o registro em `dispositivos` e abre a sessão |
| Renovar | `POST /api/auth/renovar` | Exige o cookie e passa pela proteção do §2. **Rotaciona**: emite um par novo e invalida o anterior |
| Sair | `POST /api/auth/sair` | Revoga a sessão e apaga o cookie |
| Redefinir senha | `POST /api/auth/redefinir` | E-mail, código e nova senha. O código vale uma vez; todas as sessões do usuário são revogadas |
| Sessões e aparelhos | `GET /api/eu/sessoes`, `DELETE /api/eu/sessoes/{id}` | O usuário vê e encerra as próprias sessões; o gestor vê as de todos e pode revogar aparelhos (§11, "controle de sessões e de dispositivos") |

### 1.3 Validação a cada requisição
Um filtro do Spring Security calcula o hash do token e faz **uma** consulta que junta a sessão, o usuário e o aparelho. A requisição é recusada (**401**) se acontecer qualquer uma destas:
- a sessão está expirada ou revogada;
- o usuário está **inativo** (U4);
- o aparelho foi revogado;

Trocar ou redefinir a senha, desativar o usuário e revogar o aparelho **revogam as sessões explicitamente** na mesma transação (implementado na Fase 3; substitui a comparação com `senha_alterada_em` prevista antes, que exigiria mais uma coluna na consulta de cada requisição). É por isso que desativar um usuário corta o acesso **na hora**. Com um JWT puro, o acesso continuaria até o token expirar.

### 1.4 Detecção de reuso do token de renovação
- O servidor guarda o hash do token **atual** e do **anterior**.
- Se alguém apresentar o anterior **mais de 60 s depois** da rotação, alguém está usando um token copiado. A sessão inteira é revogada (`REUSO_DETECTADO`), e o dono precisa fazer login de novo.
- **Dentro de 60 s**, o servidor rotaciona de novo, sem revogar. Isso cobre um caso comum no celular: o servidor rotaciona, a resposta se perde na rede móvel, e o aparelho tenta de novo com o token antigo.
- No aparelho, a renovação roda sob `navigator.locks`, para que duas abas não renovem ao mesmo tempo.

### 1.5 Senhas (D-019, U7)
- BCrypt com **custo 10** (variável `BCRYPT_CUSTO`). Medido na Fase 3 com 0,1 CPU: custo 10 ≈ 0,8 s, 11 ≈ 1,5 s, 12 ≈ 2,8 s por verificação. O hash é calculado **fora** da transação, para não prender uma das 3 conexões do banco.
- Login com e-mail inexistente também calcula um BCrypt contra um hash fictício, para que o tempo de resposta não revele quais e-mails estão cadastrados. A técnica vem do `AutenticacaoService` do projeto anterior.
- A mensagem de erro do login é sempre "e-mail ou senha inválidos". O aviso "aguardando aprovação" só aparece **depois** de a senha conferir.

### 1.6 Recuperação de senha sem e-mail (D-007)
- **Motorista:** o gestor gera, online, um código de **12 caracteres** (`XXXX-XXXX-XXXX`, alfabeto Base32 de Crockford, 60 bits) válido por 24 h e de uso único (`codigos_redefinicao`, guardado só o hash), e repassa por um canal de confiança.
- **Gestor:** se houver mais de um gestor, um gera o código para o outro. Se for o único, usa um dos 10 **códigos de emergência** (16 caracteres, 80 bits, sem prazo) recebidos no cadastro. Cada código vale uma vez, e o gestor pode gerar uma lista nova, o que invalida a anterior.
- A tela "Recuperação de senha" (§10.1) explica os dois caminhos.
- Na digitação, maiúsculas/minúsculas, espaços e hífens não importam, e `O`, `I` e `L` são lidos como `0`, `1` e `1`. A tentativa passa pelo limite de tentativas (5 falhas por e-mail e IP em 15 min), então adivinhar 60 bits é inviável.

---

## 2. CSRF e CORS (§11)

- **CSRF não se aplica às rotas da API**, porque a autenticação vai no cabeçalho `Authorization`, que o navegador **não envia sozinho**. Um site malicioso que dispare um formulário contra `/api/viagens` chega sem token e recebe 401.
- As **únicas** rotas autenticadas por cookie são `/api/auth/renovar` e `/api/auth/sair`. Elas são protegidas por três camadas:
  1. `SameSite=Strict`: o navegador não envia o cookie em requisições iniciadas por outro site;
  2. a origem da requisição (cabeçalho `Origin`) tem de ser o próprio domínio;
  3. o cabeçalho próprio `X-Frota-Csrf: 1` é obrigatório. Um site de outra origem só consegue enviar esse cabeçalho depois de uma verificação prévia do navegador (CORS), que o servidor nega.
- Por isso, a proteção CSRF do Spring Security (o `XSRF-TOKEN` do projeto anterior) fica **desligada**, com esse motivo documentado na própria configuração.
- **CORS:** nenhuma origem externa é liberada. O front-end é servido pelo mesmo Spring Boot, então tudo vem da mesma origem. No desenvolvimento, o Vite repassa as chamadas para o back-end (proxy), sem precisar liberar nada.

---

## 3. Autorização (§6, §11)

| Camada | Como |
|---|---|
| Rota | **Nega por padrão.** Só são públicas: `/api/saude`, `POST /api/auth/{cadastro,login,renovar,redefinir}` e os arquivos estáticos |
| Papel | Os controllers do gestor ficam em `/api/gestor/**` e os do motorista em `/api/motorista/**`, cada grupo exigindo o papel correspondente. O `/api/sync/**` é aberto aos dois, e a permissão é conferida **por operação** |
| Propriedade | Nos casos de uso, as consultas do motorista **sempre** filtram pelo dono (`motorista_id = usuarioLogado`). Viagem de outro motorista → **404** (REGRAS-NEGOCIO.md §1) |
| Dados | **DTOs por papel** (`ViagemGestorDto`, `ViagemMotoristaDto`). O DTO do motorista **não tem** os campos financeiros, então não há como enviá-los por engano |
| Contrato | Testes comparam o JSON do motorista com uma **lista exata de chaves permitidas**. Qualquer chave nova faz o teste falhar até alguém decidir, conscientemente, se o motorista pode vê-la (TESTES.md §3) |

**Por que uma lista de chaves permitidas, e não de proibidas:** uma lista de proibidas ("não pode ter `valorFrete`") deixa passar um campo novo como `freteLiquido`. Com a lista de permitidas, qualquer campo novo no JSON do motorista falha no teste.

---

## 4. Limite de tentativas (D-020)

| Alvo | Limite | Resposta |
|---|---|---|
| Login: e-mail + IP | 5 falhas em 15 min | **429** com `Retry-After`, bloqueio de 15 min |
| Login: só IP | 30 falhas em 15 min | 429 |
| Redefinição de senha: e-mail + IP | 5 falhas em 15 min | 429 |
| Cadastro: IP | 10 em 1 h | 429 |

- IPv6 é agrupado por /64, como no `LimitadorDeLogin` do projeto anterior, porque um único aparelho pode trocar de endereço dentro do mesmo /64.
- O IP real vem do `X-Forwarded-For` posto pelo proxy do Render (`FORWARD_HEADERS_STRATEGY=native`, já configurado). **Confirmado na Fase 9** (`IpRealAtrasDoProxyTest`, com o Tomcat de verdade): o proxy acrescenta o IP real no fim do cabeçalho, e o Tomcat lê da direita para a esquerda, parando no primeiro endereço que não é de proxy interno. Um cliente que inventa `X-Forwarded-For: 6.6.6.1` a cada tentativa continua bloqueado na 6ª. O mesmo teste falha com `FORWARD_HEADERS_STRATEGY=none`, o que mostra que ele mede a configuração.
- **Tamanho do corpo (Fase 9):** `POST`/`PUT`/`PATCH` em `/api` acima de **256 KB** (`/api/sync/push`), **6 MB** (`/api/anexos`, desde 09/12/2026, D-044) ou **64 KB** (demais rotas) recebem **413 `CORPO_GRANDE`** antes de o JSON ser lido (`LimiteDoCorpo`). Sem `Content-Length`, o filtro lê no máximo limite + 1 byte.

---

## 5. Cabeçalhos e transporte

- **HTTPS:** o Render termina o TLS. A aplicação envia `Strict-Transport-Security`.
- **CSP:** `default-src 'self'; script-src 'self'; style-src 'self'; img-src 'self' data:; connect-src 'self'; frame-ancestors 'none'; base-uri 'self'; form-action 'self'`. Sem scripts inline, o que dificulta o XSS, que é o principal risco para o token de acesso guardado na memória.
- `X-Content-Type-Options: nosniff`, `Referrer-Policy: no-referrer` e `Permissions-Policy` restritiva.
- As respostas de `/api/**` levam `Cache-Control: no-store`, e o Service Worker **nunca** guarda `/api` em cache (como no projeto anterior).

---

## 6. Segredos e configuração (§11)

- Tudo por **variável de ambiente**. Hoje: `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`, `FORWARD_HEADERS_STRATEGY`. O modelo de tokens opacos **não exige** chave de assinatura.
- `.env`, credenciais e backups ficam no `.gitignore`. O `.env.example` lista as variáveis **sem valores reais**.
- Nenhum segredo aparece em log: o filtro de autenticação nunca registra tokens, e os erros de banco não incluem a URL com senha.

---

## 7. Dados no aparelho (§9.8, D-016)

| Requisito | Como é atendido |
|---|---|
| Associar os dados ao usuário e ao aparelho | Um banco IndexedDB por usuário; cada operação leva `usuarioId` e `dispositivoId` (SINCRONIZACAO.md §2) |
| Isolar usuários | O aplicativo só abre o banco de quem está logado |
| Senhas | **Nunca** são gravadas no aparelho, nem cifradas. O token de acesso fica só na memória; o de renovação, no cookie `HttpOnly` |
| Dados financeiros fora do aparelho do motorista | O servidor nem envia esses dados (DTO por papel) |
| Identidade de outro usuário | O servidor ignora a identidade do corpo da operação e usa a do token (SINCRONIZACAO.md §3.6) |
| Logout | Não apaga operações pendentes |
| Criptografia | **Avaliada e adiada** (D-016): proteção por minimização, revogação remota e bloqueio de tela do celular |

---

## 8. Auditoria (§7.8, §11)

**O que é auditado**, sempre na **mesma transação** da alteração: se a alteração for desfeita, o registro de auditoria também é.

| Área | Operações |
|---|---|
| Usuários | Aprovação, desativação, promoção a gestor, geração e uso de código de redefinição, troca de senha |
| Aparelhos e sessões | Revogação de aparelho, revogação por reuso detectado |
| Caminhões | Criação, edição, desativação e reativação |
| Viagens | Criação, edição (só os campos alterados, antes e depois), cancelamento, início e finalização **em nome** do motorista, correção de KM, aceite de divergência |
| Despesas | Criação, correção e cancelamento, inclusive as feitas pelo motorista |
| Recebimentos | Registro e estorno |
| Sincronização | Resolução de conflito, tratamento de pendência da frota, `CONTEUDO_DIVERGENTE` e `IDENTIDADE_INVALIDA` |

Cada registro guarda **quem** (usuário), **de onde** (aparelho), **o quê** (entidade, id e operação), **antes e depois** (JSON só com os campos que mudaram), **por quê** (justificativa, obrigatória em cancelamentos, estornos, correções e ações em nome de outro) e **quando** (relógio do servidor).

- A tabela `auditoria` aceita **só inserção**: um gatilho do banco recusa `UPDATE` e `DELETE`.
- A consulta é do gestor, online (D-008), em `GET /api/gestor/auditoria`.

---

## 9. Ameaças consideradas

| Ameaça | Mitigação |
|---|---|
| Motorista troca o ID na URL para ver outra viagem | Consulta filtrada pelo dono → 404 |
| Inscrição de push com endereço interno, para o servidor fazer requisições por alguém (SSRF) | Só HTTPS e só os serviços de push dos navegadores (Google, Apple, Mozilla, Microsoft); sem seguir redirecionamento; chave do aparelho validada como ponto P-256 (D-056) |
| Notificação expõe dado financeiro na tela bloqueada | O texto leva só rota, placa, motorista, data e hora; o teste decifra a mensagem e confere que o frete não vai junto. A mensagem é cifrada para o aparelho (RFC 8291): o serviço de push não lê |
| Motorista abre o comprovante de um recebimento pelo ID | Anexo de recebimento devolve 404 ao motorista (lista, download e envio); teste de integração e teste de ponta a ponta no navegador |
| Arquivo malicioso enviado como anexo (HTML/SVG com script renomeado para .jpg) | Tipo conferido pelos primeiros bytes (só JPEG, PNG, WebP e PDF); resposta com `X-Content-Type-Options: nosniff` e `Content-Security-Policy: sandbox`; nome limpo (sem pasta nem caracteres de controle) |
| Acesso ao Drive além do necessário | Escopo `drive.file`: o sistema só enxerga os arquivos que ele mesmo criou; o refresh token fica só no Render; nenhum arquivo é público |
| Celular dividido recebe os avisos da pessoa anterior | Ao sair da conta, a inscrição é cancelada; se outra pessoa ativar no mesmo aparelho, a inscrição passa para ela |
| Motorista inspeciona o JSON em busca do frete | O campo não existe no DTO; teste de contrato com lista de chaves permitidas |
| Cadastro com `"papel": "GESTOR"` | O DTO de cadastro não tem esse campo; teste específico |
| Dois "primeiros cadastros" simultâneos | `UPDATE` condicional atômico na tabela `sistema` + teste de concorrência |
| Força bruta no login | Limite por e-mail + IP e por IP, guardado no banco |
| Token de renovação roubado | Rotação a cada uso + detecção de reuso |
| Aparelho perdido | Revogação pelo gestor; o push daquele aparelho passa a ser recusado |
| Usuário desativado ainda logado | Verificação a cada requisição → 401 imediato |
| Reenvio malicioso de operação alterada | Hash canônico → `CONTEUDO_DIVERGENTE` + auditoria |
| XSS roubando o token de acesso | CSP estrita, sem scripts inline; validade de 30 min |
