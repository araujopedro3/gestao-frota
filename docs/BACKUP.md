# Backup e recuperação (Fase 8)

Situação em 09/12/2026: **implementado e testado com PostgreSQL, pg_dump 18 e rclone reais**, e **configurado em produção** (§2.1 a §2.4 e §2.6 feitos pelo dono em 09/12/2026). O Neon de produção é PostgreSQL 18 (D-059). A primeira execução real copiou os anexos, mas recusou o pg_dump 17. Depois da troca para o 18, o backup manual de 09/12/2026 (run 48445970007, `frota_20261209_221002.fbk`) e a restauração de teste (run 48446291705) passaram (§2.5). Daí em diante, o backup roda toda noite às 02:17 (era 02:00; a execução agendada de 10/12/2026 não foi iniciada pelo GitHub) e a restauração de teste todo dia 1º.

Decisões: D-039 a D-042 em [DECISOES.md](DECISOES.md). Análise do pedido original: [fase8-backup.md](fase8-backup.md).

---

## 1. Como funciona

```
GitHub Actions, todo dia às 02:17 de Brasília (backup.yml)
  1. Confere: chave, rclone, acesso ao Drive, pg_dump 18, banco (conexão DIRETA do Neon)
  2. pg_dump do Neon com o papel backup_frota (só lê), num instantâneo consistente
     + "impressão digital" do mesmo instantâneo: linhas por tabela, totais das viagens, maior seq, Flyway
  3. Pacote ZIP: banco.dump + manifesto.json (hashes e impressão digital)
  4. Cifra com AES-256-GCM (chave no Secret BACKUP_CHAVE) → frota_AAAAMMDD_HHMMSS.fbk
  5. Envia ao Drive B como ".parcial", confere o MD5 e só então renomeia
  6. Baixa de volta, decifra e confere o pacote inteiro
  7. Cópias semanal (domingo) e mensal (dia 1º) feitas dentro do Drive, com hash conferido
  8. Retenção, só depois de tudo confirmado: 7 diários, 4 semanais, 6 mensais
  9. Grava o resultado na tabela backups → faixa vermelha para o gestor se falhar
Falhou? E-mail automático do GitHub + faixa no sistema. Nada antigo é apagado.

Todo dia 1º às 04:00 (restauracao.yml): TESTE de restauração
  baixa o mais recente → decifra → restaura num PostgreSQL 18 descartável do próprio job →
  exige a mesma impressão digital + regras de consistência → troca a época → apaga tudo
```

Pastas no Drive B: `BACKUPS/gestao-frota/Diarios`, `Semanais` e `Mensais`. Há espaço reservado para `Arquivos/` (os anexos da Fase 10). O rclone usa o escopo `drive.file`: ele só enxerga o que ele mesmo criou, nunca o resto do Drive.

## 2. Configuração (pendente: passos do dono)

Faça na ordem. Nenhuma senha passa pelo chat nem vai para o repositório.

### 2.1 Papel do backup no Neon
1. No console do Neon, abra o **SQL Editor** no banco do sistema, conectado como o dono do banco.
2. Execute [`infra/backup/papel-backup.sql`](../infra/backup/papel-backup.sql), trocando `SENHA_DO_BACKUP` por uma senha gerada na hora. O teste automático executa esse mesmo arquivo.
3. Anote o **host da conexão DIRETA**: em "Connect", desligue "Connection pooling". O host **não** pode ter `-pooler`.

> A conferir na configuração: no plano gratuito do Neon, o dono do banco precisa conseguir dar `GRANT pg_read_all_data`. Se o Neon recusar, a alternativa é `GRANT SELECT ON ALL TABLES IN SCHEMA public` + `GRANT SELECT ON ALL SEQUENCES IN SCHEMA public` + `ALTER DEFAULT PRIVILEGES ... GRANT SELECT` (ainda **não testada**: só seria preparada se o Neon recusar).

