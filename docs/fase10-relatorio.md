# Fase 10 — Evoluções: relatório por etapa

Plano aprovado em 09/12/2026 com a ordem das etapas e as recomendações A a F:
- **A:** o motorista passa a ver todas as despesas da viagem;
- **B:** "viagens pendentes" significa as planejadas;
- **C:** as capturas do Sistema-Loja chegam na 10.5;
- **D:** glassmorphism só em telas grandes;
- **E:** Web Push sem biblioteca nova;
- **F:** sem APK por enquanto.

O pedido original, já filtrado, está em [fase10-atualizacao.md](fase10-atualizacao.md).

| Etapa | Conteúdo | Situação |
|---|---|---|
| 10.1 | Menu sanduíche; observação e lembrete na finalização | ✅ Publicada e aprovada pelo usuário em 09/12/2026, depois de testada |
| 10.2 | Categorias novas; multa com responsável | ✅ Publicada e aprovada pelo usuário em 09/12/2026 |
| 10.3 | Coleta e destino detalhados; valor da carga | ✅ Publicada e aprovada pelo usuário em 09/12/2026 |
| 10.4 | Despesas visíveis ao motorista; consumo médio | ✅ Publicada e aprovada pelo usuário em 09/12/2026 |
| 10.5 | Identidade visual e logo | ✅ Publicada; testada pelo dono no celular em 09/12/2026 (com os ajustes de cor e do login) |
| 10.6 | Comprovante PDF e Excel da viagem | ✅ Publicada (d21cd13). Sem teste específico do dono registrado: ver "Não testado" no fechamento |
| 10.7 | Notificações (Web Push) | ✅ Publicada; VAPID configurado e aviso recebido no celular do dono em 09/12/2026 |
| 10.8 | Anexos no Google Drive | ✅ 10.8a e 10.8b publicadas; Drive A configurado; câmera, PDF e modo avião testados pelo dono em 09/12/2026 |

---

## Etapa 10.1 — Menu sanduíche e finalização

### 1. Feito
- **Menu sanduíche** (`MenuPrincipal`), com Alertas de KM, Minha conta e Sair:
  - no celular do gestor, as 6 abas entram no menu, e os contadores escondidos aparecem no botão;
  - o motorista mantém as 2 abas à vista;
  - o menu fecha ao trocar de tela, com Esc e ao tocar fora;
  - o botão informa se o menu está aberto (`aria-expanded`), e o foco volta ao botão.
- **Observação da chegada:**
  - migração V6, aprovada antes da implementação: coluna `viagens.observacoes_finalizacao`;
  - escrita pelo motorista, online ou offline pela fila, e pelo gestor ao finalizar em nome do motorista;
  - aparece nas fichas dos dois como "Na chegada: …".
- **Lembrete antes de finalizar:**
  - resumo do que foi lançado, por exemplo "Você lançou 2 despesas, 1 delas abastecimento (310,5 L). Faltou alguma?";
  - avisa quando falta abastecimento ou quando falta a quantidade de litros;
  - para o motorista, o botão "Lançar o que faltou" abre a despesa sem perder o KM já digitado.

### 2. Arquivos
- **Back-end:**
  - `db/migration/V6__observacao_da_finalizacao.sql`;
  - `Viagem` (campo e `finalizar` com a observação);
  - `ExecucaoDeViagens` (`Transicao` com `observacao` e um construtor curto para o início);
  - `ConsultaDeViagens`, `ViagemDtos`, `ViagensParaSincronizacao` (pull do motorista);
  - os dois controllers de viagem;
  - `EnvioDeOperacoes` (campo `observacao` na operação `FINALIZAR_VIAGEM`).
- **Testes do back-end:** `ViagensIntegracaoTest` (chaves do contrato atualizadas de propósito e mais 2 testes) e `SincronizacaoIntegracaoTest` (mais 2).
- **Front-end:**
  - novos: `componentes/MenuPrincipal.tsx` (+ teste), `componentes/LembreteDeFinalizacao.tsx`, `servicos/finalizacao.ts` (+ teste);
  - alterados: `Casca.tsx`, `ViagemDoMotorista.tsx` (+ teste), `FichaViagem.tsx`, `operacao.ts`, `operacoes.ts`, `visao.ts`, `visaoGestor.ts`.
- **Documentação:** API.md, SINCRONIZACAO.md, MODELO-DADOS.md, DECISOES.md (D-048), ROADMAP.md e este relatório.

### 3. Decisões
D-048. O ponto mais importante foi **não reaproveitar** o campo `observacoes`. Ele é do gestor e a sincronização o trata como campo com conflito. Se o motorista escrevesse nele, o texto do gestor seria sobrescrito e cada chegada viraria um conflito falso.

### 4. Testes (com evidência)

| O quê | Resultado |
|---|---|
| `./mvnw verify` (com os testes de backup reais) | **159 testes, 0 falhas, 0 pulados** (eram 155) |
| `npm test` / build / oxlint | **107 testes**, build e lint sem erros |
| Migração V6 num banco real | O Flyway aplicou V1 a V6 no PostgreSQL local; o servidor subiu |
| Chromium, sistema completo local (390 px e 1280 px) | **Motorista no celular:** abas visíveis; o menu tem Minha conta e Sair; o lembrete mostra "2 despesas, 1 delas abastecimento". **Gestor no celular:** abas escondidas; o menu tem as 8 opções. **Gestor no computador:** abas visíveis; o menu tem 3 opções; o formulário tem a observação e o lembrete |

O que os testes novos cobrem:
- observação offline aceita e sem espaços nas pontas;
- repetição da finalização mantém a primeira observação;
- os dois papéis veem a observação, e o campo do gestor continua intacto;
- a observação vai para o histórico do gestor;
- finalização sem observação continua valendo (aparelho com a versão antiga);
- mais de 1.000 caracteres → 400 `TEXTO_LONGO`;
- gestor finaliza em nome do motorista com observação;
- regras do lembrete (canceladas ignoradas, concordância, litros com casa decimal);
- menu: abrir, fechar ao navegar, Esc com o foco de volta, Sair, contador e abas por papel;
- tela do motorista: lembrete, "Lançar o que faltou" sem perder o KM e a observação na fila.

O teste de contrato fez o trabalho dele: o pull do motorista monta a viagem por um caminho próprio, que eu tinha esquecido. Sem esse teste, a observação apareceria online e sumiria offline.

### 5. Não testado
- Celular de verdade (o tamanho de celular foi simulado no Chromium).
- O "tocar fora" fecha o menu com `pointerdown`; não há teste automático desse gesto, só do Esc e da navegação.
- O recarregamento completo da página no ambiente **local** (com o proxy do Vite) perde a sessão. Isso não acontece em produção e não tem relação com esta etapa; fica anotado como limitação do ambiente de desenvolvimento.

