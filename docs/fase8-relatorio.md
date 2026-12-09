# Fase 8 — Backup e recuperação: relatório (09/12/2026)

Plano aprovado em 09/12/2026 com as recomendações A a F. O usuário pediu para fazer tudo o que não dependesse dele e deixar para depois as contas, as autenticações e os Secrets. Por isso a fase está **implementada e testada localmente com as ferramentas reais**, mas **não configurada em produção**.

## 1. O que foi feito
- **Ferramenta de backup** (`backend/.../backup/ferramenta`). O código do Sistema-Loja foi portado depois de conferida a implementação real dele (17 classes e 10 cenários de teste):
  - criptografia AES-256-GCM em blocos (STREAM);
  - pacote com manifesto;
  - envio como `.parcial`, com hash conferido;
  - download e conferência;
  - promoção semanal e mensal;
  - retenção 7/4/6.

  O MySQL foi trocado pelo PostgreSQL 17, a configuração passou a vir só de variáveis `BACKUP_*`, e a trava e o agendador internos foram removidos (o Actions faz esses papéis).
- **Instantâneo consistente:** o pg_dump lê o instantâneo exportado (`pg_export_snapshot`) por uma transação REPEATABLE READ. Na mesma transação, a ferramenta tira a **impressão digital** do banco: linhas por tabela, totais de despesas e recebimentos válidos, hash dos totais de cada viagem, maior `seq` e histórico do Flyway.
- **Restauração:**
  - `testar-restauracao`: banco temporário, criado, conferido e apagado;
  - `restaurar`: só num banco **vazio**, com o nome confirmado (D-040).

  As duas exigem a impressão digital idêntica, conferem as regras de consistência e trocam a época de sincronização.
- **Papel `backup_frota`** (`infra/backup/papel-backup.sql`): lê tudo e só insere na tabela `backups`.
- **Migração V5:** tabela `backups`. API `GET /api/gestor/backup` (só gestor). **Faixa vermelha** para o gestor quando o backup nunca rodou, falhou, está há mais de 36 h sem sucesso ou quando o teste de restauração falhou.
- **Workflows:**
  - `backup.yml`: diário às 02:00 de Brasília, e manual;
  - `restauracao.yml`: teste mensal no dia 1º, e manual. Com `confirmar`, faz a restauração de verdade.

  Os dois só avisam e terminam sem erro enquanto os Secrets não existirem. O CI passou a instalar o pg_dump 17 e o rclone (versão fixa, com SHA-256 conferido) e exige esses testes.
- **Documentação:**
  - `docs/BACKUP.md`: configuração passo a passo, variáveis, o que entra e o que não entra no backup, restauração completa e falhas comuns;
  - decisões D-039 a D-042;
  - API, modelo de dados, arquitetura, limitações e roadmap.

## 2. Arquivos
- **Back-end:**
  - `backup/package-info.java`;
  - `backup/ferramenta/` (18 classes): `FerramentaBackup`, `ConfigBackup`, `Conexao`, `Chave`, `Cripto`, `Pacote`, `Impressao`, `Postgres`, `Rclone`, `Retencao`, `Registro`, `EstadoNoBanco`, `ServicoBackup`, `ServicoRestauracao`, `Verificacao`, `Processo`, `Permissoes` e `BackupException`;
  - `backup/aplicacao/EstadoDoBackup.java`, `backup/api/BackupController.java`, `db/migration/V5__backups.sql`.
- **Testes do back-end:**
  - `backup/ferramenta/CriptoTest`, `RetencaoTest` (portados) e `BackupIntegracaoTest` (7 cenários);
  - `backup/EstadoDoBackupTest` (4);
  - `ArquiteturaTest` (+3 regras);
  - `src/test/resources/backup/pg-docker.sh`.
- **Front-end:**
  - `servicos/backup.ts` e `componentes/AvisoDeBackup.tsx`, mais os testes;
  - `paginas/Casca.tsx` (a faixa entra abaixo do indicador de sincronização, só para o gestor).
