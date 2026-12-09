-- Fase 8: resultado de cada backup e de cada teste de restauração (docs/BACKUP.md §5).
-- Quem grava é a ferramenta de backup, no GitHub Actions, com o papel backup_frota, que só pode INSERIR aqui
-- (e ler tudo para o pg_dump). O sistema só lê, para mostrar a faixa de aviso ao gestor.
-- A tabela é pequena (duas linhas por dia, no máximo) e não tem dados de negócio.
CREATE TABLE backups (
    id             UUID         PRIMARY KEY DEFAULT gen_random_uuid(),
    tipo           VARCHAR(20)  NOT NULL,
    sucesso        BOOLEAN      NOT NULL,
    -- Início pelo relógio da máquina do Actions; o registro oficial é o do banco (relógio do servidor).
    iniciado_em    TIMESTAMPTZ  NOT NULL,
    registrado_em  TIMESTAMPTZ  NOT NULL DEFAULT now(),
    arquivo        VARCHAR(100),
    bytes          BIGINT,
    -- Etapa em que falhou (validacao, exportacao, envio, ...) e a mensagem, sem segredos.
    etapa          VARCHAR(40),
    mensagem       VARCHAR(500),
    CONSTRAINT backups_tipo CHECK (tipo IN ('BACKUP', 'TESTE_RESTAURACAO')),
    CONSTRAINT backups_falha_com_etapa CHECK (sucesso OR etapa IS NOT NULL)
);
CREATE INDEX backups_recentes ON backups (tipo, registrado_em DESC);

-- O papel do backup é criado À MÃO no Neon (a senha não pode ir para o repositório): docs/BACKUP.md §2.
-- Se ele já existir quando esta migração rodar, recebe a permissão de inserir aqui; senão, o GRANT de lá cobre.
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'backup_frota') THEN
        GRANT INSERT ON backups TO backup_frota;
    END IF;
END
$$;