### 6. Problemas encontrados
- O pull do motorista ficou sem o campo novo; o teste de contrato pegou.
- Com dois botões "Lançar despesa" na tela, o leitor de tela ficaria ambíguo (os testes antigos também pegaram). O do lembrete virou "Lançar o que faltou".
- Os litros saíam arredondados (310,5 L virava 311 L); corrigido e testado.
- Observado e fora do escopo: no Painel do celular, a fileira de períodos ("Últimos 6 meses") fica cortada à direita. Candidato para a 10.5 (identidade visual).

### 7. Pendências
Publicada em 09/12/2026: CI verde (159 testes, 0 pulados), front-end novo em produção e servidor no ar com a V6. Como o Hibernate valida as colunas na subida, o servidor não iniciaria sem a coluna nova. Falta o seu teste no celular (§8).

### 8. Como validar
1. No celular, como **gestor**, toque em **Menu**. As abas, Alertas de KM, Minha conta e Sair devem estar lá.
2. Como **motorista**, abra uma viagem em andamento:
   - confira o lembrete;
   - toque em "Lançar o que faltou", lance uma despesa e confira que o KM digitado continua lá;
   - escreva uma observação e finalize;
   - confira a observação "Na chegada" na ficha, a sua e a do gestor.

---

## Etapa 10.2 — Categorias novas e responsável pela multa

### 1. Feito
- **Categorias "Troca de peças" e "Reparos"** (`TROCA_PECAS`, `REPARO`) no banco, no servidor, nas telas, no Painel e no Excel.
- **Responsável pela multa:**
  - o gestor escolhe ao lançar a multa ou depois, pelo botão "Definir responsável" / "Trocar responsável" na ficha da viagem;
  - a lista traz os usuários ativos primeiro e os desativados marcados;
  - em viagem encerrada, pede justificativa;
  - funciona offline, pela fila.
- **O que o motorista vê (regra do dono):**
  - a multa em que ele é o responsável entra em "Minhas despesas", com "Multa sob sua responsabilidade", mesmo lançada pelo gestor; ele não a cancela;
  - nas outras multas, o nome do responsável não chega ao aparelho dele;
  - se o gestor tira a multa dele, ela some do aparelho na próxima sincronização.

### 2. Arquivos
- **Migração:** `V7__categorias_e_responsavel_da_multa.sql`, aprovada antes da implementação.
- **Back-end:** `Despesa`, `DespesaRepositorio`, `Despesas`, `DespesasParaSincronizacao`, `FinanceiroController`, `EnvioDeOperacoes`, `PlanilhaDoPainel`.
- **Front-end:** `operacao.ts`, `operacoes.ts`, `visao.ts`, `decisoes.ts`, `Lancamentos.tsx`, `FichaViagem.tsx`, `ViagemDoMotorista.tsx`.
- **Testes novos:** `MultaEResponsavelIntegracaoTest` (8), `Lancamentos.test.tsx` (4), um caso em `visao.test.ts`.
- **Docs:** REGRAS-NEGOCIO (DS2, DS2a), API, SINCRONIZACAO, MODELO-DADOS, DECISOES (D-049).

### 3. Decisões
Ver D-049. Os códigos são curtos para a coluna não precisar crescer, o responsável é um usuário já cadastrado, e a filtragem do que o motorista vê é feita no servidor.

### 4. Testes, com evidência
- Back-end: `./mvnw verify` com **167 testes, 0 falhas, 0 pulados** (eram 159).
- Os testes de integração, em PostgreSQL real, cobrem:
  - as categorias novas;
  - a multa do próprio motorista, na API e no pull, no mesmo formato;
  - a troca de responsável, com `REMOVIDA` no pull;
  - a multa lançada pelo motorista, que continua visível sem o nome do responsável;
  - a recusa do responsável enviado pelo motorista, online e pela fila;
  - o responsável inexistente;
  - a troca de categoria, que retira o responsável e deixa o "antes" na auditoria;
  - o `CHECK` do banco.
- Front-end: **112 testes** (eram 107); o build e o oxlint passaram sem erros.

### 5. Não testado
- Não fiz capturas de tela da pilha completa no navegador; as telas foram verificadas por testes de componente.

### 6. Problemas e limitações
- Um conflito no campo responsável (dois gestores trocando ao mesmo tempo) aparece em Decisões com o identificador do usuário, não com o nome. O mesmo já acontecia com o campo Motorista.

### 7. Pendências
- Publicada em 09/12/2026: CI verde e produção servindo a versão nova (a V7 foi aplicada, porque o servidor sobe validando as colunas). Falta o teste do usuário no aparelho.

---

## Etapa 10.3 — Coleta e entrega detalhadas; valores da carga

### 1. Feito
- **Coleta e entrega**, com empresa ou local, endereço e informações adicionais, mais a **data prevista de entrega**. O gestor preenche ao criar ou editar a viagem, online ou offline.
- **Valor da carga e outros valores (com descrição)**, só para o gestor. São informativos: não mudam o lucro nem o "a receber".
- **Exibição:** a ficha do gestor mostra tudo. A tela do motorista mostra coleta, entrega e data prevista, sem os valores, que nem chegam ao aparelho dele.
- **Viagens antigas:** continuam iguais; os blocos novos só aparecem quando há algo preenchido.

### 2. Arquivos
- **Migração:** `V8__coleta_entrega_e_valores_da_carga.sql`, aprovada antes da implementação.
- **Back-end:** `Viagem` (registros `Detalhes` e `ValoresDaCarga`), `GestaoDeViagens` (`dadosDeTexto`, campos por texto), `ConsultaDeViagens`, `ViagemDtos`, `ViagensGestorController`, `ViagensParaSincronizacao`, `EnvioDeOperacoes`.
- **Front-end:** novos `servicos/detalhesViagem.ts` e `componentes/DetalhesDaViagem.tsx`; alterados `operacao.ts`, `operacoes.ts`, `visaoGestor.ts`, `decisoes.ts`, `Viagens.tsx`, `FichaViagem.tsx`, `ViagemDoMotorista.tsx`.
- **Testes novos:** `ViagemDetalhadaIntegracaoTest` (6), `detalhesViagem.test.ts` (4), `DetalhesDaViagem.test.tsx` (3), um caso em `visaoGestor.test.ts`. O teste de contrato do motorista (`ViagensIntegracaoTest`) foi ampliado: as chaves novas entram na lista exata, e `valorCarga`, `outrosValores` e `outrosValoresDescricao` entram na lista de proibidas.
- **Docs:** API, SINCRONIZACAO, MODELO-DADOS, DECISOES (D-050).

### 3. Decisões
Ver D-050.

### 4. Testes, com evidência
- Back-end: `./mvnw verify` com **173 testes, 0 falhas, 0 pulados** (eram 167). Os testes rodam em PostgreSQL real e cobrem:
  - o gestor vendo tudo e o motorista vendo os detalhes sem os valores, na API e no pull;
  - a viagem sem detalhes;
  - a recusa de valor negativo e de texto longo;
  - a edição online, com auditoria;
  - a criação e a alteração campo a campo pela fila;
  - a recusa da edição pelo motorista.
