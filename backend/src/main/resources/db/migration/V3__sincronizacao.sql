-- Fase 5: registro das operações enviadas pelos aparelhos (docs/SINCRONIZACAO.md §3.3, MODELO-DADOS.md §2.15).
--
-- É a base da idempotência: a operação e a linha desta tabela são gravadas na MESMA transação. Reenviar a mesma
-- operação (mesmo usuário + mesmo operacao_id) encontra esta linha e recebe o resultado guardado, sem executar
-- nada de novo. O índice único resolve também o caso de duas requisições com a mesma operação ao mesmo tempo.

CREATE TABLE operacoes_processadas (
    id                    UUID PRIMARY KEY,
    usuario_id            UUID         NOT NULL REFERENCES usuarios (id),
    dispositivo_id        UUID         NOT NULL REFERENCES dispositivos (id),
    operacao_id           UUID         NOT NULL,
    tipo_operacao         VARCHAR(30)  NOT NULL,
    entidade              VARCHAR(20)  NOT NULL,
    entidade_id           UUID         NOT NULL,
    hash_operacao         BYTEA        NOT NULL,
    status_processamento  VARCHAR(10)  NOT NULL,
    resultado             JSONB        NOT NULL,
    codigo_erro           VARCHAR(40),
    mensagem_erro         VARCHAR(500),
    -- Conteúdo da operação, guardado só quando recusada: alimenta a lista "Pendências da frota" (Fase 6).
    dados                 JSONB,
    criado_em_dispositivo TIMESTAMPTZ,
    processado_em         TIMESTAMPTZ  NOT NULL,
    CONSTRAINT operacoes_processadas_unica UNIQUE (usuario_id, operacao_id),
    CONSTRAINT operacoes_processadas_status CHECK (status_processamento IN ('ACEITA', 'REJEITADA', 'CONFLITO')),
    CONSTRAINT operacoes_processadas_hash CHECK (octet_length(hash_operacao) = 32),
    CONSTRAINT operacoes_processadas_dados_so_recusada CHECK (dados IS NULL OR status_processamento <> 'ACEITA')
);

CREATE INDEX operacoes_processadas_recusadas ON operacoes_processadas (processado_em)
    WHERE status_processamento = 'REJEITADA';

-- Registro do que já aconteceu: não se altera nem se apaga.
CREATE TRIGGER operacoes_processadas_imutavel
    BEFORE UPDATE OR DELETE ON operacoes_processadas
    FOR EACH ROW EXECUTE FUNCTION proibir_alteracao();
