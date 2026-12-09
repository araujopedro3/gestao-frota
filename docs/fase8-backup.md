# Fase 8 — Backup: o pedido do usuário adaptado ao ambiente (análise de 09/12/2026)

O usuário entregou um prompt de backup automático, cifrado e verificável, o mesmo método já usado no Sistema-Loja (`../sistema-gestao-loja-roupas/docs/BACKUP.md`). Este documento confere esse método com o ambiente do gestao-frota e propõe as adaptações. **Não é o plano aprovado:** o plano da Fase 8 será apresentado e aprovado no início dela.

> **Atualização (09/12/2026, plano aprovado):** o que foi implementado está em [BACKUP.md](BACKUP.md) e nas decisões D-039 a D-042. Diferenças em relação a esta análise: a etapa `Arquivos/` **não** foi escrita agora (decisão F: sem anexos até a Fase 10); um único papel `backup_frota` lê tudo e insere em `backups` (em vez de dois papéis); a restauração de verdade só acontece num banco vazio (D-040); não há trava em arquivo nem `copia-local` (o `concurrency` do Actions e o disparo manual do workflow fazem esses papéis).

## 1. Informações do sistema (confirmadas no projeto)

| Item | gestao-frota |
|---|---|
| Linguagem e framework | Java 21, Spring Boot 4.2 |
| Banco | PostgreSQL 17 no **Neon** (gerenciado, plano gratuito) |
| Arquivos de usuários | Ainda não existem. Os anexos são da Fase 10 e, pela proposta do usuário, ficariam num Google Drive (conta A) |
| Onde roda | **Render gratuito**: contêiner Docker sem disco permanente, que dorme sem uso e não tem cron gratuito |
| Nuvem dos backups | Google Drive de **outra conta** (conta B), separada da conta dos anexos |
| Repositório | GitHub **privado**: registros do Actions privados, 2.000 minutos por mês grátis |

## 2. O que muda em relação ao método do Sistema-Loja

| Etapa do método | Sistema-Loja (PC Windows) | Adaptação no gestao-frota |
|---|---|---|
| Onde roda e agendamento | Agendador de Tarefas, 02:00 | **GitHub Actions** agendado para 05:00 UTC (02:00 em Brasília, que não tem horário de verão). O Render não serve: dorme, não tem cron gratuito e apaga o disco. Riscos: o GitHub pode atrasar o horário, e desliga agendamentos de repositório sem atividade por 60 dias; o aviso de 36 h (etapa 10) cobre os dois casos |
| Trava contra duas execuções | Arquivo de trava | `concurrency` do workflow. Um disparo manual com outro em andamento sai com o código 3 |
| Espaço em disco (3×) | Disco do PC | O executor do Actions tem cerca de 14 GB; a checagem continua |
| Exportação consistente | `mysqldump --single-transaction` | `pg_dump` 17 (mesma versão do Neon), que já lê um instantâneo consistente com o sistema funcionando. Usuário **só leitura**: um papel `backup_leitura` com `pg_read_all_data`, criado no Neon (não por migração, porque a senha não pode ir para o repositório) |
| Pacote, manifesto e criptografia | Java: ZIP + manifesto + AES-256-GCM em blocos de 1 MiB | **Reaproveitar o desenho e o código da loja** (`Cripto`, `Pacote`, `Retencao`…), trocando o MySQL pelo PostgreSQL. Linhas por tabela via `pg_class`/`count(*)` |
| Arquivos de usuários | Fotos no disco, cifradas e enviadas uma vez para `Arquivos/` | Os anexos estariam no **Drive A**. O backup copia cada anexo novo, cifrado, para `Arquivos/` do **Drive B**, uma única vez (anexos não mudam depois de gravados), e confere presença e tamanho a cada execução. Até a Fase 10 não há anexos; a etapa existe, mas fica vazia |
| Envio seguro | rclone, `.parcial`, hash, renomear | Igual. rclone com escopo `drive.file`: só enxerga o que ele mesmo criou |
| Verificação real | Baixar, decifrar, validar | Igual |
| Rotação e retenção | 7 diários, 4 semanais, 6 mensais | Igual |
| Registro e alertas | Linha JSON por etapa, faixa vermelha, webhook | Linhas JSON no registro do Actions. Falha manda **e-mail automático** do GitHub para o dono do repositório. Para a faixa no sistema, o workflow grava o resultado numa tabela `backups` com um papel que **só** pode inserir nela; o gestor vê a faixa se o último backup falhou ou tem mais de 36 h |
| Teste mensal de restauração | No PC da loja | No Actions, com um PostgreSQL 17 temporário (contêiner de serviço) apagado no fim. Confere hashes e regras de consistência do negócio (totais da viagem = soma das despesas e recebimentos válidos; nenhuma viagem concluída sem KM; sequência de alterações contínua) |
| Restaurar de verdade | Comando no PC | Comando local (Docker no PC do usuário) ou disparo manual com confirmação digitada. Antes, uma cópia cifrada do estado atual. Camada extra, que não substitui o backup: o Neon também restaura para um instante recente dentro da janela do plano gratuito |
| `copia-local` antes de atualizar | Antes de instalar versão nova | Disparo manual do workflow antes de uma publicação com migração arriscada |
| Chave | Arquivo com permissão só do dono | Gerada localmente pelo comando `gerar-chave`, num arquivo fora do repositório. O usuário cola no **Secret do GitHub** (nunca no chat) e guarda no gerenciador de senhas e em papel. Sem a chave, os backups ficam ilegíveis para sempre |
| Credencial do Drive B | `rclone config` no PC | `rclone authorize "drive"` no PC do usuário; a configuração gerada vira Secret do GitHub. Recomendado um client ID próprio, gratuito, porque o compartilhado do rclone tem limite apertado |

## 3. O que o backup NÃO inclui (a documentar em `docs/BACKUP.md`)

- Variáveis de ambiente do Render e Secrets do GitHub.
- Os papéis e senhas do Neon.
- A própria chave de backup.
- As credenciais do Drive A.
- O código, que já está no GitHub.

## 4. Sobre os anexos no Drive (pergunta do usuário em 09/12/2026)

É viável e gratuito, mas o Drive passa a ser o **armazenamento principal**, e não só o backup como no Sistema-Loja. Pontos a decidir na Fase 10:

- **Credencial:**
  - Conta Google pessoal: OAuth com *refresh token* da conta A, guardado como variável secreta no Render.
  - Uma "conta de serviço" do Google não serve para isso: ela não tem espaço próprio no Meu Drive.
  - O app OAuth precisa estar "em produção" no Google Cloud. Em modo de teste, o token expira em 7 dias.
  - Escopo `drive.file`: o sistema só vê os arquivos que ele mesmo criou.
- **Espaço:** 15 GB, compartilhados com o Gmail da conta A. Fotos reduzidas no celular antes do envio (cerca de 300 KB cada) aguentam dezenas de milhares de comprovantes.
- **Acesso:**
  - O arquivo nunca é público. Quem vê passa pelo servidor, que confere o papel.
  - O motorista nunca recebe comprovante de recebimento.
  - O original no Drive A fica legível (pasta privada da conta), o que ajuda se o sistema sair do ar. A cópia no Drive B é cifrada.
- **Offline:** a foto tirada sem sinal fica no aparelho (IndexedDB) e sobe junto com a fila, quando a conexão voltar.
- **Alternativas descartadas:**
  - o disco do Render (apagado a cada publicação);
  - o próprio banco Neon (0,5 GB no gratuito, e incharia cada backup).