- **Infra e CI:** `infra/backup/papel-backup.sql`, `.github/scripts/instalar-ferramentas-backup.sh`, `.github/workflows/backup.yml`, `restauracao.yml` e `ci.yml`.
- **Correção no `.gitignore`:** a regra `backup/`, sem âncora, escondia o código do módulo. As regras foram ancoradas na raiz, e entraram `*.fbk`, `backup-trabalho/` e `chave-backup*.txt`.
- **Documentação:** `docs/BACKUP.md`, este relatório, `DECISOES.md`, `API.md`, `MODELO-DADOS.md`, `ARQUITETURA.md` (também corrigida a linha de `relatorios`, que ainda dizia "não será usado"), `LIMITACOES.md`, `ROADMAP.md` e `fase8-backup.md`.

## 3. Decisões
- **D-039:** sessões e tentativas de login fora do backup (só a estrutura vai).
- **D-040:** restauração de verdade só num banco vazio; a produção nunca é sobrescrita.
- **D-041:** resultado gravado na tabela `backups` por um papel que só lê e insere. A faixa considera 36 h e o teste de restauração. **Mudança em relação ao plano:** um papel em vez de dois, porque reduz os Secrets sem dar poder de alteração, e o teste prova isso.
- **D-042:** a ferramenta fica no mesmo `.jar` e é testada com pg_dump e rclone reais. A conexão do backup precisa ser a direta do Neon.
- **Decisão F cumprida:** a etapa `Arquivos/` não foi escrita (sem anexos até a Fase 10). O manifesto reserva o campo `arquivos`.

## 4. Testes executados (com evidência)
- **Back-end:** `./mvnw -B verify` com `BACKUP_TESTE_OBRIGATORIO=true` → **141 testes, 0 falhas, 0 pulados, BUILD SUCCESS**.

  O `BackupIntegracaoTest` usa PostgreSQL 17 (Testcontainers), pg_dump/pg_restore **17.12** e o rclone **v1.76.0** de verdade, e passou nos 7 cenários (111 s):
  1. **Backup completo:**
     - o backup, feito com o papel só leitura, cria o diário, o semanal e o mensal;
     - o arquivo no "Drive" começa com `FRBK` e não tem texto legível;
     - o resultado aparece na tabela `backups`;
     - o comando `testar-restauracao` confere tabelas e linhas, os totais por viagem, a consistência e a época, e apaga o banco temporário;
     - a restauração de verdade num banco vazio fica **sem sessões**, com os mesmos usuários, os totais da viagem conferidos centavo a centavo (3.600,00, sem a despesa cancelada) e uma **época nova**.
  2. **Papel do backup:** lê, mas UPDATE, DELETE, CREATE e INSERT fora de `backups` são recusados com "permission denied". O teste executa o mesmo arquivo SQL que vai para o Neon.
  3. **Retenção** em 4 dias (01, 02, 03 e 06/12), com limites 2/1/6: ficam os diários de 03 e 06, o semanal de 06 (o de 01 sai) e o mensal de 01. Um `.parcial` antigo é removido.
  4. **Falha de acesso ao Drive:** etapa `validacao`, nada é apagado e a falha é registrada para o gestor.
  5. **Arquivo alterado em 1 byte:** recusado. **Chave errada:** recusada, com a mensagem "cifrado com outra chave". A cópia íntegra é restaurada.
  6. **Restauração real:** recusada sem a confirmação do nome e recusada num banco com dados. A produção do teste continua intacta.
  7. **Mensagens claras** para chave ausente e para host com `-pooler`; comando inválido sai com o código 2.
- **Teste do `.jar` real**, do jeito que o workflow chama (`PropertiesLauncher`), contra um PostgreSQL 17 descartável:
  - `ajuda` saiu com o código 0;
  - `gerar-chave` criou o arquivo;
  - `verificar` passou nos 6 itens (chave, rclone, acesso, destino, pg_dump 17.12 e banco 17.12) e saiu com o código 0.

  Isso prova que o driver do PostgreSQL e o Jackson são carregados de dentro do `.jar`.
