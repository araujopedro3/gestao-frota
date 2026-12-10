# Operação em produção

Guia para quem mantém o sistema no ar: o que existe, como publicar, o que vigiar e o que fazer quando algo dá errado. Criado na Fase 9 (09/12/2026). Os limites dos planos gratuitos estão em [LIMITACOES.md](LIMITACOES.md); o backup, em [BACKUP.md](BACKUP.md).

## 1. O que está no ar

| Peça | Onde | Plano | Observação |
|---|---|---|---|
| Aplicativo (API + telas + PWA) | Render, serviço web Docker, Virginia | Gratuito | `https://gestao-frota-j3n1.onrender.com`. Uma imagem só (`Dockerfile`). Dorme após 15 min sem acesso. |
| Banco | Neon, PostgreSQL 18, us-east-1 | Gratuito | Conexão **direta** (host sem `-pooler`), com SSL. Migrações pelo Flyway, ao subir o aplicativo. |
| Código, CI, backup agendado | GitHub (repositório + Actions) | Gratuito | `ci.yml` em cada push; `backup.yml` diário; `restauracao.yml` mensal. |
| Cópias de segurança | Google Drive B | Gratuito | Configuração pendente do dono ([BACKUP.md §2](BACKUP.md)). |

Nada importante fica no disco ou na memória do servidor: o Render pode reiniciar a qualquer hora.

## 2. Variáveis de ambiente do Render

| Variável | Obrigatória | Valor em produção | Para quê |
|---|---|---|---|
| `DB_URL` | sim | `jdbc:postgresql://<host-direto-neon>/<banco>?sslmode=require` | Banco |
| `DB_USERNAME`, `DB_PASSWORD` | sim | usuário dono do banco no Neon | Banco |
| `FORWARD_HEADERS_STRATEGY` | **sim** | `native` | IP real e HTTPS atrás do proxy. Sem ela, o limite de tentativas vê só o IP do proxy e a renovação de sessão é recusada (fase 3, §7). Testada em `IpRealAtrasDoProxyTest`. |
| `BCRYPT_CUSTO` | não | `10` | ~0,8 s por login com 0,1 CPU |
| `SESSAO_ACESSO`, `SESSAO_RENOVACAO` | não | `30m`, `30d` | Duração das sessões |
| `COOKIE_SEGURO` | não | `true` (padrão) | Nunca `false` em produção |
| `VAPID_PUBLICA`, `VAPID_PRIVADA`, `VAPID_CONTATO` | não | chaves geradas para a produção; contato = endereço do site | Notificações push (D-056). Sem as três, ficam desligadas. A privada é segredo. Trocar as chaves obriga cada aparelho a ativar de novo |
| `DRIVE_CLIENT_ID`, `DRIVE_CLIENT_SECRET`, `DRIVE_REFRESH_TOKEN` | não | gerados pelo guia [ANEXOS-DRIVE.md](ANEXOS-DRIVE.md) | Anexos de comprovantes no Drive da conta A (D-057). Sem as três, ficam desligados. Segredos |
| `BANCO_LIMITE_MB` | não | `1024` (padrão) | Limite para o aviso de espaço (D-046). Mude se o plano do Neon mudar. |

O modelo completo, com comentários, está em `.env.example`.

## 3. Publicar uma versão nova

1. Rodar localmente: `cd backend && ./mvnw verify` e `cd frontend && npm test && npm run build && npx oxlint`.
2. Commit e push no `main`. O CI (`ci.yml`) roda os testes do back-end (com PostgreSQL, pg_dump e rclone reais), do front-end e o build da imagem.
3. O Render publica a partir do `main`. Observado em 09/12/2026: o `index.html` em produção passou a ter a data do push da Fase 8 minutos depois dele. **Recomendado (conferir no painel do Render, em Settings → Auto-Deploy):** a opção *After CI Checks Pass*, para que um commit com teste quebrado não chegue à produção.
4. Conferir: `https://gestao-frota-j3n1.onrender.com/api/saude` responde `{"status":"UP"}`. No celular, o aplicativo aberto mostra **"Nova versão do aplicativo disponível."**; a troca só acontece quando a pessoa toca no botão (D-021).
5. Migrações novas (Flyway) rodam sozinhas na subida. Elas nunca apagam dados: são só `V<n>__*.sql` novos; um arquivo já publicado nunca é editado.

**Health check do Render:** em Settings → Health Check Path, use `/api/saude`. Ela não toca no banco (o Neon pode continuar dormindo) e é pública. Isso não foi conferido no painel nesta fase; fica na lista do dono (§9).

## 4. O que vigiar

