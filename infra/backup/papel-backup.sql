-- Papel do backup (docs/BACKUP.md §2). Executar UMA vez no SQL Editor do Neon, no banco do sistema,
-- conectado como o dono do banco (neondb_owner).
--
-- Troque SENHA_DO_BACKUP por uma senha gerada na hora (ex.: no PowerShell:
--   [Convert]::ToBase64String((1..24 | % { Get-Random -Max 256 }) -as [byte[]])
-- ) e NÃO salve a senha neste arquivo: ela vai só para o Secret BACKUP_ORIGEM_SENHA do GitHub.
--
-- O que este papel pode fazer:
--   * ler todas as tabelas (pg_read_all_data), para o pg_dump;
--   * inserir na tabela backups, para registrar o resultado (faixa de aviso do gestor).
-- O que ele NÃO pode: alterar ou apagar qualquer dado, criar tabelas, mudar permissões.
-- (O teste BackupIntegracaoTest executa este mesmo arquivo e confere essas permissões.)

CREATE ROLE backup_frota LOGIN PASSWORD 'SENHA_DO_BACKUP';
GRANT pg_read_all_data TO backup_frota;
GRANT INSERT ON backups TO backup_frota;
