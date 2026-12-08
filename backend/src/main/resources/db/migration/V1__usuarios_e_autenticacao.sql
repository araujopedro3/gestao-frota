-- Fase 3: usuários, autenticação, aparelhos e auditoria (docs/MODELO-DADOS.md §2.1–2.6 e §2.13).
-- Convenções: UUID gerado pela aplicação; instantes em TIMESTAMPTZ pelo relógio do servidor.

-- Gatilho genérico: tabelas de registro histórico não aceitam alteração nem exclusão (§7.8, §8.1.11).
CREATE FUNCTION proibir_alteracao() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'A tabela % não aceita %: registros históricos são imutáveis', TG_TABLE_NAME, TG_OP
        USING ERRCODE = 'restrict_violation';
END;
$$;

-- ---------------------------------------------------------------------------------------------------
-- Usuários (§7.1). O e-mail chega normalizado pela aplicação; o CHECK garante que nada escape disso.
CREATE TABLE usuarios (
    id                UUID PRIMARY KEY,
    nome              VARCHAR(120) NOT NULL,
    email             VARCHAR(254) NOT NULL,
    senha_hash        VARCHAR(100) NOT NULL,
    telefone          VARCHAR(20),
    papel             VARCHAR(10)  NOT NULL,
    ativo             BOOLEAN      NOT NULL DEFAULT false,
    aprovado_em       TIMESTAMPTZ,
    aprovado_por      UUID REFERENCES usuarios (id),
    desativado_em     TIMESTAMPTZ,
    desativado_por    UUID REFERENCES usuarios (id),
    senha_alterada_em TIMESTAMPTZ  NOT NULL,
    versao            BIGINT       NOT NULL DEFAULT 0,
    criado_em         TIMESTAMPTZ  NOT NULL,
    atualizado_em     TIMESTAMPTZ  NOT NULL,
    criado_por        UUID REFERENCES usuarios (id),
    atualizado_por    UUID REFERENCES usuarios (id),
    CONSTRAINT usuarios_email_unico UNIQUE (email),
    CONSTRAINT usuarios_email_normalizado CHECK (email = lower(btrim(email))),
    CONSTRAINT usuarios_papel CHECK (papel IN ('GESTOR', 'MOTORISTA'))
);

-- Linha única com o controle do primeiro gestor (regra U2) e a época da sincronização (§4.4 de SINCRONIZACAO.md).
CREATE TABLE sistema (
    id                  SMALLINT PRIMARY KEY CHECK (id = 1),
    gestor_inicial_id   UUID REFERENCES usuarios (id),
    inicializado_em     TIMESTAMPTZ,
    epoca_sincronizacao UUID NOT NULL
);
INSERT INTO sistema (id, epoca_sincronizacao) VALUES (1, gen_random_uuid());

-- ---------------------------------------------------------------------------------------------------
-- Aparelhos (§7.6). O identificador é um UUID gerado pelo aplicativo, não um dado do hardware.
CREATE TABLE dispositivos (
    id                        UUID PRIMARY KEY,
    usuario_id                UUID        NOT NULL REFERENCES usuarios (id),
    identificador_dispositivo UUID        NOT NULL,
    nome                      VARCHAR(60) NOT NULL,
    plataforma                VARCHAR(10) NOT NULL,
    ultima_sincronizacao      TIMESTAMPTZ,
    ativo                     BOOLEAN     NOT NULL DEFAULT true,
    revogado_em               TIMESTAMPTZ,
    revogado_por              UUID REFERENCES usuarios (id),
    criado_em                 TIMESTAMPTZ NOT NULL,
    CONSTRAINT dispositivos_unico_por_usuario UNIQUE (usuario_id, identificador_dispositivo),
    CONSTRAINT dispositivos_plataforma CHECK (plataforma IN ('ANDROID', 'IOS', 'DESKTOP', 'OUTRA'))
);

