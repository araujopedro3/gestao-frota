-- Fase 10, etapa 10.2 (aprovada em 09/12/2026).
-- 1. Categorias novas "Troca de peças" e "Reparos". As 8 atuais continuam; nenhuma linha muda.
--    Códigos curtos: a coluna tem 12 caracteres (TROCA_DE_PECAS não caberia).
-- 2. Responsável pela multa: um usuário já cadastrado (sem tabela de funcionários). Opcional (as multas antigas
--    não têm) e só em multa.
-- Voltar atrás: seguro só ANTES de alguma despesa usar TROCA_PECAS ou REPARO (a versão anterior não conhece essas
-- categorias). Depois disso, só correção para a frente; nunca apagar nem trocar a categoria das despesas.
ALTER TABLE despesas DROP CONSTRAINT despesas_categoria;
ALTER TABLE despesas ADD CONSTRAINT despesas_categoria CHECK (categoria IN ('COMBUSTIVEL', 'PEDAGIO',
    'ALIMENTACAO', 'HOSPEDAGEM', 'MANUTENCAO', 'CHAPA', 'MULTA', 'OUTROS', 'TROCA_PECAS', 'REPARO'));

ALTER TABLE despesas ADD COLUMN responsavel_id UUID REFERENCES usuarios (id);
ALTER TABLE despesas ADD CONSTRAINT despesas_responsavel CHECK (responsavel_id IS NULL OR categoria = 'MULTA');
