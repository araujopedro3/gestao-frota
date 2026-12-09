-- Etapa 10.8 (D-057): anexos de comprovantes. Só acrescenta uma tabela; nenhuma tabela existente muda.
-- O arquivo fica no Google Drive da conta A (drive_arquivo_id); aqui ficam só os dados dele.
-- Volta atrás: desligar a função (sem as variáveis DRIVE_* ela some da tela) ou, numa V11, DROP TABLE anexos
-- (os arquivos continuam no Drive).
CREATE TABLE anexos (
    id                UUID PRIMARY KEY,
    viagem_id         UUID          NOT NULL REFERENCES viagens (id),
    despesa_id        UUID REFERENCES despesas (id),
    recebimento_id    UUID REFERENCES recebimentos (id),
    tipo              VARCHAR(40)   NOT NULL,
    tamanho_bytes     INTEGER       NOT NULL,
    sha256            CHAR(64)      NOT NULL,
    nome_original     VARCHAR(200)  NOT NULL,
    drive_arquivo_id  VARCHAR(200)  NOT NULL,
    enviado_por       UUID          NOT NULL REFERENCES usuarios (id),
    enviado_em        TIMESTAMPTZ   NOT NULL,
    removido_em       TIMESTAMPTZ,
    removido_por      UUID REFERENCES usuarios (id),
    motivo_remocao    VARCHAR(500),
    CONSTRAINT anexos_um_alvo CHECK ((despesa_id IS NULL) <> (recebimento_id IS NULL)),
    CONSTRAINT anexos_tipo CHECK (tipo IN ('image/jpeg', 'image/png', 'image/webp', 'application/pdf')),
    CONSTRAINT anexos_tamanho CHECK (tamanho_bytes > 0 AND tamanho_bytes <= 5242880),
    CONSTRAINT anexos_removido CHECK (removido_em IS NULL
        OR (removido_por IS NOT NULL AND length(btrim(motivo_remocao)) >= 5))
);
CREATE INDEX anexos_viagem ON anexos (viagem_id);
CREATE INDEX anexos_despesa ON anexos (despesa_id) WHERE despesa_id IS NOT NULL;
CREATE INDEX anexos_recebimento ON anexos (recebimento_id) WHERE recebimento_id IS NOT NULL;