### 2.2 Google Drive da conta B
1. **Client ID próprio, gratuito e recomendado.** O client compartilhado do rclone tem limite de uso apertado.
   - No Google Cloud da conta B: crie um projeto, ative a "Google Drive API" e crie uma "OAuth client ID" do tipo **Desktop app**.
   - Na tela de consentimento, deixe o app **"Em produção"**. Em modo de teste, o token expira em 7 dias e o backup para.
   - O escopo `drive.file` não exige a verificação do Google.
2. No seu computador, baixe o rclone (rclone.org, versão portátil) e rode `rclone config`:
   - `n` (novo), nome `drive_backup`, tipo `drive`;
   - informe o client_id e o client_secret;
   - escopo **`drive.file`**;
   - autorize no navegador **com a conta B**.
3. Rode `rclone config show drive_backup` e copie o valor de `token` (um JSON numa linha só).

> Os arquivos criados com um client ID só são vistos por esse mesmo client ID (`drive.file`). Se trocar o client ID depois, os backups antigos continuam no Drive, mas a ferramenta deixa de enxergá-los.

### 2.3 Chave de criptografia
No seu computador, com o `.jar` do sistema (gerado por `cd backend && ./mvnw package -DskipTests`):
```
java -cp backend/target/gestao-frota.jar -Dloader.main=br.com.gestaofrota.backup.ferramenta.FerramentaBackup org.springframework.boot.loader.launch.PropertiesLauncher gerar-chave --arquivo C:\caminho\FORA\do\repositorio\chave-backup.txt
```
Guarde o conteúdo em **três lugares**:
- no Secret `BACKUP_CHAVE`;
- no gerenciador de senhas;
- impresso.

**Sem a chave, nenhum backup pode ser lido, nunca.** Ela não fica no Render nem no repositório.

### 2.4 Secrets do GitHub
Em Settings → Secrets and variables → Actions → New repository secret:

| Secret | Valor |
|---|---|
| `BACKUP_CHAVE` | conteúdo do arquivo da §2.3 (`FROTA-BACKUP-CHAVE-v1:...`) |
| `BACKUP_ORIGEM_HOST` | host DIRETO do Neon (sem `-pooler`) |
| `BACKUP_ORIGEM_NOME` | nome do banco (ex.: `neondb`) |
| `BACKUP_ORIGEM_SENHA` | senha do papel `backup_frota` |
| `RCLONE_DRIVE_TOKEN` | o JSON do token da §2.2 |
| `RCLONE_DRIVE_CLIENT_ID` | client ID da §2.2 (vazio = client compartilhado do rclone) |
| `RCLONE_DRIVE_CLIENT_SECRET` | client secret da §2.2 |

### 2.5 Primeiro backup e primeiro teste de restauração (antes de confiar)
1. Actions → **Backup** → Run workflow. O log mostra uma linha JSON por etapa e termina com `SUCESSO`.
2. Actions → **Restauração** → Run workflow, com `confirmar` **vazio**. O resultado deve terminar com `SUCESSO` e listar as conferências: tabelas e linhas iguais, totais por viagem, consistência e época trocada.
3. No sistema, como gestor, a faixa vermelha deve sumir.
4. Ensaio de restauração completa (§6) num banco de teste do Neon, para cronometrar e conferir o procedimento.

Só depois disso o backup pode ser considerado válido, como exige o prompt master: um arquivo que apenas chegou ao Drive não comprova nada.

### 2.6 Cópia dos anexos (etapa 10.8b, D-058)
Depende dos anexos já configurados no Render (ANEXOS-DRIVE.md) e dos passos 2.1 a 2.4 acima.