- **Front-end:** `npm test` → **81 testes**: 5 da regra da faixa e 3 do componente renderizado (falha, em dia e sem conexão). `npm run build` e `npx oxlint` passaram sem erros.

## 5. O que NÃO foi testado
- **Nada com o Neon e o Google Drive reais.** Depende das contas e dos Secrets (BACKUP.md §2). Pontos que só serão confirmados lá:
  - se o dono do banco no Neon pode dar `GRANT pg_read_all_data` (há alternativa descrita, ainda não testada);
  - o rclone com o Drive no escopo `drive.file`, configurado só por variáveis de ambiente;
  - a duração e o consumo de CU-horas reais;
  - extensões ou objetos próprios do Neon no pg_dump. O teste usou um PostgreSQL 17 sem nada do Neon.
- **Os workflows `backup.yml` e `restauracao.yml` nunca rodaram no GitHub.** Rodam no primeiro push, mas só avisam "não configurado". O script de instalação das ferramentas vai rodar pela primeira vez no CI deste push.
- **A faixa não foi vista num navegador.** Foi testada com renderização em jsdom e nos testes da API.
- **A restauração completa pelo Render** (trocar o `DB_URL` e o sistema subir no banco restaurado) depende da configuração.

## 6. Problemas encontrados
- O `.gitignore` escondia todo o código novo (regra `backup/` sem âncora). Foi corrigido e explicado acima. Sem essa conferência, o commit sairia sem a ferramenta.
- A duração registrada no log saía errada com o relógio fixo dos testes (3,3 milhões de segundos). Agora é medida no relógio real.
- No Windows não existe cliente do PostgreSQL 17. Os testes locais rodam o pg_dump 17 num contêiner (`pg-docker.sh`); no CI e no backup de verdade, são os binários oficiais.

## 7. Pendências
- **Do dono, quando puder** (BACKUP.md §2):
  - criar o papel `backup_frota` no Neon;
  - configurar o Drive B (client ID próprio "em produção" e `rclone config`);
  - gerar a chave e guardar em 3 lugares;
  - cadastrar os 7 Secrets;
  - rodar o primeiro backup e o primeiro teste de restauração;
  - fazer um ensaio de restauração completa num banco de teste do Neon.
- **Meu, depois disso:** acompanhar o primeiro backup e o primeiro teste reais, ajustar o que o Neon recusar e registrar no relatório o tempo e o tamanho reais.
- Os avisos de Node 20 do GitHub Actions continuam (v4 → v5) e ficam para a Fase 9.

## 8. Como validar
1. **Agora, sem configurar nada:** depois do push, o CI deve ficar verde, com o job `backend` instalando o pg_dump 17 e o rclone e rodando os testes do backup sem pular nenhum.
2. **No sistema, como gestor:** aparece a faixa vermelha "Os dados ainda não têm cópia de segurança automática". Como motorista: nada aparece.
3. **Em Actions → Backup → Run workflow:** termina verde, com o aviso "Backup não configurado".
4. **Depois da configuração:** os passos 2.5 do BACKUP.md (backup manual, teste de restauração, faixa sumindo e ensaio completo).

## 9. Situação
**Parcial (🟡).** Toda a parte que não depende das contas do dono está implementada e testada com as ferramentas reais. A fase só fica completa, como pede o prompt master ("backup automatizado e recuperação comprovada"), depois do primeiro backup real e do primeiro teste de restauração real com o Neon e o Drive B.

## 10. Próximo passo
Fazer o push (o CI valida o script de instalação no Linux; o Render aplica a V5, que só cria a tabela `backups`). Quando você tiver tempo, faremos juntos a configuração da §2 do BACKUP.md e o primeiro teste real. Depois disso: **posso seguir para a próxima fase?**