-- Sessões (D-006): só o hash SHA-256 dos tokens é guardado.
CREATE TABLE sessoes (
    id                      UUID PRIMARY KEY,
    usuario_id              UUID        NOT NULL REFERENCES usuarios (id),
    dispositivo_id          UUID        NOT NULL REFERENCES dispositivos (id),
    token_acesso_hash       BYTEA       NOT NULL,
    acesso_expira_em        TIMESTAMPTZ NOT NULL,
    token_renovacao_hash    BYTEA       NOT NULL,
    renovacao_anterior_hash BYTEA,
    renovado_em             TIMESTAMPTZ,
    renovacao_expira_em     TIMESTAMPTZ NOT NULL,
    criada_em               TIMESTAMPTZ NOT NULL,
    ultimo_uso_em           TIMESTAMPTZ NOT NULL,
    revogada_em             TIMESTAMPTZ,
    motivo_revogacao        VARCHAR(30),
    CONSTRAINT sessoes_acesso_unico UNIQUE (token_acesso_hash),
    CONSTRAINT sessoes_renovacao_unica UNIQUE (token_renovacao_hash),
    CONSTRAINT sessoes_motivo CHECK (motivo_revogacao IN ('LOGOUT', 'NOVO_LOGIN', 'REUSO_DETECTADO',
        'USUARIO_DESATIVADO', 'DISPOSITIVO_REVOGADO', 'SENHA_ALTERADA', 'ENCERRADA_PELO_USUARIO'))
);
CREATE INDEX sessoes_usuario ON sessoes (usuario_id) WHERE revogada_em IS NULL;
CREATE INDEX sessoes_renovacao_anterior ON sessoes (renovacao_anterior_hash) WHERE renovacao_anterior_hash IS NOT NULL;

-- Limite de tentativas (D-020): login, redefinição de senha e cadastro. Apagado após 24 h.
CREATE TABLE tentativas_login (
    id          UUID PRIMARY KEY,
    tipo        VARCHAR(12)  NOT NULL,
    email       VARCHAR(254),
    ip_prefixo  VARCHAR(64)  NOT NULL,
    sucesso     BOOLEAN      NOT NULL,
    ocorrido_em TIMESTAMPTZ  NOT NULL,
    CONSTRAINT tentativas_tipo CHECK (tipo IN ('LOGIN', 'REDEFINICAO', 'CADASTRO'))
);
CREATE INDEX tentativas_email ON tentativas_login (tipo, email, ocorrido_em);
CREATE INDEX tentativas_ip ON tentativas_login (tipo, ip_prefixo, ocorrido_em);
CREATE INDEX tentativas_ocorrido ON tentativas_login (ocorrido_em);

-- Códigos de redefinição de senha (D-007): só o hash é guardado.
CREATE TABLE codigos_redefinicao (
    id          UUID PRIMARY KEY,
    usuario_id  UUID        NOT NULL REFERENCES usuarios (id),
    codigo_hash BYTEA       NOT NULL,
    tipo        VARCHAR(12) NOT NULL,
    expira_em   TIMESTAMPTZ,
    usado_em    TIMESTAMPTZ,
    invalidado_em TIMESTAMPTZ,
    criado_por  UUID REFERENCES usuarios (id),
    criado_em   TIMESTAMPTZ NOT NULL,
    CONSTRAINT codigos_tipo CHECK (tipo IN ('REDEFINICAO', 'EMERGENCIA')),
    CONSTRAINT codigos_validade CHECK (tipo = 'EMERGENCIA' OR expira_em IS NOT NULL)
);
CREATE INDEX codigos_usuario_validos ON codigos_redefinicao (usuario_id) WHERE usado_em IS NULL AND invalidado_em IS NULL;

-- ---------------------------------------------------------------------------------------------------
-- Auditoria (§7.8): somente inserção.
CREATE TABLE auditoria (
    id                  UUID PRIMARY KEY,
    usuario_id          UUID REFERENCES usuarios (id),
    dispositivo_id      UUID REFERENCES dispositivos (id),
    entidade            VARCHAR(30)  NOT NULL,
    entidade_id         UUID         NOT NULL,
    operacao            VARCHAR(40)  NOT NULL,
    valores_anteriores  JSONB,
    valores_posteriores JSONB,
    justificativa       VARCHAR(500),
    data_servidor       TIMESTAMPTZ  NOT NULL
);
CREATE INDEX auditoria_entidade ON auditoria (entidade, entidade_id);
CREATE INDEX auditoria_usuario ON auditoria (usuario_id, data_servidor);
CREATE INDEX auditoria_data ON auditoria (data_servidor);

CREATE TRIGGER auditoria_imutavel BEFORE UPDATE OR DELETE ON auditoria
    FOR EACH ROW EXECUTE FUNCTION proibir_alteracao();
-- O gatilho por linha não pega TRUNCATE (nem um TRUNCATE ... CASCADE vindo de usuarios); este, por instrução, pega.
CREATE TRIGGER auditoria_sem_truncate BEFORE TRUNCATE ON auditoria
    FOR EACH STATEMENT EXECUTE FUNCTION proibir_alteracao();
