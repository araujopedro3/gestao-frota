-- Recuperação manual do ÚNICO gestor que perdeu a senha E os códigos de emergência (D-007; docs/OPERACAO.md §6).
--
-- Use só quando não houver outro gestor ativo (se houver, ele redefine a senha pelo aplicativo).
-- Antes de rodar: troque EMAIL_DO_GESTOR e SENHA_TEMPORARIA abaixo (as duas linhas marcadas com <<<).
-- Rode no SQL Editor do Neon, no banco de produção. Tudo acontece em um único bloco: se algo der errado, nada muda.
--
-- O que o bloco faz:
--   1. confere que o e-mail é de um GESTOR ATIVO (senão, para com erro e não muda nada);
--   2. grava o hash BCrypt da senha temporária (gerado aqui mesmo pelo pgcrypto, com custo 10, o do aplicativo);
--   3. encerra todas as sessões abertas dessa conta (motivo SENHA_ALTERADA);
--   4. libera o limite de tentativas desse e-mail;
--   5. registra a operação na auditoria (operação SENHA_REDEFINIDA, justificativa "Recuperação manual").
-- Depois: entre com a senha temporária, troque-a em "Minha conta" e gere novos códigos de emergência.
-- A senha temporária fica no histórico do SQL Editor; por isso ela precisa ser trocada logo em seguida.

CREATE EXTENSION IF NOT EXISTS pgcrypto;

DO $$
DECLARE
    v_email  text := lower(btrim('EMAIL_DO_GESTOR'));   -- <<< e-mail do gestor
    v_senha  text := 'SENHA_TEMPORARIA';                -- <<< senha temporária (8 a 72 bytes)
    v_id     uuid;
    v_agora  timestamptz := now();
BEGIN
    IF octet_length(v_senha) < 8 OR octet_length(v_senha) > 72 OR v_senha = 'SENHA_TEMPORARIA' THEN
        RAISE EXCEPTION 'Troque SENHA_TEMPORARIA por uma senha de 8 a 72 bytes.';
    END IF;
    SELECT id INTO v_id FROM usuarios WHERE email = v_email AND papel = 'GESTOR' AND ativo;
    IF v_id IS NULL THEN
        RAISE EXCEPTION 'Nenhum gestor ativo com o e-mail %. Nada foi alterado.', v_email;
    END IF;

    UPDATE usuarios
       SET senha_hash = crypt(v_senha, gen_salt('bf', 10)), senha_alterada_em = v_agora,
           atualizado_em = v_agora, atualizado_por = v_id, versao = versao + 1
     WHERE id = v_id;

    UPDATE sessoes SET revogada_em = v_agora, motivo_revogacao = 'SENHA_ALTERADA'
     WHERE usuario_id = v_id AND revogada_em IS NULL;

    DELETE FROM tentativas_login WHERE email = v_email;

    INSERT INTO auditoria (id, usuario_id, entidade, entidade_id, operacao, justificativa, data_servidor)
    VALUES (gen_random_uuid(), v_id, 'USUARIO', v_id, 'SENHA_REDEFINIDA',
            'Recuperação manual no banco (D-007, infra/recuperacao/recuperar-gestor.sql)', v_agora);

    RAISE NOTICE 'Senha temporária gravada para %. Entre e troque a senha agora.', v_email;
END $$;

-- O pgcrypto só foi necessário para gerar o hash; o aplicativo não o usa.
DROP EXTENSION IF EXISTS pgcrypto;