- Front-end: **120 testes** (eram 112); o build e o oxlint passaram sem erros.
- **Navegador (Chromium, pilha local completa):**
  - a ficha do gestor em 1280 px mostra coleta, entrega, data prevista e valores;
  - a tela do motorista em 390 px mostra os detalhes, sem "350.000" e sem "Seguro";
  - a resposta da API ao motorista não tem `valorCarga`;
  - o formulário "Nova viagem" no celular foi conferido.

### 5. Não testado
- Aparelho real (iPhone e Android).

### 6. Problemas e limitações
- Nenhum encontrado.

### 7. Pendências
- Publicada em 09/12/2026: CI verde e produção servindo a versão nova (a V8 foi aplicada, porque o servidor sobe validando as colunas). Falta o teste do usuário no aparelho.

---

## Etapa 10.4 — Despesas da viagem para o motorista; consumo médio

### 1. Feito
- **O motorista vê todas as despesas da viagem**, inclusive as lançadas pelo gestor, com a marca "Lançada pelo gestor", e as canceladas, riscadas e com o motivo. A seção agora se chama "Despesas da viagem" e mostra o total.
- **Quem pode cancelar não mudou:** ele só cancela o que lançou, e o servidor recusa o resto.
- **Troca de motorista:** as despesas vão para o aparelho do novo motorista e saem do anterior.
- **Consumo médio:** aparece na tela do motorista e na ficha do gestor. Quando falta dado, diz por que não dá para calcular, em vez de mostrar "—".
- **Lembrete da finalização:** o do motorista agora diz "A viagem tem N despesas…".

### 2. Arquivos
- **Back-end:**
  - alterados: `Despesa`, `DespesaRepositorio`, `Despesas` (visão do motorista, `aoTrocarMotorista`), `DespesasParaSincronizacao`, `FinanceiroController`, `GestaoDeViagens`;
  - novo: `MotoristaDaViagemTrocado`.
- **Front-end:** `financas.ts` (`consumoDaViagem`), `finalizacao.ts`, `operacao.ts`, `Lancamentos.tsx`, `ViagemDoMotorista.tsx`, `FichaViagem.tsx`.
- **Testes:**
  - novo: `DespesasDaViagemParaMotoristaIntegracaoTest` (2);
  - ajustados para a regra nova: `FinanceiroIntegracaoTest`, `SincronizacaoIntegracaoTest`, `MultaEResponsavelIntegracaoTest`;
  - front-end: consumo (2) e tela do motorista (1).
- **Docs:** API, SINCRONIZACAO, REGRAS-NEGOCIO (DS5), DECISOES (D-051).

### 3. Decisões
Ver D-051. Não houve migração.

### 4. Testes, com evidência
- Back-end: `./mvnw verify` com **175 testes, 0 falhas, 0 pulados** (eram 173). Os testes rodam em PostgreSQL real e cobrem:
  - as despesas do gestor e as canceladas chegando ao motorista com a marca, na API e no pull;
  - nada de outra viagem;
  - nenhum frete nem total financeiro;
  - a recusa (422) quando o motorista tenta cancelar uma despesa do gestor;
  - a troca de motorista: o novo recebe as despesas pelo pull, e o anterior recebe `REMOVIDA` e passa a ter 404.
- Front-end: **123 testes** (eram 120); o build e o oxlint passaram sem erros.

### 5. Não testado
- Desta vez não fiz capturas no navegador. As telas foram verificadas por testes de componente, incluindo a tela do motorista com despesas do gestor, total e consumo.
- Aparelho real.

### 6. Problemas e limitações
- Nenhum encontrado.

### 7. Pendências
- Publicada em 09/12/2026: CI verde e produção servindo a versão nova. Falta o teste do usuário no aparelho.

## Etapa 10.5 — Identidade visual inspirada no Lavacar Gestão

### 1. Feito
- **Estilo do Lavacar:** veio da folha de estilos e dos layouts do aplicativo instalado. Paleta azul-marinho, azul e branco; amarelo só na ação principal; verde para o que entra e vermelho para o que sai; fontes Inter e Sora.
- **Tema por papel:** escuro para o gestor e claro para o motorista, com a mesma identidade.
- **Barra do topo como a do Lavacar:** marca com brilho turquesa, nome e subtítulo ("Painel do gestor" ou "Área do motorista"), navegação em pílula com a tela atual em branco e botão Menu redondo. No computador ela flutua com cantos arredondados.
  - no celular do motorista, as duas abas dividem a linha de baixo;
  - no do gestor, as abas continuam dentro do Menu (10.1).
- **Painéis:**
  - vidro de verdade no computador, no tema do gestor, com cantos de 20 px, contorno fino e sombra difusa;
  - sólidos no celular e no tema do motorista;
  - cartão de resultado (Painel e ficha) com valores em Sora, lucro em verde e prejuízo em vermelho.
- **Botões em pílula:**
  - amarelo com brilho em "Nova viagem", "Iniciar viagem" e "Finalizar viagem";
  - azul nas ações comuns;
  - contorno nas secundárias.
- **Selos de situação** em pílula: Planejada em azul, Em andamento em amarelo, Concluída em verde, Cancelada em cinza.
- **Gráficos** do Painel em verde e vermelho, seguindo o tema.
- **Marca própria** (caminhão e estrada) e ícones do aplicativo instalado gerados de novo: 192, 512, maskable e Apple.
- **Correção:** a fileira de períodos do Painel, cortada no celular, agora quebra linha. O mesmo vale para os filtros de Viagens e Usuários.

### 2. Arquivos
- **Front-end:**
  - `index.css` (temas, vidro, fontes);
  - novos: `servicos/tema.ts`, `componentes/Marca.tsx`;
  - `ui.tsx`, `MenuPrincipal.tsx`, `Casca.tsx`, `TelaAvulsa.tsx`, `Placa.tsx`, `Graficos.tsx`, `AvisoDeBackup.tsx`, `AvisoDeVersao.tsx`, `operacao.ts` (cores de situação), `main.tsx`;
  - páginas Painel, Viagens, FichaViagem, MinhasViagens, ViagemDoMotorista e Usuarios;
  - troca de `bg-white` por `bg-superficie` em todas as telas.
- **Arquivos públicos:**
  - `public/fontes/` (5 fontes e as 2 licenças OFL);
  - ícones, `manifest.webmanifest` e `theme-color`;
  - `vite.config.ts`: fontes no cache offline.
- **Testes:** `servicos/tema.test.ts` (2).
- **Docs:** DECISOES (D-052).

### 3. Decisões
Ver D-052. Sem migração e sem mudança no back-end.

### 4. Testes, com evidência
- Front-end: **125 testes** (eram 123); o build e o oxlint passaram sem erros.
- Capturas num Chromium real, com servidor e banco locais:
  - gestor no computador (Painel, Viagens, ficha) e no celular (Painel, Viagens, ficha, Menu aberto);
  - motorista no celular (lista e viagem);
  - tela de entrada.
  
  Confirmado nelas: tema escuro para o gestor e claro para o motorista, fontes Inter e Sora carregadas e nenhuma linha cortada. As falhas que apareceram nas primeiras rodadas foram corrigidas e conferidas de novo:
  - a pílula do motorista cortada;
  - o Menu caindo para uma linha sozinho;
  - a lista de sugestões de cidade transparente sobre o formulário, no computador. Agora os elementos flutuantes são sólidos, como as listas suspensas do Lavacar.