1. Crie mais **3 Secrets** no GitHub, com os **mesmos valores** que estão no Render (o arquivo gerado em ANEXOS-DRIVE.md §2):

   | Secret | Valor |
   |---|---|
   | `ANEXOS_DRIVE_CLIENT_ID` | o mesmo de `DRIVE_CLIENT_ID` |
   | `ANEXOS_DRIVE_CLIENT_SECRET` | o mesmo de `DRIVE_CLIENT_SECRET` |
   | `ANEXOS_DRIVE_REFRESH_TOKEN` | o mesmo de `DRIVE_REFRESH_TOKEN` |

   - **Por que as mesmas:** com o escopo `drive.file`, os arquivos da pasta "Gestão de Frota - anexos" só são visíveis para o cliente OAuth que os criou, que é o do servidor. Outro cliente veria a pasta vazia.
   - **O que isso significa:** quem tiver acesso aos Secrets do repositório consegue ler e gravar os arquivos criados pelo sistema na conta A. É o mesmo nível de confiança dos Secrets do banco, que já estão lá. Se o token vazar, siga "Cortar o acesso" em ANEXOS-DRIVE.md e atualize o Render **e** o GitHub.
2. Actions → **Backup** → Run workflow. O passo **Cópia dos anexos** termina com `SUCESSO: N anexos na origem, ...`.
3. No Drive da conta B aparece a pasta `BACKUPS/gestao-frota/Anexos`, com um `<nome original>.cifrado` por anexo.

Sem esses Secrets, o passo só mostra um aviso amarelo e o backup do banco continua normal.

## 3. Variáveis da ferramenta (referência)

Toda a configuração vem de variáveis de ambiente; não existe arquivo de configuração.

| Variável | Para quê | Padrão |
|---|---|---|
| `BACKUP_CHAVE` ou `BACKUP_CHAVE_ARQUIVO` | chave (texto) ou arquivo com ela | — |
| `BACKUP_ORIGEM_HOST/PORTA/NOME/USUARIO/SENHA/SSL` | banco de produção | porta 5432, ssl `require` |
| `BACKUP_TESTE_*` (mesmos sufixos) | servidor descartável do teste de restauração (NOME = banco de manutenção, ex.: `postgres`) | ssl `disable` |
| `BACKUP_DESTINO_*` (mesmos sufixos) | banco **vazio** da restauração de verdade | ssl `require` |
| `BACKUP_PG_BIN` | pasta do pg_dump/pg_restore 18 | do PATH |
| `BACKUP_PG_PREFIXO` | prefixo de comando, separado por `\|` (ex.: `bash\|pg-docker.sh`) | — |
| `BACKUP_RCLONE_EXECUTAVEL`, `BACKUP_RCLONE_CONFIG` | rclone e arquivo de configuração opcional | `rclone` |
| `BACKUP_REMOTO`, `BACKUP_REMOTO_PASTA` | remote e pasta | `drive_backup`, `BACKUPS/gestao-frota` |
| `BACKUP_ANEXOS_REMOTO`, `BACKUP_ANEXOS_PASTA` | de onde a cópia dos anexos lê (Drive da conta A) | `drive_anexos`, `Gestão de Frota - anexos` |
| `BACKUP_RETENCAO_DIARIOS/SEMANAIS/MENSAIS` | retenção | 7, 4, 6 |
| `BACKUP_TRABALHO_DIRETORIO` | pasta temporária (apagada ao fim de cada execução) | `backup-trabalho` |
| `BACKUP_REGISTROS_DIRETORIO` | se definida, também grava o log em arquivo por mês | — |
| `BACKUP_REGISTRAR_ESTADO` | grava o resultado na tabela `backups` | `true` |

Comandos: `gerar-chave`, `verificar`, `executar`, `listar`, `testar-restauracao`, `restaurar`, `copiar-anexos` e `baixar-anexos --pasta CAMINHO` (§6.1). Códigos de saída: 0 sucesso, 1 falha, 2 uso incorreto.

## 4. O que entra e o que NÃO entra no backup

