-- Fase 4: caminhões, viagens, quilometragem, despesas, recebimentos, histórico e alterações para o pull
-- (docs/MODELO-DADOS.md §2.7–2.12 e §2.14; regras em docs/REGRAS-NEGOCIO.md).
-- As regras ficam no domínio Java; as mais críticas são repetidas aqui como última barreira.

-- Exclusão física é proibida (V11): viagens, despesas e recebimentos são cancelados/estornados, nunca apagados.
CREATE FUNCTION proibir_exclusao() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'A tabela % não aceita exclusão: use cancelamento ou estorno', TG_TABLE_NAME
        USING ERRCODE = 'restrict_violation';
END;
$$;

-- ---------------------------------------------------------------------------------------------------
-- Caminhões (§7.2, regras C1–C5)
CREATE TABLE caminhoes (
    id                  UUID PRIMARY KEY,
    placa               VARCHAR(7)    NOT NULL,
    modelo              VARCHAR(60)   NOT NULL,
    ano                 SMALLINT      NOT NULL,
    capacidade_kg       NUMERIC(12,2) NOT NULL,
    ativo               BOOLEAN       NOT NULL DEFAULT true,
    ultima_km_conhecida INTEGER,
    versao              BIGINT        NOT NULL DEFAULT 0,
    criado_em           TIMESTAMPTZ   NOT NULL,
    atualizado_em       TIMESTAMPTZ   NOT NULL,
    criado_por          UUID REFERENCES usuarios (id),
    atualizado_por      UUID REFERENCES usuarios (id),
    CONSTRAINT caminhoes_placa_unica UNIQUE (placa),
    CONSTRAINT caminhoes_placa_formato CHECK (placa ~ '^[A-Z]{3}[0-9][A-Z0-9][0-9]{2}$'),
    CONSTRAINT caminhoes_ano CHECK (ano >= 1950),
    CONSTRAINT caminhoes_capacidade CHECK (capacidade_kg > 0),
    CONSTRAINT caminhoes_km CHECK (ultima_km_conhecida IS NULL OR ultima_km_conhecida >= 0)
);

-- ---------------------------------------------------------------------------------------------------
-- Viagens (§7.3, regras V1–V14)
CREATE TABLE viagens (
    id                         UUID PRIMARY KEY,
    motorista_id               UUID          NOT NULL REFERENCES usuarios (id),
    caminhao_id                UUID          NOT NULL REFERENCES caminhoes (id),
    cliente                    VARCHAR(120)  NOT NULL,
    origem                     VARCHAR(120)  NOT NULL,
    destino                    VARCHAR(120)  NOT NULL,
    carga                      VARCHAR(120),
    peso_kg                    NUMERIC(12,2),
    valor_frete                NUMERIC(15,2) NOT NULL,
    km_inicial                 INTEGER,
    km_final                   INTEGER,
    data_saida                 DATE,
    data_chegada               DATE,
    iniciado_em                TIMESTAMPTZ,
    finalizado_em              TIMESTAMPTZ,
    iniciado_em_dispositivo    TIMESTAMPTZ,
    finalizado_em_dispositivo  TIMESTAMPTZ,
    iniciado_por               UUID REFERENCES usuarios (id),
    finalizado_por             UUID REFERENCES usuarios (id),
    status                     VARCHAR(12)   NOT NULL,
    observacoes                VARCHAR(1000),
    motivo_cancelamento        VARCHAR(500),
    cancelado_por              UUID REFERENCES usuarios (id),
    cancelado_em               TIMESTAMPTZ,
    versao                     BIGINT        NOT NULL DEFAULT 0,
    criado_em                  TIMESTAMPTZ   NOT NULL,
    atualizado_em              TIMESTAMPTZ   NOT NULL,
    criado_por                 UUID REFERENCES usuarios (id),
    atualizado_por             UUID REFERENCES usuarios (id),
    CONSTRAINT viagens_status CHECK (status IN ('PLANEJADA', 'EM_ANDAMENTO', 'CONCLUIDA', 'CANCELADA')),
    CONSTRAINT viagens_frete CHECK (valor_frete >= 0),
    CONSTRAINT viagens_peso CHECK (peso_kg IS NULL OR peso_kg > 0),
    CONSTRAINT viagens_km CHECK (km_inicial IS NULL OR km_inicial >= 0),
    CONSTRAINT viagens_km_final CHECK (km_final IS NULL OR km_final >= km_inicial),                 -- V1
    CONSTRAINT viagens_datas CHECK (data_chegada IS NULL OR data_chegada >= data_saida),            -- V2
    -- V13: o que cada estado exige
    CONSTRAINT viagens_em_andamento CHECK (status NOT IN ('EM_ANDAMENTO', 'CONCLUIDA')
        OR (km_inicial IS NOT NULL AND data_saida IS NOT NULL AND iniciado_em IS NOT NULL)),
    CONSTRAINT viagens_concluida CHECK (status <> 'CONCLUIDA'
        OR (km_final IS NOT NULL AND data_chegada IS NOT NULL AND finalizado_em IS NOT NULL)),
    -- V12: cancelamento com motivo de pelo menos 5 caracteres, responsável e data
    CONSTRAINT viagens_cancelada CHECK (status <> 'CANCELADA'
        OR (length(btrim(motivo_cancelamento)) >= 5 AND cancelado_por IS NOT NULL AND cancelado_em IS NOT NULL))
);
-- V8 e V9: no máximo uma viagem em andamento por caminhão e por motorista. Duas gravações simultâneas que
-- passem pela validação em Java esbarram aqui (a segunda falha).
CREATE UNIQUE INDEX viagens_um_andamento_por_caminhao ON viagens (caminhao_id) WHERE status = 'EM_ANDAMENTO';
CREATE UNIQUE INDEX viagens_um_andamento_por_motorista ON viagens (motorista_id) WHERE status = 'EM_ANDAMENTO';
CREATE INDEX viagens_data_saida ON viagens (data_saida);
CREATE INDEX viagens_motorista ON viagens (motorista_id, data_saida);
CREATE INDEX viagens_caminhao ON viagens (caminhao_id, data_saida);
CREATE TRIGGER viagens_sem_exclusao BEFORE DELETE ON viagens FOR EACH ROW EXECUTE FUNCTION proibir_exclusao();