- Contraste calculado (WCAG): todos os pares principais acima de 4,5:1.

### 5. Não testado
- O modo "reduzir transparência" do sistema (a regra existe no CSS, mas não emulei no navegador).
- Safari e iPhone.
- Desempenho do vidro num computador fraco.
- Aparelho real, incluindo o ícone novo instalado na tela inicial.

### 6. Problemas e limitações
- Quem já tem o aplicativo instalado pode continuar vendo o ícone antigo até o sistema do celular atualizar o atalho, o que às vezes exige reinstalar.
- Nas capturas de página inteira, o fundo com brilhos aparece só na altura da janela. No uso normal ele fica fixo atrás do conteúdo.

### 7. Pendências
- Publicada em 09/12/2026: CI verde e produção servindo a versão nova, com as fontes (`font/woff2`), o ícone novo e as fontes no cache offline. Falta o teste do usuário no aparelho.

### 8. Correção depois do teste do usuário (09/12/2026)
- **Encontrado pelo usuário no iPhone:** nas tabelas "Por caminhão" e "Por motorista" do Painel, as células da primeira coluna apareciam como pílulas com contorno.
- **Causa:** a coluna presa (sticky) usa o fundo dos painéis, e a regra que arredonda os painéis e desenha o contorno pegava também as células.
- **Correção:**
  - células de tabela fora da regra dos painéis;
  - a coluna presa ganhou uma cor própria e sempre opaca (`bg-fixa`). No vidro do computador, os números não aparecem mais por baixo dela ao rolar.
- **Evidência:** capturas com a tabela rolada para o lado no celular e no computador; 125 testes, build e oxlint sem erros.

### 9. Defeito em produção: troca de conta com duas abas (09/12/2026)
- **Relato do usuário:** depois que o motorista fez uma viagem e o gestor voltou ao mesmo iPhone, a viagem não aparecia, a aba Viagens ficava em branco e Caminhões vazio.
- **Banco de produção (Neon), consultas só de leitura, autorizadas pelo dono:**
  - 8 migrações aplicadas;
  - 3 viagens consistentes e todas as operações aceitas;
  - nenhum conflito;
  - registros de sincronização presentes.

  **O banco estava íntegro.**
- **Causa (reproduzida com duas abas no Chromium, com a renovação por cookie funcionando como em produção):**
  - a renovação devolveu o token do motorista para a aba que mostrava o gestor;
  - o Dexie recriou o banco do gestor apagado;
  - a sincronização gravou os dados do motorista no banco do gestor.

  Ver D-053.
- **Correção:**
  - servidor: `usuarioId` na renovação e no pull;
  - app: conferência do dono, banco apagado que não reabre, saída com aviso nas outras abas e recarga única dos aparelhos afetados.
- **Testes:**
  - back-end: **177, 0 falhas, 0 pulados** (+2: renovação e pull dizem de quem são);
  - front-end: **132** (+8: token de outra conta recusado, página de outra pessoa não gravada, banco apagado não recriado e aviso às outras abas, recarga única com e sem internet);
  - build e oxlint sem erros;
  - a mesma reprodução com duas abas, depois da correção: banco do gestor certo (viagens no formato do gestor e caminhão presente), Viagens e Caminhões abrem, e a outra aba vai para a entrada com "Você saiu desta conta em outra aba".
- **Não testado:**
  - no navegador, o caso em que a aba recebe o token de outra conta sem o banco ter sido apagado (coberto por teste de componente);
  - a recarga única num aparelho real afetado (coberta por teste de componente);
  - Safari/iPhone.

### 10. Viagem concluída fora do lucro operacional (09/12/2026)
- **Relato:** a viagem de teste de hoje não entrava no lucro operacional.
- **Causa** (conferida no banco de produção, só leitura): a chegada foi informada como 17/12, uma data futura usada como previsão, e o Painel conta as concluídas pela data de chegada até hoje. O dono confirmou que a viagem aparece ao estender o período.
- **Correção (D-054):**
  - o Painel e a planilha contam pela chegada ou pelo dia da finalização, o que vier primeiro;
  - datas de saída e chegada no futuro passam a ser barradas.
- **Testes:**
  - back-end: **178, 0 falhas, 0 pulados**. Os 2 testes novos (viagem com chegada futura contada no dia da finalização; `DATA_NO_FUTURO` ao iniciar e ao finalizar) falham sem a correção, conferido;
  - front-end: **133** (+1: data de chegada futura barrada no aparelho);
  - build e oxlint sem erros.
- **Não testado:** a correção de datas pelo gestor com data futura, que só tem a regra no domínio; o seletor de data do Safari com o limite `max`.

## Etapa 10.6 — Comprovante da viagem (PDF) e planilha da viagem (Excel)

### 1. O que foi feito
- **Botões:**
  - viagem concluída, na tela do motorista: **"Comprovante da viagem (PDF)"**;
  - na ficha do gestor: **"Comprovante (PDF e Excel)"**.
- **Página do comprovante:**
  - botão "Imprimir ou salvar em PDF";
  - explicação do caminho no iPhone;
  - na tela do gestor, também "Planilha da viagem (Excel)".
- **Via do motorista:**
  - viagem, caminhão, motorista, datas e KM;
  - consumo médio, ou "não é possível calcular";
  - coleta e entrega;
  - observações;
  - despesas que ele vê (D-051), com total; as canceladas aparecem riscadas e fora do total.
- **Via do gestor:** tudo isso, mais o resultado (frete, despesas, lucro, margem, recebido, a receber, frete e custo por km), o valor da carga, os recebimentos e o histórico.
- **Itens ainda não enviados** aparecem com `*` e uma nota.
- **Servidor:** `GET /api/gestor/viagens/{id}/planilha`, com as abas Viagem, Despesas e Recebimentos.

### 2. Arquivos
- **Novos:**
  - `frontend/src/paginas/Comprovante.tsx` e `Comprovante.test.tsx`;
  - `backend/.../relatorios/aplicacao/FichaDaViagem.java`;
  - `backend/.../relatorios/api/PlanilhaDaViagem.java` e `PlanilhaDaViagemController.java`.
- **Alterados:**
  - `App.tsx` (rotas);
  - `FichaViagem.tsx` e `ViagemDoMotorista.tsx` (botões);
  - `ui.tsx` (`CLASSE_BOTAO_LINK`);
  - `PlanilhaDoPainel.java` (auxiliares visíveis no pacote);
  - `PainelIntegracaoTest.java`;
  - docs: API.md, DECISOES.md (D-055) e este relatório.
- **Sem migração.**

### 3. Decisões
D-055: o PDF é gerado pelo navegador com os dados do aparelho, e funciona sem internet; o Excel é gerado no servidor.

