-- POC da Fase 1: tabela descartável, só para exercitar Flyway e Hibernate.
CREATE TABLE poc_registro (
    id        UUID PRIMARY KEY,
    valor     NUMERIC(15, 2) NOT NULL CHECK (valor > 0),
    criado_em TIMESTAMPTZ    NOT NULL,
    versao    BIGINT         NOT NULL DEFAULT 0
);
