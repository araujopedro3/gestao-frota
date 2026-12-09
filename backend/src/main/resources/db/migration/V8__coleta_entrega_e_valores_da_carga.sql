-- Fase 10, etapa 10.3 (aprovada em 09/12/2026). Só acrescenta colunas opcionais; nenhuma linha muda.
-- origem e destino continuam como "Cidade/UF" (Painel, Excel e sugestões de cidade não mudam).
-- Coleta e entrega: empresa ou local, endereço e informações adicionais (gestor e motorista veem).
ALTER TABLE viagens ADD COLUMN coleta_local VARCHAR(120);
ALTER TABLE viagens ADD COLUMN coleta_endereco VARCHAR(200);
ALTER TABLE viagens ADD COLUMN coleta_info VARCHAR(500);
ALTER TABLE viagens ADD COLUMN entrega_local VARCHAR(120);
ALTER TABLE viagens ADD COLUMN entrega_endereco VARCHAR(200);
ALTER TABLE viagens ADD COLUMN entrega_info VARCHAR(500);
-- Data prevista de ENTREGA (decisão do dono).
ALTER TABLE viagens ADD COLUMN data_prevista_entrega DATE;
-- Só o gestor vê. Informativos: não entram no lucro nem no "a receber" (decisão do dono).
ALTER TABLE viagens ADD COLUMN valor_carga NUMERIC(15,2);
ALTER TABLE viagens ADD COLUMN outros_valores NUMERIC(15,2);
ALTER TABLE viagens ADD COLUMN outros_valores_descricao VARCHAR(500);
ALTER TABLE viagens ADD CONSTRAINT viagens_valor_carga CHECK (valor_carga IS NULL OR valor_carga >= 0);
ALTER TABLE viagens ADD CONSTRAINT viagens_outros_valores CHECK (outros_valores IS NULL OR outros_valores >= 0);
-- Volta atrás: a versão anterior ignora estas colunas; nada precisa ser desfeito.