### 4. Testes (executados)
- Back-end completo (`mvnw verify`): **179, 0 falhas, 0 pulados**.
- **Back-end:** `planilhaDaViagemConfereComAFicha`, com números feitos à mão:
  - lucro 6.400,00, margem 64,00%, a receber 4.000,00, consumo 2,50 km/L;
  - despesa cancelada marcada com o motivo;
  - 403 para o motorista e 404 para viagem inexistente.
- **ArquiteturaTest** passa: o módulo de relatórios continua só lendo por SQL.
- **Front-end:** 135 testes, 0 falhas.
  - Via do motorista: sem internet, com total e consumo, e nenhum dos textos Frete, Lucro, Prejuízo, Margem, Recebimentos, Recebido e A receber.
  - Via do gestor: resultado, recebimentos e histórico.
- **Navegador (Chromium, sistema local), celular e computador:**
  - capturas de tela das duas vias;
  - PDFs gerados pelo próprio navegador, em A4.
  - A primeira versão cortava a coluna Valor no celular. Corrigida: categoria, litros e descrição ficam numa coluna só.

### 5. Não testado
- O Safari e o iPhone: a tela de impressão e o Salvar em Arquivos.
- O download da planilha pelo botão, no navegador. A rota tem teste de integração.

## Etapa 10.7 — Notificações (Web Push gratuito)

### 1. O que foi feito
- **Motorista:** recebe "Nova viagem para você" (rota e placa) quando uma viagem é criada para ele ou passada para ele.
- **Gestor:** recebe "Viagem iniciada" ou "Viagem finalizada" (motorista, placa, rota, data e hora). Quem fez a ação não recebe.
- **Ativação:** em "Minha conta → Notificações", com explicação para cada situação:
  - iPhone sem o app instalado;
  - bloqueadas;
  - sem suporte;
  - ainda não configuradas no servidor.
- **Ao sair da conta,** a inscrição do aparelho é cancelada.
- **Servidor:** módulo novo `notificacoes`, com:
  - fila no banco gravada na mesma transação do evento;
  - envio com novas tentativas;
  - criptografia Web Push e VAPID escritas com o Java, sem biblioteca nova.

### 2. Arquivos
- **Migração:** `V9__notificacoes_push.sql`, com as tabelas `inscricoes_push` e `notificacoes`, como foi aprovado. Só acrescenta.
- **Back-end:**
  - `notificacoes/` (`WebPush`, `Notificacoes`, `EnvioDeNotificacoes`, `CanalPush`, `ConfiguracaoPush`, `ConfigNotificacoes`, `NotificacoesController`);
  - `viagens/aplicacao/ViagemMudouDeEtapa.java`, publicado em `GestaoDeViagens.criar` e em `ExecucaoDeViagens.iniciar` e `finalizar`;
  - `application.properties`;
  - `ArquiteturaTest` (2 regras novas).
- **Front-end:** `sw/sw.js` (push e toque), `servicos/notificacoes.ts` e o teste dele, `MinhaConta.tsx`, `SessaoContexto.tsx`.
- **Docs:** API, DECISOES (D-056), SEGURANCA, OPERACAO, INSTALACAO, `.env.example` e este relatório.

### 3. Decisões
D-056.

### 4. Testes (executados)
- **Back-end completo (`mvnw verify`):** **187, 0 falhas, 0 pulados**.
- **`WebPushTest`:**
  - a cifra sai **idêntica, byte a byte, ao exemplo do apêndice A da RFC 8291**;
  - a assinatura VAPID confere;
  - só são aceitos os serviços de push conhecidos;
  - a chave inválida é recusada.
- **`NotificacoesIntegracaoTest` (PostgreSQL real; o teste decifra cada mensagem como o navegador):**
  - viagem nova avisa o motorista, sem o frete na mensagem;
  - início avisa a gestora, com data e hora;
  - reenvio idempotente não repete a notificação;
  - erro 503 marca nova tentativa em 1 minuto, e ela é entregue depois;
  - 410 desativa a inscrição;
  - cada pessoa mexe só na própria inscrição, e a inscrição passa para quem ativou no mesmo aparelho;
  - endereço interno (SSRF) é recusado;
  - sem login, 401.
- **Conferência do teste:** com a publicação do evento retirada de propósito, o teste falha.
- **Front-end:** 138 testes. Os novos cobrem o estado do navegador (iPhone sem instalar, bloqueadas, sem suporte) e a conversão da chave.
- **Ponta a ponta real (Chromium, sistema local, serviço de push real do Google, FCM):**
  - a gestora e o Zé ativaram pela tela;
  - o servidor enviou pelo FCM;
  - **as notificações chegaram aos navegadores:** "Viagem iniciada · Ze Motorista · RVG2A26 · Cascavel/PR → Curitiba/PR · 09/12/2026 às 16:17" e "Nova viagem para você · Cascavel/PR → Curitiba/PR · caminhão RVG2A26".
  - Na primeira rodada, a inscrição do Zé chegou depois da criação da viagem, e corretamente não houve aviso. O script foi ajustado para esperar a inscrição.

### 5. Não testado
- **iPhone e Android reais:** a entrega pelo serviço da Apple e a tela bloqueada.
- **O toque na notificação abrindo a viagem:** o código existe, mas não foi exercitado no navegador.
- **Produção:** depende de configurar as três variáveis VAPID no Render.

### 6. Pendência do dono
Configurar no Render `VAPID_PUBLICA`, `VAPID_PRIVADA` e `VAPID_CONTATO`, que estão no arquivo de chaves gerado fora do repositório. Sem elas, a tela mostra "ainda não foram configuradas no servidor".


### 7. Depois da publicação
- **A publicação no Render deu certo:** o site serve a versão nova, a rota das notificações pede login e o service worker tem os eventos de push.
- **O teste do GitHub falhou na primeira rodada,** antes dos testes, na instalação das ferramentas de backup.
  - **Causa:** `rclone version | head -1` sob `pipefail`. O `head` fecha a leitura cedo, o rclone recebe SIGPIPE e o passo sai com o código 141. A falha é intermitente e também ameaçava o backup noturno, que usa o mesmo script.
  - **Na segunda rodada do mesmo commit:** sucesso.
  - **Correção:** trocar `head -1` por `awk 'NR == 1'`, que lê a saída inteira. Reproduzido localmente: com `head`, 141; com `awk`, 0.

## Etapa 10.8a — Anexos de comprovantes (com internet)

### 1. O que foi feito
- **Anexar:** foto ou PDF em despesas (gestor e motorista) e em recebimentos (só o gestor), pelo botão "Anexar foto ou PDF" na linha do lançamento. No celular, dá para tirar a foto na hora.
- **Redução da foto:** feita no aparelho antes do envio (1600 px, JPEG). No teste, uma foto de 3000 × 4000 (415 KB) virou 1200 × 1600 (32 KB).
- **Ver:** "Ver foto" mostra a foto na própria linha; "Carregar PDF" e depois "Abrir PDF".
- **Remover:** com motivo, sem apagar o arquivo.
- **Comprovante (10.6):** lista o nome dos anexos embaixo de cada lançamento.
- **Servidor:** módulo novo `anexos`, com:
  - o tipo conferido pelo conteúdo;
  - reenvio sem duplicar;
  - limite de 10 por lançamento;
  - cliente do Google Drive sem biblioteca (token, pasta, envio e leitura).
