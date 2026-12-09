-- Fase 6: conflitos de edição offline e tratamento das pendências da frota
-- (docs/SINCRONIZACAO.md §6 e §7, MODELO-DADOS.md §2.15 e §2.16).

-- ---------------------------------------------------------------------------------------------------
-- Conflitos: um por CAMPO em que duas pontas pediram valores diferentes a partir da mesma base.
-- Os valores ficam em JSONB (texto no formato da API, ou null) para guardar qualquer tipo de campo.
-- ---------------------------------------------------------------------------------------------------
CREATE TABLE conflitos (
    id                     UUID PRIMARY KEY,
    entidade               VARCHAR(20)  NOT NULL,
    entidade_id            UUID         NOT NULL,
    -- A viagem do conflito (a própria ou a da despesa): contexto para a tela e para o filtro por viagem.
    viagem_id              UUID         NOT NULL REFERENCES viagens (id),
    campo                  VARCHAR(30)  NOT NULL,
    valor_base             JSONB,
    valor_servidor         JSONB,
    valor_proposto         JSONB,
    -- A operação do aparelho que trouxe a proposta (operacoes_processadas.operacao_id de proposto_por).
    operacao_id            UUID         NOT NULL,
    proposto_por           UUID         NOT NULL REFERENCES usuarios (id),
    dispositivo_id         UUID         NOT NULL REFERENCES dispositivos (id),
    -- Quem tinha gravado por último o valor que estava no servidor quando o conflito apareceu.
    servidor_alterado_por  UUID REFERENCES usuarios (id),
    servidor_alterado_em   TIMESTAMPTZ,
    situacao               VARCHAR(10)  NOT NULL DEFAULT 'ABERTO',
    resolucao              VARCHAR(20),
    valor_final            JSONB,
    resolvido_por          UUID REFERENCES usuarios (id),
    resolvido_em           TIMESTAMPTZ,
    justificativa          VARCHAR(500),
    criado_em              TIMESTAMPTZ  NOT NULL,
    CONSTRAINT conflitos_entidade CHECK (entidade IN ('VIAGEM', 'DESPESA')),
    CONSTRAINT conflitos_situacao CHECK (situacao IN ('ABERTO', 'RESOLVIDO')),
    CONSTRAINT conflitos_resolucao CHECK (resolucao IN ('MANTER_SERVIDOR', 'APLICAR_PROPOSTO', 'VALOR_MANUAL')),
    -- Resolvido ⇔ tem resolução, autor, data e justificativa. Aberto ⇔ nada disso.
    CONSTRAINT conflitos_resolvido_completo CHECK (
        (situacao = 'ABERTO' AND resolucao IS NULL AND resolvido_por IS NULL AND resolvido_em IS NULL
            AND justificativa IS NULL AND valor_final IS NULL)
        OR (situacao = 'RESOLVIDO' AND resolucao IS NOT NULL AND resolvido_por IS NOT NULL
            AND resolvido_em IS NOT NULL AND justificativa IS NOT NULL))
);

CREATE INDEX conflitos_abertos ON conflitos (criado_em) WHERE situacao = 'ABERTO';
CREATE INDEX conflitos_viagem ON conflitos (viagem_id);

-- Um conflito só muda UMA vez: de ABERTO para RESOLVIDO, mexendo só nas colunas da resolução. Nunca se apaga.
CREATE FUNCTION conflitos_so_resolucao() RETURNS trigger
LANGUAGE plpgsql AS $$
DECLARE
    colunas_da_resolucao TEXT[] := ARRAY['situacao', 'resolucao', 'valor_final', 'resolvido_por', 'resolvido_em',
                                         'justificativa'];
BEGIN
    IF OLD.situacao <> 'ABERTO'
       OR (to_jsonb(NEW) - colunas_da_resolucao) IS DISTINCT FROM (to_jsonb(OLD) - colunas_da_resolucao) THEN
        RAISE EXCEPTION 'conflitos: só um conflito aberto pode ser resolvido, e só nas colunas da resolução'
            USING ERRCODE = 'restrict_violation';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER conflitos_resolucao_unica BEFORE UPDATE ON conflitos
    FOR EACH ROW EXECUTE FUNCTION conflitos_so_resolucao();
CREATE TRIGGER conflitos_sem_delete BEFORE DELETE ON conflitos
    FOR EACH ROW EXECUTE FUNCTION proibir_alteracao();

-- ---------------------------------------------------------------------------------------------------
-- Pendências da frota: como o gestor tratou uma operação recusada de um motorista (§7).
-- ---------------------------------------------------------------------------------------------------
ALTER TABLE operacoes_processadas
    ADD COLUMN tratada_em               TIMESTAMPTZ,
    ADD COLUMN tratada_por              UUID REFERENCES usuarios (id),
    ADD COLUMN tratamento               VARCHAR(30),
    ADD COLUMN justificativa_tratamento VARCHAR(500),
    ADD CONSTRAINT operacoes_processadas_tratamento CHECK (tratamento IN ('LANCADA_COMO_ADMINISTRATIVA', 'ARQUIVADA')),
    ADD CONSTRAINT operacoes_processadas_tratada_completa CHECK (
        (tratada_em IS NULL AND tratada_por IS NULL AND tratamento IS NULL AND justificativa_tratamento IS NULL)
        OR (tratada_em IS NOT NULL AND tratada_por IS NOT NULL AND tratamento IS NOT NULL
            AND justificativa_tratamento IS NOT NULL AND status_processamento = 'REJEITADA'));

-- O gatilho da Fase 5 proibia qualquer UPDATE. Agora só uma coisa pode mudar, e uma única vez: o tratamento de
-- uma recusa. A resposta guardada (que o reenvio repete) e todo o resto continuam imutáveis.
DROP TRIGGER operacoes_processadas_imutavel ON operacoes_processadas;

CREATE FUNCTION operacoes_processadas_so_tratamento() RETURNS trigger
LANGUAGE plpgsql AS $$
DECLARE
    colunas_do_tratamento TEXT[] := ARRAY['tratada_em', 'tratada_por', 'tratamento', 'justificativa_tratamento'];
BEGIN
    IF OLD.tratada_em IS NOT NULL
       OR (to_jsonb(NEW) - colunas_do_tratamento) IS DISTINCT FROM (to_jsonb(OLD) - colunas_do_tratamento) THEN
        RAISE EXCEPTION 'operacoes_processadas: só o tratamento de uma recusa pode ser gravado, uma vez'
            USING ERRCODE = 'restrict_violation';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER operacoes_processadas_tratamento_unico BEFORE UPDATE ON operacoes_processadas
    FOR EACH ROW EXECUTE FUNCTION operacoes_processadas_so_tratamento();
CREATE TRIGGER operacoes_processadas_sem_delete BEFORE DELETE ON operacoes_processadas
    FOR EACH ROW EXECUTE FUNCTION proibir_alteracao();

CREATE INDEX operacoes_processadas_pendentes ON operacoes_processadas (processado_em)
    WHERE status_processamento = 'REJEITADA' AND tratada_em IS NULL;