**Entra:**
- todas as tabelas do banco (estrutura e dados), inclusive auditoria, histórico, operações processadas, conflitos e os códigos de emergência do gestor;
- de `sessoes` e `tentativas_login`, **só a estrutura** (D-039);
- **os arquivos dos anexos** (10.8b), num passo à parte: em `Anexos/`, cifrados com a mesma chave, um arquivo por anexo. A cópia é incremental (só o que falta) e **nada é apagado ali**, nem o anexo removido no sistema. Os dados de cada anexo (de quem, de qual lançamento, quem removeu) estão na tabela `anexos`, dentro do backup do banco. O nome do arquivo leva o ID do anexo, o que liga um ao outro.

**Não entra (guarde por outros meios):**
- variáveis de ambiente do Render (`DB_URL`, `DB_USERNAME`, `DB_PASSWORD`, `FORWARD_HEADERS_STRATEGY` etc.);
- Secrets do GitHub e a própria chave do backup;
- papéis e senhas do Neon (o papel `backup_frota` é recriado pelo arquivo da §2.1);
- credenciais do Drive (conta A dos anexos e conta B dos backups);
- o código, que já está no GitHub;
- dados que só existem nos aparelhos (fila offline e fotos ainda não enviadas). Eles chegam ao servidor quando o aparelho sincroniza.

## 5. Teste de restauração

- **Mensal e automático:** dia 1º, às 04:00 de Brasília (`restauracao.yml`). O resultado vai para a tabela `backups`, e uma falha acende a faixa do gestor.
- **Manual:** Actions → Restauração → Run workflow, com `backup` = `mais-recente` ou o nome do arquivo, e `confirmar` vazio.
- **O que é conferido:**
  - download com MD5 igual ao do Drive;
  - autenticação AES-GCM, que recusa qualquer byte alterado ou a chave errada;
  - SHA-256 do banco igual ao do manifesto;
  - `pg_restore --list` legível;
  - restauração numa transação só;
  - **impressão digital idêntica:** linhas de cada tabela, soma e quantidade de despesas e recebimentos válidos, hash dos totais de cada viagem, maior `seq` das alterações e histórico do Flyway;
  - regras de consistência: migrações sem falha, viagem concluída sempre com KM, sequência à frente do maior `seq` e uma linha em `sistema`;
  - troca da época de sincronização.

## 6. Restauração de verdade (desastre ou banco corrompido)

O banco atual **nunca** é apagado pela ferramenta (D-040). Passo a passo:
1. **Escolha o backup:** Actions → Restauração com `confirmar` vazio e `backup` = o arquivo desejado, para testar primeiro. Para ver os arquivos disponíveis, rode `listar` (§7).
2. **No Neon:** crie um banco **vazio**, por exemplo `frota_restaurada`, no mesmo projeto. É gratuito.
3. **Secrets:** `BACKUP_DESTINO_HOST` (host direto), `BACKUP_DESTINO_NOME` (`frota_restaurada`), `BACKUP_DESTINO_USUARIO` (o dono do banco, ex.: `neondb_owner`) e `BACKUP_DESTINO_SENHA`.
4. **Restaure:** Actions → Restauração → Run workflow, com `backup` = o arquivo e `confirmar` = `frota_restaurada`. A ferramenta recusa se o banco tiver qualquer tabela ou se o nome não bater. Ao fim, ela confere tudo como na §5 e troca a época.
5. **Render:** troque o nome do banco em `DB_URL` para `frota_restaurada` e salve. O serviço reinicia, e o Flyway só confere as migrações, que já estão aplicadas.
6. **Depois:**
   - todos entram de novo com a senha, porque as sessões não vão no backup;
   - os aparelhos percebem a época nova, baixam tudo e reenviam as operações dos últimos 7 dias. Com isso, o que foi lançado **pelos aparelhos** depois do backup volta sozinho;
   - o que foi feito direto no servidor depois do backup, sem passar por um aparelho que ainda o guarde, se perde (LIMITACOES.md).