- **Token da conta A:** script `infra/anexos/gerar-token-drive.mjs` e guia `docs/ANEXOS-DRIVE.md`.

### 2. Arquivos
- **Migração:** `V10__anexos.sql`, com a tabela `anexos`, como foi aprovado. Só acrescenta.
- **Back-end:**
  - `anexos/` (`Anexos`, `TipoDeArquivo`, `ArmazenamentoDeArquivos`, `GoogleDrive`, `ConfigAnexos`, `AnexosController`);
  - `Despesas.paraAnexo` e `Recebimentos.paraAnexo`, que mantêm a regra de quem vê no financeiro;
  - `ErroAplicacao.INDISPONIVEL` (503) e o tratamento de arquivo grande (413);
  - na CSP, `img-src` passou a aceitar `blob:`, para mostrar a foto;
  - `application.properties` (limite de 5 MB e variáveis `DRIVE_*`).
- **Front-end:** `servicos/anexos.ts`, `componentes/Anexos.tsx`, `componentes/useAnexosDaViagem.ts`, `api.ts` (envio de FormData e leitura de arquivo), `Lancamentos.tsx`, `ViagemDoMotorista.tsx`, `FichaViagem.tsx`, `Comprovante.tsx`.
- **Docs:** ANEXOS-DRIVE (novo), API, DECISOES (D-057), SEGURANCA, OPERACAO, INSTALACAO, `.env.example` e este relatório.

### 3. Decisões
D-057.

### 4. Testes (executados)
- **Back-end completo (`mvnw verify`):** **196, 0 falhas, 0 pulados**.
- **`AnexosIntegracaoTest` (PostgreSQL real, Drive em memória):**
  - o motorista anexa na despesa dele, mas não na do gestor, cujos anexos ele vê;
  - **o motorista não anexa, não lista e não abre anexo de recebimento (404)**;
  - outro motorista recebe 404;
  - o tipo é conferido pelo conteúdo (texto com nome .jpg é recusado);
  - o reenvio não manda o arquivo de novo ao Drive; o mesmo ID com outro conteúdo dá 409;
  - na remoção, o motorista não remove o do gestor, o motivo é obrigatório e o arquivo continua no Drive, com auditoria de envio e remoção;
  - Drive fora do ar dá 503 e nada é gravado;
  - limite de 10, Drive desligado e acesso sem login (401).
- **Conferência do teste:** com o filtro do motorista retirado de propósito, o teste falha.
- **`GoogleDriveTest` (servidor HTTP local no papel do Google):**
  - formato do pedido de token;
  - busca e criação da pasta, uma vez só;
  - envio multipart com a pasta e as propriedades;
  - leitura;
  - identificador estranho recusado;
  - token reaproveitado e renovado depois de 401.
- **`TipoDeArquivoTest`:** JPEG, PNG, WebP e PDF aceitos; WAV, SVG e arquivo curto recusados; o nome é limpo.
- **Front-end:** 144 testes. Os novos cobrem a redução de dimensões, o nome do envio, o tamanho, o componente (quem vê o botão de anexar e o de remover, lançamento pendente, desligado e sem internet) e os anexos no comprovante.
- **Ponta a ponta real (Chromium, servidor local apontando para um "Google" falso na máquina):**
  - o Zé, no celular, anexou uma foto de 3000 × 4000, que chegou ao "Drive" com 1200 × 1600 e 32 KB, com a pasta e as propriedades certas, e abriu a foto na tela;
  - a gestora viu a foto do Zé e anexou um PDF no recebimento, e o comprovante listou os dois;
  - pela API, a lista do Zé não traz o PDF do recebimento, e o pedido dele pelo ID deu 404.
- **Script do token:** testado só com um cliente falso. Ele monta o endereço com o escopo `drive.file` e recusa uma resposta com `state` errado, sem gravar nada.

### 5. Não testado
- **O Google Drive real.** Depende da configuração do dono (ANEXOS-DRIVE.md); o cliente foi testado contra um servidor que imita o Google.
- **A câmera de iPhone e Android reais,** e fotos HEIC do iPhone: o Safari converte para JPEG ao escolher a foto, mas isso não foi conferido.
- **Duas pessoas anexando ao mesmo tempo no 10º anexo:** pode passar um 11º. É raro e foi aceito.

### 6. Problemas encontrados
- Nenhum no sistema. No script de ponta a ponta, a rota de inspeção do "Google" falso exigia token; li o log dele no lugar.

### 7. Pendências
- **Dono:** configurar o Drive pelo guia ANEXOS-DRIVE.md (as três variáveis `DRIVE_*` no Render).
- **10.8b:** foto tirada sem sinal, guardada no aparelho e enviada depois; cópia da pasta para o Drive B no backup.


## Etapa 10.8b — Anexos sem sinal e cópia para o Drive do backup

Plano aprovado pelo dono em 09/12/2026 com as decisões A–D (D-058). Sem migração do servidor, sem biblioteca nova.

### 1. O que foi feito
- **Parte 1, foto sem sinal (front-end):**
  - toda foto ou PDF anexado vai primeiro para a fila do aparelho (`anexosNaFila`, banco local versão 3) e sobe depois, sempre com o ID gerado no aparelho. Com isso, a resposta perdida não duplica o anexo, o que resolve a limitação T3 da 10.8a;
  - dá para anexar sem internet e também numa despesa lançada sem sinal. A foto espera a despesa chegar ao servidor ("Será enviado depois deste lançamento");
  - recusa definitiva mostra "Não enviado: motivo" e o botão "Descartar"; nada some sozinho;
  - a faixa do topo mostra "N anexos aguardando envio" e avisa os recusados; "Sair" pede confirmação; o gestor não apaga o aparelho com anexo na fila (D-043);
  - o comprovante lista as fotos da fila com "(aguardando envio)";
  - limites: 20 na fila por pessoa no aparelho; 10 por lançamento, somando servidor e fila.
- **Parte 2, cópia para o Drive B (ferramenta de backup):**
  - comandos novos `copiar-anexos` e `baixar-anexos --pasta`;
  - o workflow **Backup** ganhou o passo "Cópia dos anexos", que só roda com os 3 Secrets `ANEXOS_DRIVE_*` (os mesmos valores do Render; sem eles, só avisa);
  - cópia incremental, cifrada com a chave do backup, conferida por decifragem local e pelo MD5, sem apagar nada no destino.

