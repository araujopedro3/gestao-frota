-- Fase 10, etapa 10.1 (aprovada em 09/12/2026): observação de quem finaliza a viagem.
-- Separada de viagens.observacoes, que é do gestor (editável e com conflito na sincronização).
-- Coluna opcional e sem DEFAULT: o PostgreSQL só altera o catálogo, sem reescrever a tabela. Viagens antigas
-- ficam com NULL ("sem observação"). Voltar atrás: publicar a versão anterior; a coluna pode ficar (o Hibernate
-- só valida as colunas que mapeia). NÃO apagar a coluna: perderia as observações.
ALTER TABLE viagens ADD COLUMN observacoes_finalizacao VARCHAR(1000);
