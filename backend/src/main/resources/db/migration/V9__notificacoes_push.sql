-- Etapa 10.7 (D-056): notificações Web Push. Só acrescenta duas tabelas; nenhuma tabela existente muda.
-- Volta atrás: desligar o envio (sem as variáveis VAPID nada é gravado nem enviado) ou, numa V10,
-- DROP TABLE notificacoes; DROP TABLE inscricoes_push;

-- Um aparelho (navegador/app instalado) que aceitou receber notificações. O endereço é único por aparelho: se
-- outra pessoa entrar no mesmo aparelho e ativar, a inscrição passa para ela.
CREATE TABLE inscricoes_push (
    id                  UUID PRIMARY KEY,
    usuario_id          UUID          NOT NULL REFERENCES usuarios (id),
    endpoint            VARCHAR(1000) NOT NULL,
    chave_p256dh        VARCHAR(200)  NOT NULL,
    chave_auth          VARCHAR(100)  NOT NULL,
    criada_em           TIMESTAMPTZ   NOT NULL,
    atualizada_em       TIMESTAMPTZ   NOT NULL,
    desativada_em       TIMESTAMPTZ,
    motivo_desativacao  VARCHAR(200),
    CONSTRAINT inscricoes_push_endpoint UNIQUE (endpoint)
);
CREATE INDEX inscricoes_push_ativas ON inscricoes_push (usuario_id) WHERE desativada_em IS NULL;

-- Fila de saída: gravada na MESMA transação do evento (criar, iniciar, finalizar). O envio periódico entrega e
-- marca; se o servidor reiniciar no meio, nada se perde. Sem valores financeiros: o texto aparece na tela bloqueada.
CREATE TABLE notificacoes (
    id                    UUID PRIMARY KEY,
    usuario_id            UUID          NOT NULL REFERENCES usuarios (id),
    tipo                  VARCHAR(30)   NOT NULL,
    viagem_id             UUID REFERENCES viagens (id),
    titulo                VARCHAR(120)  NOT NULL,
    corpo                 VARCHAR(300)  NOT NULL,
    url                   VARCHAR(200)  NOT NULL,
    criada_em             TIMESTAMPTZ   NOT NULL,
    enviada_em            TIMESTAMPTZ,
    tentativas            INTEGER       NOT NULL DEFAULT 0,
    proxima_tentativa_em  TIMESTAMPTZ   NOT NULL,
    ultimo_erro           VARCHAR(300),
    desistida_em          TIMESTAMPTZ
);
CREATE INDEX notificacoes_pendentes ON notificacoes (proxima_tentativa_em)
    WHERE enviada_em IS NULL AND desistida_em IS NULL;