### 2. Arquivos
- **Front-end:** `dados-locais/anexosNaFila.ts` (novo), `banco.ts` (versão 3, D-043), `ProvedorDeSincronizacao.tsx`, `contexto.ts`, `servicos/anexos.ts` (`enviarArquivo` no lugar de `enviarAnexo`), `componentes/Anexos.tsx`, `useAnexosDaViagem.ts`, `paginas/Casca.tsx`, `Comprovante.tsx` e testes.
- **Back-end:** `backup/ferramenta/CopiaDeAnexos.java` (novo), `ConfigBackup` (`BACKUP_ANEXOS_REMOTO/PASTA`), `FerramentaBackup` e o teste `CopiaDeAnexosTest`.
- **CI/workflow:** `.github/workflows/backup.yml`.
- **Docs:** DECISOES (D-058), BACKUP (§2.6, §4, §6.1, §8, §9), SINCRONIZACAO (§2.2, §14), ANEXOS-DRIVE, INSTALACAO, API e este relatório (inclusive a tabela do topo, que estava desatualizada para 10.6 e 10.7).

### 3. Decisões
D-058.

### 4. Testes (executados)
- **Front-end: 157 testes** (eram 144), build e oxlint sem avisos. Os novos:
  - `anexosNaFila.test.ts` (8):
    - sem rede, fica na fila; com rede, sobe com o mesmo ID e o mesmo conteúdo;
    - espera a despesa que ainda está na fila e a que virou pendência;
    - recusa definitiva fica marcada, com motivo, e não é tentada de novo; a passageira não trava as outras;
    - classificação dos erros;
    - limites de 10 e de 20;
    - mais de 5 MB fica de fora;
    - D-043 com anexo na fila;
  - `Anexos.test.tsx`: anexar sem internet num lançamento pendente; recusado com "Descartar" (com confirmação); sem duplicar o que já subiu; limite contando a fila; sem botão quando o aparelho nunca soube se os anexos estão ligados;
  - `Comprovante.test.tsx`: a foto da fila aparece "(aguardando envio)", e a recusada não aparece;
  - `banco.test.ts`: **migração v2 → v3** a partir de um banco antigo com fila, pendência e cursor (exigência da SINCRONIZACAO §2.3).
- **Back-end completo (`mvnw verify`, Docker e as ferramentas reais do backup): 200 testes, 0 falhas, 0 pulados** (eram 196). Inclui as regras de arquitetura.
- **Back-end:** `CopiaDeAnexosTest` (4), com o **rclone real** e duas pastas no papel dos Drives A e B:
  - só copia o que falta, nas três "noites";
  - arquivo cifrado com o cabeçalho do backup e sem o texto original;
  - resto `.parcial` limpo;
  - anexo apagado do Drive A continua no backup;
  - `baixar-anexos` devolve os arquivos idênticos;
  - com outra chave, falha sem deixar arquivo pela metade;
  - sem a pasta, nada a copiar;
  - sem chave, mensagem clara.
- **Conferência do teste:** com o envio do arquivo sem cifra, de propósito, 2 dos 4 testes falharam (a conferência do MD5 barra o envio).
- **Ponta a ponta real (Chromium, celular 390 px, servidor local e "Google" falso):**
  1. **Sem rede:** o Zé lançou uma despesa de R$ 18,90 e anexou uma foto de 3000 × 4000 (415 KB). A despesa ficou "Aguardando envio" e a foto, 32 KB no IndexedDB. A faixa mostrou "1 registro aguardando envio. 1 anexo aguardando envio." O Drive não recebeu nada.
  2. **App recarregado ainda sem rede:** a foto continuou lá.
  3. **Rede de volta:** a despesa subiu, depois a foto, **com o mesmo ID do aparelho**, na despesa certa. A fila esvaziou e a faixa voltou para "Tudo enviado".

### 5. Não testado
- **Google Drive real** (contas A e B), inclusive o rclone lendo o Drive A só com o refresh token e o cliente do servidor. Depende da configuração do dono.
- **iPhone e Android reais:** IndexedDB com fotos no Safari, câmera e HEIC.
- **O workflow do backup no GitHub:** o YAML foi conferido à mão (não há validador instalado aqui). A primeira execução manual (BACKUP.md §2.6) vai confirmar.
- **O gestor anexando no recebimento sem sinal:** é o mesmo código da despesa e está coberto pelos testes de unidade, mas não passou pelo navegador.

### 6. Problemas encontrados
- **Só no ambiente de teste:** atrás do proxy do `vite preview`, a renovação da sessão depois de recarregar a página dava `ORIGEM_INVALIDA`, porque o proxy troca o `Host`. Em produção, a página e a API ficam na mesma origem. O teste passou a usar um preview com o `Host` preservado, fora do repositório, e a renovação deu 200. O código não mudou.
- **Lacuna antiga:** a migração v1 → v2 do banco local (Fase 6) não tinha teste, apesar da regra da SINCRONIZACAO §2.3. A v2 → v3 tem.

### 7. Pendências
- **Dono:** BACKUP.md §2 completo, incluindo a §2.6 (3 Secrets novos), além do Drive (ANEXOS-DRIVE.md).
- **Limite aceito (D-058):** religar os arquivos num Drive novo não é automático. A falha da cópia dos anexos aparece no GitHub, não na faixa do gestor.

## Complementos depois da 10.8b (sem depender do Drive)

Pedidos pelo dono em 09/12/2026. Só testes e conferências: **nenhum código do sistema mudou**.

1. **Fileira de períodos do Painel no celular** (observada na 10.1): conferida no Chromium com 390 px. Os botões de período quebram de linha e aparecem inteiros, e a página não rola para o lado. O que passa da tela são só as tabelas "Por caminhão" e "Por motorista", dentro da própria caixa de rolagem, como foi decidido. **Resolvido desde a 10.5.**
2. **Teste da migração do banco local v1 → v2** (Fase 6), que faltava pela regra da SINCRONIZACAO §2.3: um banco da versão 1, com um registro na fila, abre na versão atual com a fila e as viagens intactas e com as tabelas do gestor vazias.
3. **Notificações (pendência da 10.7):**
   - `sw.test.ts` carrega o próprio `sw/sw.js` com um ambiente falso:
     - o push vira notificação com o caminho da viagem;
     - o push vazio ou estragado ainda mostra uma notificação;
     - o toque com o app aberto traz a janela para frente e vai para a viagem;
     - o toque com o app fechado abre uma janela;
     - um endereço de outro site é ignorado. Com essa proteção retirada de propósito, o teste falha.
   - **Chromium real:** uma mensagem de push entregue ao service worker pelo DevTools virou a notificação "Viagem iniciada", com o caminho `/viagens/<id>`. O reenvio com a mesma etiqueta substituiu a anterior.
   - As URLs geradas pelo servidor (`/minhas-viagens/<id>` e `/viagens/<id>`) batem com as rotas do app.
   - **Continua sem teste:** o toque físico na notificação do iPhone (depende do VAPID configurado).

**Front-end: 163 testes**, build e oxlint sem avisos.

---

## Fechamento da Fase 10 (09/12/2026)