| O quê | Onde aparece | O que fazer |
|---|---|---|
| Backup falhou, atrasado ou nunca rodou | Faixa vermelha para o gestor no aplicativo; aba Actions do GitHub | [BACKUP.md §8](BACKUP.md) |
| Banco passou de 70% do limite | Faixa vermelha para o gestor ("O banco de dados está enchendo") | §7 abaixo |
| Cota de computação do Neon (100 CU-h/mês) | Painel do Neon → Usage | Se passar de ~70% no meio do mês, investigar o que mantém o banco acordado |
| Horas do Render (750 h/mês) | Painel do Render → Billing | Um serviço só cabe com folga (~744 h no mês mais longo) |
| CI vermelho ou PR do Dependabot | GitHub | PRs mensais agrupados (`.github/dependabot.yml`); alertas de segurança chegam fora do calendário |
| Workflows agendados desligados | GitHub mostra um aviso após 60 dias sem atividade no repositório | Reativar em Actions → workflow → *Enable* |

## 5. Quando algo cai

| Sintoma | Causa mais provável | O que fazer |
|---|---|---|
| Primeiro acesso demora 30 a 60 s | Render acordando | Normal (D-047). O aplicativo avisa "o servidor está acordando" e o motorista segue offline. |
| `/api/saude` responde, mas login e sincronização falham | Neon fora ou cota de computação esgotada | Painel do Neon. Com a cota esgotada, o banco volta no mês seguinte; os aparelhos guardam tudo na fila até lá. |
| O servidor reinicia sozinho a cada ~3 min | Banco inacessível na subida (D-005) | Painel do Neon; conferir `DB_URL` (host **direto**, sem `-pooler`). |
| Gravações falham com o banco no ar | Banco cheio | §7 |
| O Render suspendeu o serviço | 750 h esgotadas ou problema na conta | Painel do Render. Os aparelhos continuam offline. |
| Dados errados ou apagados no banco | Erro humano ou falha | Restauração em banco **novo** do Neon ([BACKUP.md §6](BACKUP.md)); os aparelhos reenviam o que confirmaram nos últimos 7 dias. |

## 6. Recuperar o acesso do único gestor

Use só se o **único** gestor perdeu a senha **e** os 10 códigos de emergência. Com outro gestor ativo, ele redefine a senha pelo aplicativo (D-010). O script e as razões estão na D-045.

1. Abra o **SQL Editor** do Neon, no banco de produção.
2. Cole o conteúdo de `infra/recuperacao/recuperar-gestor.sql`.
3. Troque `EMAIL_DO_GESTOR` pelo e-mail do gestor e `SENHA_TEMPORARIA` por uma senha temporária (de 8 a 72 caracteres). São as duas linhas marcadas com `<<<`.
4. Execute. O resultado esperado é o aviso *"Senha temporária gravada para …"*. Se o e-mail não for de um gestor ativo, o script para com erro e **não muda nada**.
5. Entre no aplicativo com a senha temporária. Em **Minha conta**, troque a senha **e** gere novos códigos de emergência.

O script encerra todas as sessões da conta, libera o limite de tentativas do e-mail e registra a operação na auditoria (`SENHA_REDEFINIDA`, "Recuperação manual no banco"). A senha temporária fica no histórico do SQL Editor; por isso ela precisa ser trocada logo.

## 7. Banco enchendo

A estimativa é de menos de 100 MB por ano para 10 caminhões (MODELO-DADOS.md §4); o aviso existe para o caso de a estimativa errar.

1. Ver o que ocupa espaço (SQL Editor do Neon):
   ```sql
   SELECT relname, pg_size_pretty(pg_total_relation_size(relid)) AS tamanho
     FROM pg_catalog.pg_statio_user_tables ORDER BY pg_total_relation_size(relid) DESC LIMIT 10;
   ```
2. As candidatas naturais são as tabelas técnicas, não as de negócio: `sessoes` antigas e revogadas, `tentativas_login` e `operacoes_processadas`. Viagens, despesas e recebimentos **nunca** são apagados (regra do projeto).
3. Se as tabelas de negócio forem mesmo o volume, a saída é mudar de plano no Neon (pago: pedir autorização) e ajustar `BANCO_LIMITE_MB`.

## 8. Domínio próprio (não feito; exige autorização)

Hoje o endereço é `gestao-frota-j3n1.onrender.com`. Para um domínio curto seria preciso: registrar o domínio (pago, ~R$ 40/ano para `.com.br`); em Render → Settings → Custom Domains, adicionar o domínio; criar os registros DNS que o Render indicar; esperar o certificado HTTPS automático. **Atenção:** o aplicativo instalado nos celulares fica preso ao endereço antigo (o navegador trata como outro aplicativo, com outro banco local). Antes de trocar, todos os aparelhos precisam estar com a fila vazia; depois, cada pessoa instala de novo pelo endereço novo.

## 9. Pendências do dono (contas)

- Backup: papel `backup_frota`, Drive B, chave e Secrets ([BACKUP.md §2](BACKUP.md)).
- Render: conferir *Health Check Path* = `/api/saude` e *Auto-Deploy* = *After CI Checks Pass*.
- Testes em Android e iPhone reais: [fase9-roteiro-aparelhos.md](fase9-roteiro-aparelhos.md).