-- ---------------------------------------------------------------------------------------------------
-- Leituras de hodômetro (§8.2, regras K1–K5)
CREATE TABLE registros_km (
    id               UUID PRIMARY KEY,
    caminhao_id      UUID        NOT NULL REFERENCES caminhoes (id),
    viagem_id        UUID REFERENCES viagens (id),
    tipo             VARCHAR(10) NOT NULL,
    km               INTEGER     NOT NULL,
    km_esperado      INTEGER,
    divergencia      INTEGER,
    situacao_alerta  VARCHAR(10) NOT NULL,
    justificativa    VARCHAR(500),
    registrado_por   UUID        NOT NULL REFERENCES usuarios (id),
    dispositivo_id   UUID REFERENCES dispositivos (id),
    registrado_em    TIMESTAMPTZ NOT NULL,
    resolvido_por    UUID REFERENCES usuarios (id),
    resolvido_em     TIMESTAMPTZ,
    CONSTRAINT registros_km_tipo CHECK (tipo IN ('INICIAL', 'FINAL', 'CORRECAO')),
    CONSTRAINT registros_km_valor CHECK (km >= 0),
    CONSTRAINT registros_km_situacao CHECK (situacao_alerta IN ('SEM_ALERTA', 'ABERTO', 'ACEITO', 'CORRIGIDO'))
);
CREATE INDEX registros_km_caminhao ON registros_km (caminhao_id, registrado_em);
CREATE INDEX registros_km_alertas_abertos ON registros_km (registrado_em) WHERE situacao_alerta = 'ABERTO';

-- ---------------------------------------------------------------------------------------------------
-- Despesas (§7.4, regras DS1–DS8)
CREATE TABLE despesas (
    id                   UUID PRIMARY KEY,
    viagem_id            UUID          NOT NULL REFERENCES viagens (id),
    categoria            VARCHAR(12)   NOT NULL,
    valor                NUMERIC(15,2) NOT NULL,
    litros               NUMERIC(10,3),
    data                 DATE          NOT NULL,
    descricao            VARCHAR(500),
    ocorrido_em          TIMESTAMPTZ,
    criado_em            TIMESTAMPTZ   NOT NULL,
    criado_por           UUID          NOT NULL REFERENCES usuarios (id),
    atualizado_em        TIMESTAMPTZ   NOT NULL,
    atualizado_por       UUID REFERENCES usuarios (id),
    cancelado_em         TIMESTAMPTZ,
    cancelado_por        UUID REFERENCES usuarios (id),
    motivo_cancelamento  VARCHAR(500),
    versao               BIGINT        NOT NULL DEFAULT 0,
    CONSTRAINT despesas_valor CHECK (valor > 0),                                                     -- DS1
    CONSTRAINT despesas_categoria CHECK (categoria IN ('COMBUSTIVEL', 'PEDAGIO', 'ALIMENTACAO', 'HOSPEDAGEM',
        'MANUTENCAO', 'CHAPA', 'MULTA', 'OUTROS')),                                                  -- DS2
    CONSTRAINT despesas_litros CHECK (litros IS NULL OR (categoria = 'COMBUSTIVEL' AND litros > 0)),  -- DS3
    CONSTRAINT despesas_cancelada CHECK (cancelado_em IS NULL
        OR (cancelado_por IS NOT NULL AND length(btrim(motivo_cancelamento)) >= 5))
);
CREATE INDEX despesas_viagem ON despesas (viagem_id);
CREATE TRIGGER despesas_sem_exclusao BEFORE DELETE ON despesas FOR EACH ROW EXECUTE FUNCTION proibir_exclusao();