7. **Papel do backup:** rode o `GRANT INSERT ON backups TO backup_frota;` no banco novo e troque `BACKUP_ORIGEM_NOME` para `frota_restaurada`.
8. Mantenha o banco antigo por alguns dias, para consulta, e só então apague-o no Neon.

Camada extra, que **não substitui** o backup: o Neon também restaura o banco para um instante recente, dentro da janela curta do plano gratuito ("Restore" no console).

### 6.1 Recuperar os anexos
`baixar-anexos --pasta C:\caminho\anexos-recuperados` baixa e decifra todos os anexos do backup para uma pasta do computador (os que já estão lá são pulados). Use a configuração da §7.

**Limite (D-058):** recolocar os arquivos num Drive novo e atualizar os IDs na tabela `anexos` **não é automático**. Se a conta A for perdida, os arquivos e os dados ficam a salvo, mas religar um ao outro no sistema é um trabalho manual, a ser feito com ajuda técnica.

## 7. Rodando no seu computador (sem o GitHub)

Útil para `listar`, para baixar um backup ou para restaurar sem o Actions. É preciso Java 21, o rclone com o remote `drive_backup` (§2.2) e o pg_dump 18. Sem o pg_dump instalado, com o Docker, use `BACKUP_PG_PREFIXO="C:/Program Files/Git/usr/bin/bash.exe|<repo>/backend/src/test/resources/backup/pg-docker.sh"`.

```
set BACKUP_CHAVE_ARQUIVO=C:\caminho\chave-backup.txt
java -cp backend/target/gestao-frota.jar -Dloader.main=br.com.gestaofrota.backup.ferramenta.FerramentaBackup org.springframework.boot.loader.launch.PropertiesLauncher listar
```

Um arquivo `.fbk` baixado manualmente do Drive também serve: `testar-restauracao --backup C:\caminho\frota_20261201_020000.fbk`.

## 8. Quando falha: onde olhar

| Faixa ou log | Causa provável | O que fazer |
|---|---|---|
| "nunca rodou" | Secrets não cadastrados | §2 |
| etapa **validacao** | token do Drive expirado (app em modo de teste), senha do papel errada, host com `-pooler` | refazer §2.2 / conferir Secrets |
| etapa **exportacao** | Neon suspenso (CU-horas do mês esgotadas) | aguardar o mês virar; os aparelhos seguem offline |
| etapa **envio** / **espaco-externo** | Drive B cheio ou limite de uso | liberar espaço na conta B |
| passo **Cópia dos anexos** vermelho | Secrets `ANEXOS_DRIVE_*` diferentes dos do Render, token revogado (`invalid_grant`) ou Drive B cheio | §2.6; conferir os valores com o arquivo de ANEXOS-DRIVE.md §2 |
| "não roda há mais de 36 horas" | GitHub desligou o agendamento (60 dias sem commits) ou Actions fora | Actions → Backup → "Enable workflow" e rodar manualmente |
| teste de restauração falhou | arquivo corrompido no Drive ou mudança de esquema sem atualizar `Impressao` | ver o log; rodar o teste com o backup anterior |

## 9. Limites conhecidos

- **Horário:** o agendamento do GitHub pode atrasar minutos ou até horas em dias de muito uso. O limite de 36 h absorve isso.
- **Esquema:** a impressão digital usa tabelas e colunas atuais (`despesas`, `recebimentos`, `viagens`, `alteracoes`). Uma migração que renomeie essas tabelas ou colunas precisa atualizar `Impressao.java`; o teste de integração quebra se isso for esquecido.
- **Anexos:** copiados desde a 10.8b (§2.6). A falha nessa cópia deixa o workflow vermelho (o GitHub manda e-mail), mas **não** aparece na faixa do gestor, que mostra só o backup do banco. A religação automática num Drive novo não existe (§6.1).
- **Ainda não testado com o Neon e o Google Drive reais.** Depende da §2. Tudo o mais foi testado com as mesmas ferramentas, num banco local.