### 1. Feito
- **Configuração de produção, com o dono:**
  - **Google Drive da conta A:** app OAuth "Em produção". O Google exigiu uma página de política de privacidade, criada em `/privacidade.html` (c97438b). As 3 variáveis `DRIVE_*` foram para o Render.
  - **Backup:**
    - papel `backup_frota` no Neon;
    - Drive B na conta de backup do Sistema-Loja, com o cliente OAuth da conta A reaproveitado (decisão do dono);
    - chave gerada e impressa;
    - 10 Secrets cadastrados pelo `gh`, sem nenhum valor passar pelo chat.
  - **Notificações:** VAPID configurado no Render.
  - **Render:** só publica depois do CI verde. O serviço antigo `gestao-frota-poc` foi apagado.
- **Correções encontradas no uso real:**
  - **PostgreSQL 18 (D-059, 2e78178):** o Neon de produção é 18, e o projeto supunha 17. A ferramenta de backup recusou o `pg_dump` 17 antes de gravar qualquer coisa. Backup, restauração e testes passaram para o 18.
  - **Anexos de celular recusados (fb130d3):** o filtro de tamanho (D-044) deixava `POST /api/anexos` no limite de 64 KB. Passou a 6 MB, o teto do multipart.
  - **Ajustes visuais pedidos pelo dono (7f23ac0, 698a2d0):**
    - selo "Aguardando envio" em pílula azul;
    - quadro do anexo em azul;
    - o amarelo deu lugar ao azul do sistema;
    - a faixa de sincronização some com tudo enviado;
    - as telas sem login ficam sempre no tema escuro.
  - **Ordem das viagens (9d8984f, 286e95c):**
    - motorista e gestor recebem `encerradaEm`, e as listas mostram a que terminou por último primeiro;
    - a marca `RECARGA` subiu, para os aparelhos baixarem tudo uma vez. O motorista não apaga o aparelho ao sair (D-043), por isso o campo novo não chegaria às viagens antigas sem a recarga.

### 2. Arquivos
- **Back-end:**
  - `LimiteDoCorpo`;
  - `ViagemDtos`, `ConsultaDeViagens`, `ViagensParaSincronizacao`, `Viagem`;
  - `Postgres` (comentário);
  - testes `AnexosIntegracaoTest`, `LimiteDoCorpoTest`, `ViagensIntegracaoTest`, `PostgresTeste`, `BackupIntegracaoTest`, `pg-docker.sh`.
- **Front-end:**
  - `Anexos`, `Lancamentos`, `AvisoDeVersao`, `Casca` (com o `Indicador` exportado), `App`, `MinhasViagens`;
  - `visao.ts`, `visaoGestor.ts`, `sincronizacao.ts`, `tema.ts`, `operacao.ts`;
  - `public/privacidade.*`, `sw/sw.js`;
  - testes novos `Indicador.test.tsx` e casos novos em `visao`, `visaoGestor`, `sincronizacao`, `tema` e `sw`.
- **Workflows:** `backup.yml`, `restauracao.yml`, `ci.yml`, `instalar-ferramentas-backup.sh`.
- **Documentos:** DECISOES (D-044, D-052, D-059), BACKUP, API §5.2, SEGURANCA, OPERACAO, ARQUITETURA, README.

### 3. Decisões
- **D-059:** cliente do PostgreSQL 18. O banco local do `docker-compose` continua no 17.
- **Complemento da D-044:** 6 MB para `/api/anexos`.
- **Complemento da D-052:** login escuro; azul no lugar do amarelo.
- **`encerradaEm`:** não é dado financeiro. O teste de contrato do motorista o inclui.
- **Drive B:** com o cliente OAuth da conta A.
  - **Risco aceito pelo dono:** apagar esse cliente para os anexos e o backup juntos.

### 4. Testes, com evidência
| O quê | Resultado |
|---|---|
| `./mvnw verify` (backup com `pg_dump` 18 e rclone reais) | **202 testes, 0 falhas, 0 pulados** |
| `npm test` / build / oxlint | **174 testes**, build e lint sem avisos |
| Testes que reproduzem os defeitos | Foto de 500 KB (413 antes, 201 depois); `encerradaEm` ausente (falhava antes); aparelho com a recarga 10.5.1 baixa tudo de novo (falhava antes) |
| Mutações | Retirar a regra que esconde a faixa, voltar à ordem antiga (motorista e gestor): os testes falham |
| Backup real em produção | Run 48445970007: `frota_20261209_221002.fbk` exportado, cifrado, enviado ao Drive B e conferido; anexos copiados sem repetir |
| Restauração de teste real | Run 48446291705: tabelas, linhas, totais e histórico do Flyway iguais ao backup, num PostgreSQL 18 descartável |
| Celular do dono (produção) | Anexo com o Drive A; aviso de notificação recebido; faixa e selo novos; ordem das listas no gestor e no motorista; login escuro; câmera, PDF e modo avião. Resultado **informado pelo dono**: "todos funcionam" |

### 5. Não testado
- **Restauração real em produção:** um banco perdido de verdade nunca foi restaurado. Só o teste de restauração mensal, num banco descartável, foi feito.
- **Primeira execução agendada:** o backup das 02:00 e a restauração do dia 1º ainda não rodaram pelo agendamento, só manualmente.
- **Testes no aparelho:** não os vi rodar. O resultado é o que o dono informou.
- **Banco local no PostgreSQL 18:** não foi testado com o `docker-compose`.
- **Comprovante e planilha (10.6):** não há registro de que o dono gerou o PDF e o Excel da viagem no celular. Vale um teste rápido: abrir uma viagem concluída e tocar em "Comprovante da viagem (PDF)" e em "Baixar planilha (Excel)".

### 6. Problemas encontrados (todos corrigidos)
- **PostgreSQL 17 suposto, 18 em produção.**
- **Limite de 64 KB nos anexos.** Os testes não pegaram porque o MockMvc não declara o `Content-Length` do multipart.
- **Ordem aleatória** das viagens do mesmo dia.
- **Motorista sem o campo novo** até a recarga.
- **Senha do dono do banco no chat:** o dono colou a senha do `neondb_owner` aqui e a trocou em seguida.
- **Primeira cópia do VAPID errada:** resolvida com o "Add from .env" do Render.

### 7. Pendências
- **Do dono:** guardar uma cópia digital da chave do backup. A impressa já existe.
- **Para conferir no dia 10/12/2026:** o backup das 02:00 terminou com sucesso. A faixa do gestor avisa se falhar.
- **Melhoria futura, fora das 10 fases:** busca de viagens.
- **Opcional:** banco local no PostgreSQL 18, recriando o volume.

### 8. Como validar
- **No celular:** as telas e os fluxos de cima.
- **No GitHub Actions:** as execuções de backup e de restauração em verde.
- **No Drive B:** a pasta `BACKUPS/gestao-frota`, com o `.fbk` e `Anexos/`.

### 9. Situação
**Todas as etapas da Fase 10 estão publicadas e configuradas em produção.**

### 10. Aprovação
**Fase 10 aprovada pelo dono em 09/12/2026. Com ela, o projeto das 10 fases está concluído.** No mesmo dia, o dono gerou e guardou códigos de emergência novos do gestor, porque os anteriores se perderam; a lista antiga deixou de valer.