-- ---------------------------------------------------------------------------------------------------
-- Recebimentos (§7.5, regras R1–R6)
CREATE TABLE recebimentos (
    id              UUID PRIMARY KEY,
    viagem_id       UUID          NOT NULL REFERENCES viagens (id),
    valor           NUMERIC(15,2) NOT NULL,
    data            DATE          NOT NULL,
    forma           VARCHAR(13)   NOT NULL,
    descricao       VARCHAR(500),
    criado_em       TIMESTAMPTZ   NOT NULL,
    criado_por      UUID          NOT NULL REFERENCES usuarios (id),
    atualizado_em   TIMESTAMPTZ   NOT NULL,
    atualizado_por  UUID REFERENCES usuarios (id),
    cancelado_em    TIMESTAMPTZ,
    cancelado_por   UUID REFERENCES usuarios (id),
    motivo_estorno  VARCHAR(500),
    versao          BIGINT        NOT NULL DEFAULT 0,
    CONSTRAINT recebimentos_valor CHECK (valor > 0),                                                 -- R1
    CONSTRAINT recebimentos_forma CHECK (forma IN ('PIX', 'DINHEIRO', 'TRANSFERENCIA', 'BOLETO', 'CHEQUE',
        'CARTAO', 'OUTRO')),                                                                         -- R2
    CONSTRAINT recebimentos_estorno CHECK (cancelado_em IS NULL
        OR (cancelado_por IS NOT NULL AND length(btrim(motivo_estorno)) >= 5))                       -- R4
);
CREATE INDEX recebimentos_viagem ON recebimentos (viagem_id);
CREATE TRIGGER recebimentos_sem_exclusao BEFORE DELETE ON recebimentos FOR EACH ROW EXECUTE FUNCTION proibir_exclusao();

-- ---------------------------------------------------------------------------------------------------
-- Histórico das viagens (§7.9): só inserção, como a auditoria.
CREATE TABLE historico_viagens (
    id                 UUID PRIMARY KEY,
    viagem_id          UUID        NOT NULL REFERENCES viagens (id),
    evento             VARCHAR(20) NOT NULL,
    detalhes           JSONB,
    visivel_motorista  BOOLEAN     NOT NULL,
    usuario_id         UUID        NOT NULL REFERENCES usuarios (id),
    dispositivo_id     UUID REFERENCES dispositivos (id),
    ocorrido_em        TIMESTAMPTZ NOT NULL,
    CONSTRAINT historico_evento CHECK (evento IN ('CRIADA', 'INICIADA', 'FINALIZADA', 'CANCELADA',
        'MOTORISTA_ALTERADO', 'CAMINHAO_ALTERADO', 'KM_CORRIGIDO', 'FRETE_ALTERADO', 'DADOS_ALTERADOS', 'AVISO'))
);
CREATE INDEX historico_viagem ON historico_viagens (viagem_id, ocorrido_em);
CREATE TRIGGER historico_imutavel BEFORE UPDATE OR DELETE ON historico_viagens
    FOR EACH ROW EXECUTE FUNCTION proibir_alteracao();
CREATE TRIGGER historico_sem_truncate BEFORE TRUNCATE ON historico_viagens
    FOR EACH STATEMENT EXECUTE FUNCTION proibir_alteracao();

-- ---------------------------------------------------------------------------------------------------
-- Alterações para o pull incremental (§7.11, D-014, D-024). O número sai de uma SEQUENCE, mas sempre sob
-- pg_advisory_xact_lock: assim a ordem dos números é a ordem dos commits, e nenhum aparelho "pula" um número.
CREATE SEQUENCE alteracoes_seq;
CREATE TABLE alteracoes (
    seq                    BIGINT PRIMARY KEY,
    entidade               VARCHAR(20) NOT NULL,
    entidade_id            UUID        NOT NULL,
    motorista_id           UUID,
    motorista_anterior_id  UUID,
    registrado_em          TIMESTAMPTZ NOT NULL,
    CONSTRAINT alteracoes_entidade CHECK (entidade IN ('VIAGEM', 'DESPESA', 'RECEBIMENTO', 'CAMINHAO', 'USUARIO',
        'HISTORICO_VIAGEM', 'CONFLITO', 'PENDENCIA'))
);
CREATE INDEX alteracoes_motorista ON alteracoes (motorista_id, seq);
