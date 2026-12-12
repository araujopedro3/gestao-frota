# Registro de decisões técnicas

Formato: contexto → decisão → consequências. Situação de cada decisão:
- **Tomada**: já aplicada no código ou na infraestrutura.
- **Aprovada**: escolhida pelo usuário; será aplicada na fase indicada.
- **Proposta**: recomendação da Fase 2; vale quando a fase for aprovada.

Referências como "§8.1.9" apontam para seções de [PROMPT-MASTER.md](PROMPT-MASTER.md).

---

## Tomadas (Fase 1)

### D-001 — Monorepo com `backend/` e `frontend/` (07/12/2026)
**Contexto:** um único artefato de produção serve a API e o front-end.
**Decisão:** um repositório com as duas pastas; o `Dockerfile` da raiz compila as duas e embute o front-end no jar.
**Consequências:** versionamento e deploy juntos, com uma única CI. O front-end não é publicado separadamente.

### D-002 — CDS na imagem Docker (07/12/2026)
**Contexto:** o Render free tem 0,1 CPU. Medido localmente nesse limite, o Spring Boot levava cerca de 120 s para subir.
**Decisão:** gerar um arquivo CDS (Class Data Sharing) por treino no build da imagem.
**Consequências:** a subida caiu para ~46 s localmente; no Render real, 22,3 s. O build fica um pouco mais longo, e o arquivo vale só para a imagem em que foi gerado.

### D-004 — Pool pequeno e sem conexões ociosas (07/12/2026)
**Decisão:** Hikari com no máximo 3 conexões, `minimum-idle=0` e `max-lifetime` de 4 min.
**Motivo:** permite ao Neon escalar a zero (economiza as 100 CU-horas mensais) e evita reutilizar conexões mortas após a suspensão. Na Fase 1, o pool reconectou sozinho depois de o banco voltar.

### D-005 — Flyway com novas tentativas de conexão (07/12/2026)
**Contexto:** medido na Fase 1: sem banco na subida, o Flyway derrubava a aplicação.
**Decisão:** `connect-retries=6`, com espera crescente de até 10 s entre as tentativas.
**Consequências (medidas, §2.8 do relatório da Fase 1):** com o banco atrasado ~40 s, a aplicação espera e sobe. Se o banco nunca aparecer, ela desiste em **~176 s** com exit 1, e o Render reinicia o container. Se a cota do Neon estiver esgotada, a aplicação fica nesse ciclo até o mês seguinte (documentado em LIMITACOES.md).

---

## Aprovadas pelo usuário (07/12/2026)

### D-003 — Spring Boot 4.x no lugar de 3.5
**Contexto:** o §4 pede Spring Boot 3.x, mas a linha 3.x está sem correções de segurança gratuitas (o Spring Initializr só oferece 4.x).
**Decisão:** migrar para a versão 4.x estável mais recente **como primeira tarefa da Fase 3**, enquanto o código ainda é só o esqueleto.
**Consequências:** junto vêm Spring Security 7, Hibernate 7 e Jackson 3. Exemplos e respostas da internet escritos para a 3.x podem não servir. A CDS e as medições da Fase 1 precisam ser **refeitas** com a nova versão, porque a subida pode mudar.

### D-007 — Recuperação de senha sem e-mail
**Contexto:** o Render bloqueia SMTP (portas 25, 465 e 587). Um provedor por API seria uma dependência e uma conta novas.
**Decisão:**
- **Motorista:** o gestor gera um **código de redefinição** de uso único, válido por 24 h, e o repassa por um canal que já usa (WhatsApp, por exemplo). O motorista informa o código e a nova senha.
- **Gestor:** com mais de um gestor ativo, um redefine a senha do outro (D-010). Para o caso de haver **um único gestor**, ele recebe **10 códigos de emergência** ao criar a conta, exibidos uma única vez (como os códigos de reserva da autenticação em dois fatores).
**Consequências:** custo zero e nenhuma dependência nova. Se o único gestor perder a senha e os códigos, a recuperação exige um procedimento manual no banco, que será documentado na Fase 9.

### D-010 — Mais de um gestor, por promoção
**Contexto:** o §15 (Fase 6) pede o teste "dois gestores editando a mesma viagem", mas o §6 só cria o primeiro gestor e não dá ao gestor o poder de criar outro.
**Decisão:** um gestor ativo pode **promover** um usuário ativo a GESTOR, confirmando a própria senha. A promoção vai para a auditoria. O cadastro público continua criando só MOTORISTA inativo. Um gestor não pode rebaixar ou desativar a si mesmo, para que nunca fique zero gestor ativo.
**Consequências:** a regra "não permitir elevação de privilégios por alteração de requisições" continua valendo: o papel nunca vem do corpo da requisição de cadastro, só desse caso de uso.

### D-011 — Gestor inicia ou finaliza a viagem em nome do motorista
**Contexto:** o §9.4 dá esses campos ao motorista. Se o motorista estiver sem aparelho, a viagem ficaria parada.
**Decisão:** o gestor pode iniciar ou finalizar a viagem informando KM, data e uma **justificativa obrigatória**. O evento vai para o histórico da viagem e para a auditoria, com a indicação "em nome do motorista".
**Consequências:** se o motorista, ao mesmo tempo e offline, também iniciar ou finalizar a mesma viagem, a operação dele chega numa viagem que já mudou de estado e é tratada como conflito (SINCRONIZACAO.md, §6).

---

## Aprovadas com a Fase 2 (07/12/2026)

Propostas na especificação e aprovadas pelo usuário junto com a fase.

### D-006 — Autenticação com tokens opacos guardados no PostgreSQL
**Contexto:** a sessão HTTP em memória do projeto anterior se perde a cada reinício ou suspensão do Render, que acontecem várias vezes por dia.
**Alternativas:**
1. JWT assinado: a validação não consulta o banco. Mas a revogação imediata (usuário desativado, aparelho perdido) exige consultar o banco de qualquer forma, e isso anula a vantagem.
2. **Token opaco** (256 bits aleatórios) com o hash guardado no PostgreSQL. Cada requisição consulta a sessão e o usuário, o que custa ~2 ms medidos na Fase 1 com Render e Neon na mesma região.

**Decisão:** alternativa 2. Detalhes em SEGURANCA.md: token de acesso de 30 min no cabeçalho `Authorization`, token de renovação de 30 dias **rotativo** em cookie `HttpOnly`, uma sessão por aparelho e detecção de reuso.
**Consequências:** desativar um usuário corta o acesso **na hora**, sem esperar o token expirar. Nenhuma biblioteca de JWT entra no projeto.

### D-008 — O gestor opera offline como o motorista
**Contexto:** o §9.1 exige que "todas as operações autorizadas pelo papel" funcionem offline.
**Decisão:** o aparelho do gestor guarda **todos os dados da frota** e executa offline todas as operações do papel, com estas exceções, que dependem do servidor:
- login, criação de conta e redefinição de senha;
- consulta da **auditoria completa**, que é volumosa e raramente usada; o histórico de cada viagem fica disponível offline;
- promoção a gestor e geração de códigos de redefinição, que são sensíveis demais para esperar numa fila.

**Consequências:** o primeiro acesso do gestor num aparelho novo baixa todos os dados. A estimativa é de alguns MB para uma frota pequena; será medida na Fase 6.

### D-009 — Bibliotecas do front-end
Critérios: peso, funcionamento offline, licença livre, manutenção ativa. **Licença, tamanho e manutenção de cada uma serão conferidos na fase em que forem adotadas**, antes de instalar.

| Necessidade | Proposta | Fase | Por quê |
|---|---|---|---|
| Interface | **Tailwind CSS 4** + componentes próprios (`<dialog>` nativo) | 3 | Gera CSS no build e não pesa em tempo de execução; já foi usada no projeto anterior |
| Rotas | **React Router** | 3 | Padrão do ecossistema; já foi usada no projeto anterior |
| IndexedDB | **Dexie** | 5 | Migrações por versão de esquema (§9.8) e consultas reativas. A alternativa `idb` é menor, mas obrigaria a escrever as migrações à mão |
| Gráficos | **Chart.js** com `react-chartjs-2`, carregado só no painel | 7 | Desenho em canvas, leve no celular. Recharts (SVG) é a alternativa |
| Excel | **write-excel-file**, carregada sob demanda | 7 | Gera `.xlsx` no aparelho, funciona offline e não pesa no servidor |
| PDF | **Impressão do navegador** com CSS de impressão | 7 | Nenhuma dependência; "Salvar como PDF" existe no Android e no iPhone. Se a experiência não servir, a alternativa é jsPDF |
| Testes | Testing Library, `fake-indexeddb` e Playwright (só desenvolvimento) | 3–5 | Playwright simula offline (`setOffline`) e roda no Chromium já instalado na máquina |

**Por que Excel e PDF no aparelho, e não no servidor:** bibliotecas como Apache POI pesam na memória e na subida com 0,1 CPU, e exportar no aparelho funciona offline.

### D-012 — No máximo uma viagem em andamento por motorista (§8.1.9)
**Decisão:** cada motorista tem **no máximo uma** viagem `EM_ANDAMENTO`, e cada caminhão também (§8.1.8). As duas regras são garantidas por **índices únicos parciais** no banco, além da validação no domínio.
**Por quê:** um motorista dirige um caminhão de cada vez. Com uma viagem ativa, a tela "Lançar despesa" já sabe a que viagem a despesa pertence, o que significa menos toques e menos erros offline.
**Consequências:** ao iniciar uma viagem offline com outra ainda aberta, o aplicativo avisa na hora. Se o servidor recusar, a operação vai para Pendências.

### D-013 — Indicadores financeiros calculados no aparelho; invariantes no servidor
**Contexto:** o painel precisa funcionar offline (§9.1), e o §17 pede para evitar duplicação de regras.
**Decisão:**
- As **fórmulas de indicadores** (§8.5) têm **uma única implementação**, em TypeScript, usada pelo painel, pelo detalhe da viagem e pelas exportações.
- As **invariantes** (valor > 0, recebimentos ≤ frete, KM final ≥ KM inicial etc.) ficam no **domínio Java** e são revalidadas em todo push.
- Os cálculos usam **centavos inteiros (`BigInt`)**, nunca `number` de ponto flutuante.

**Consequências:** o servidor não expõe endpoints de indicadores. Se isso for necessário no futuro (integração contábil, por exemplo), a fórmula passa a existir também em Java, e os dois lados são testados com os **mesmos casos em JSON**.

### D-014 — Sequência de alterações serializada no banco
**Contexto:** o §7.11 pede uma sequência monotônica para a sincronização incremental. Uma `SEQUENCE` comum tem uma armadilha: duas transações pegam os números 10 e 11, a 11 é gravada primeiro, um cliente lê "até a 11", e a 10 aparece depois e é **perdida** por esse cliente.
**Decisão:** toda transação que grava alterações sincronizáveis pega um `pg_advisory_xact_lock` antes de gerar o número. Assim os números ficam na ordem em que as gravações são confirmadas.
**Consequências:** as gravações sincronizáveis passam a ser feitas uma de cada vez. Para uma frota pequena (poucas gravações por minuto), o impacto é desprezível. Se a escala crescer, o mecanismo pode ser trocado sem mudar o protocolo.

### D-015 — Operações de sincronização como comandos com valor-base por campo
**Contexto:** o §9.5 exige combinar alterações em campos diferentes e acusar conflito no mesmo campo.
**Decisão:** o aparelho nunca envia "o registro inteiro". Ele envia **comandos** (`INICIAR_VIAGEM`, `REGISTRAR_DESPESA`...) e, nas edições, **cada campo alterado com o valor que o aparelho via antes** (o valor-base). O servidor aplica o campo se o valor atual ainda for o valor-base. Se não for, registra um conflito daquele campo e aplica os demais.
**Consequências:** o exemplo obrigatório do §9.5 funciona sem conflito, porque o gestor muda `valor_frete` e o motorista muda `status`, `km_final` e `data_chegada`. O `@Version` continua existindo para proteger contra gravações simultâneas no próprio servidor. Detalhes em SINCRONIZACAO.md.

### D-016 — IndexedDB sem criptografia própria na primeira versão (§9.8, "avaliar criptografia")
**Avaliação:** cifrar com WebCrypto exige uma chave. Se ela ficar guardada no próprio aparelho, a proteção é quase nula. Se vier de um PIN digitado a cada abertura, o motorista ganha um passo a mais a cada uso.
**Decisão:** não cifrar na primeira versão. A proteção vem de: **minimização** (o aparelho do motorista não recebe dado financeiro restrito); um **banco separado por usuário**; **revogação remota** do aparelho pelo gestor; e o **bloqueio de tela** do próprio celular.
**Consequências:** quem desbloquear o celular de um gestor, com o aplicativo instalado, vê os dados da frota. Isso fica documentado em LIMITACOES.md. Um PIN do aplicativo pode entrar na Fase 10.

### D-017 — Período dos indicadores pela data de saída da viagem
**Decisão:** os indicadores de um período consideram as viagens `EM_ANDAMENTO` e `CONCLUIDA` cuja **data de saída** cai no período, com **todas** as despesas e **todos** os recebimentos válidos dessas viagens. As **viagens planejadas** ficam fora, porque ainda não aconteceram.
**Por quê:** se as despesas fossem contadas pela data delas, uma viagem que cruza a virada do mês teria o frete em um mês e parte das despesas em outro, e o lucro mensal ficaria distorcido. Usando o mesmo critério para tudo, as identidades **lucro = faturamento − despesas** e **a receber = faturamento − recebido** valem em qualquer recorte.
**Consequências:** o "saldo de caixa" do painel é o caixa **das viagens do período**, e não um fluxo de caixa por data de pagamento. Um fluxo de caixa por data pode entrar na Fase 10. Detalhes em REGRAS-NEGOCIO.md, §9.5.

### D-018 — Despesas sempre vinculadas a uma viagem
**Decisão:** toda despesa pertence a uma viagem (§7.4). A "despesa administrativa" do §6.1 é uma despesa lançada **pelo gestor** numa viagem, inclusive depois de finalizada ou cancelada. Custos fixos sem viagem (seguro, IPVA, salário) **ficam fora do escopo** atual.
**Consequência a ser conhecida:** o custo/KM do sistema é **custo operacional de viagem**, não custo total da frota. A tela vai indicar isso. Custos fixos são candidatos à Fase 10.

### D-019 — BCrypt para senhas
**Decisão:** BCrypt, que já vem no Spring Security. O Argon2 exigiria a biblioteca BouncyCastle e usa muita memória por tentativa, o que é arriscado com 512 MB.
**Medido na Fase 3** (container com 0,1 CPU, mediana de 5): custo 10 = 795 ms, 11 = 1.496 ms, 12 = 2.805 ms. **Escolhido: 10.** O custo 11 dobraria a espera de todo login, e três logins simultâneos já fariam o último esperar ~4,5 s. Contra força bruta online, quem protege é o limite de tentativas (D-020); o BCrypt protege o caso de vazamento do banco. Ajustável por `BCRYPT_CUSTO` sem recompilar (hashes antigos continuam válidos, porque o custo fica gravado no próprio hash).

### D-020 — Limite de tentativas de login guardado no PostgreSQL
**Decisão:** as tentativas ficam numa tabela, e não em memória como no projeto anterior.
**Por quê:** em memória, o contador zera a cada reinício do Render. A tabela é pequena e é limpa automaticamente.

### D-021 — Service Worker escrito à mão
**Decisão:** adaptar o Service Worker do projeto anterior, que é simples, correto e sem dependências (relatório da Fase 1, §3, item 10), acrescentando: uma lista de arquivos gerada no build, um cache versionado por build e uma atualização **sem `skipWaiting` automático** quando houver operações pendentes (cenário J).
**Alternativa descartada:** `vite-plugin-pwa`, porque traz o Workbox e mais configuração do que o projeto precisa.

### D-022 — Limpeza do banco de produção antes da primeira migração real
**Contexto:** a POC da Fase 1 aplicou `V1__poc_registro.sql` na branch `production` do Neon.
**Decisão:** no início da Fase 3, antes de qualquer migração real, apagar a tabela `poc_registro` e a `flyway_schema_history` da branch `production`, depois de conferir que só há dados da POC. Isso será feito com a autorização do usuário.

## Decisões aprovadas no início da Fase 4 (07/12/2026)

### D-023 — Viagem concluída não pode ser cancelada
**Decisão:** o cancelamento vale só para `PLANEJADA` e `EM_ANDAMENTO`, como no §8.6. Uma viagem concluída lançada por engano é corrigida com justificativa, e o histórico mostra o que mudou.
**Motivo:** uma viagem concluída já gerou faturamento, despesas e KM. Cancelá-la tiraria tudo isso dos indicadores de uma vez, sem rastro do porquê de cada número.

### D-024 — A tabela `alteracoes` é alimentada desde a Fase 4
**Decisão:** toda gravação de caminhão, viagem, despesa, recebimento, histórico e usuário registra uma linha em `alteracoes` (D-014) na mesma transação. As rotas `/api/sync` continuam na Fase 5.
**Motivo:** sem isso, os dados criados na Fase 4 não entrariam no pull incremental, e a Fase 5 precisaria de uma migração para reconstruir esse histórico.
**Cuidado:** o bloqueio que ordena a sequência (D-014) é pego **no fim** do caso de uso, logo antes do commit, para segurar a fila o menor tempo possível.

### D-025 — Lucro e margem por viagem já na Fase 4
**Decisão:** as fórmulas de REGRAS-NEGOCIO.md §9.2 são implementadas em TypeScript, com centavos em `BigInt` (D-013), e exibidas na ficha da viagem do gestor. Totais por período, motorista e caminhão, gráficos e exportações ficam na Fase 7.

### D-026 — `dispositivoId` da operação é o identificador do aplicativo
**Decisão:** na operação offline, `dispositivoId` é o UUID que o próprio aplicativo sorteou na instalação (`frota.aparelho`), não o `id` interno da tabela `dispositivos`. O servidor busca o identificador do aparelho da sessão e compara.
**Motivo:** o aparelho nunca recebe o `id` interno, e criar mais um dado só para isso seria redundante. Em `operacoes_processadas.dispositivo_id` continua gravado o `id` interno (chave estrangeira).

### D-027 — Transição repetida com os mesmos valores é aceita sem efeito
**Decisão:** iniciar ou finalizar uma viagem que já está nesse estado, com os mesmos KM e data, devolve sucesso sem gravar nada; com valores diferentes, recusa com `VIAGEM_JA_INICIADA`/`VIAGEM_JA_FINALIZADA` mostrando o que ficou registrado. Vale também para as rotas online.
**Motivo:** decisão 1 do plano da Fase 5. É o caso típico de o gestor ter registrado em nome do motorista enquanto ele estava sem sinal: o mesmo fato não é erro, e um fato diferente precisa de explicação, não de "transição inválida".

### D-028 — Na Fase 5, correção de despesa que bate com outra alteração vira recusa
**Decisão:** `CORRIGIR_DESPESA` compara campo a campo com o valor-base. Campo mudado por outra pessoa para um terceiro valor → `REJEITADA` (`DESPESA_ALTERADA`), e a pendência fica com o motorista. Na Fase 6 isso passa a `CONFLITO`, resolvido pelo gestor.
**Motivo:** a tela de conflitos do gestor é da Fase 6; recusar com mensagem clara é seguro e não perde nada (os dados da operação ficam guardados).

### D-029 — Navegação do Service Worker: rede por até 3 s, depois a cópia guardada
**Decisão:** ao abrir uma página, o Service Worker tenta o servidor por até 3 s; sem resposta (ou sem internet), usa o `index.html` guardado daquela versão.
**Motivo:** "rede primeiro" puro deixaria o motorista 30 a 50 s numa tela branca quando o Render está dormindo. A cópia guardada é da mesma versão do código já instalado, e a versão nova continua chegando pelo aviso "Nova versão disponível".

### D-030 — Lista de municípios do IBGE embutida no aplicativo
**Decisão:** o autocompletar de cidade usa a lista oficial do IBGE (5.571 municípios no formato `Cidade/UF`), baixada uma vez da API pública e guardada em `frontend/src/dados/municipios.json`. Ela é carregada em arquivo separado, só quando um campo de cidade aparece.
**Motivo:** funciona offline e não depende de um serviço externo em tempo de uso. São 100 KB (32 KB comprimidos) que o motorista nem baixa. Para atualizar, quando surgir município novo, basta gerar o arquivo de novo.

### D-031 — Valores diferentes no mesmo dado viram conflito, não recusa (substitui D-027 e D-028 em parte)
**Decisão:** a partir da Fase 6, a correção de despesa com um terceiro valor e a transição de viagem já feita com outros KM ou data geram **CONFLITO** por campo, para o gestor decidir. Mesmos valores continuam aceitos sem efeito. Para o motorista, `CONFLITO` não é recusa: a operação sai da fila e a tela avisa que o gestor vai decidir.
**Motivo:** na Fase 5, a recusa deixava o problema com quem não pode resolvê-lo (o motorista). O conflito guarda as três versões (base, servidor e proposta) e leva a decisão a quem pode tomá-la, sem sobrescrever nada em silêncio.

### D-032 — Resolver conflito confere o valor que o gestor viu
**Decisão:** a resolução manda `atualVisto`. Se o valor do servidor mudou desde que a tela abriu, a resposta é 409 `VALOR_MUDOU` e o gestor decide de novo.
**Motivo:** sem isso, um segundo conflito no mesmo campo, ou uma edição feita em outra aba, seria apagado por uma decisão tomada sobre um valor velho.

### D-033 — Despesa da pendência lançada com o mesmo identificador
**Decisão:** "Lançar como administrativa" cria a despesa com o **mesmo ID** que o aparelho do motorista gerou.
**Motivo:** se o motorista reenviar a despesa, por exemplo pela tela de Pendências dele, o servidor recusa o ID repetido em vez de duplicar o gasto.

### D-034 — Pull do gestor com os mesmos DTOs das rotas online
**Decisão:** cada módulo implementa `FormatoDoGestor` na própria camada `api`, reaproveitando o DTO da rota online. O módulo de sincronização recebe a lista de implementações e não conhece nenhum DTO.
**Motivo:** com um formato só, as telas leem os mesmos campos com ou sem internet, e um campo novo numa rota não "esquece" de chegar ao aparelho. O teste de contrato compara item a item o pull com a rota online. A alternativa (DTOs próprios da sincronização) duplicaria os formatos e violaria a regra de arquitetura entre módulos.

### D-035 — Totais da viagem do gestor somados no aparelho
**Decisão:** no aparelho, `totalDespesas` e `totalRecebido` são somados a partir das despesas e recebimentos guardados (com a fila aplicada), e não lidos da viagem.
**Motivo:** a viagem só volta pelo pull quando ela muda; um pedágio lançado pelo motorista não muda a viagem, e o total guardado ficaria velho. Somar no aparelho também mostra na hora o efeito do que está na fila. Mesma regra do servidor: canceladas e estornados não entram (D-013).

### D-036 — Caminhão editado em dois aparelhos: recusa, não conflito
**Decisão:** `ALTERAR_CAMINHAO` combina por campo; se o mesmo campo mudou nos dois lugares, a operação é recusada (`CAMINHAO_ALTERADO`) e vai para as Pendências de quem editou.
**Motivo:** o cadastro de caminhão é pequeno, raro de editar e fácil de refazer; uma tela de conflitos só para ele não se paga. A recusa não sobrescreve nada em silêncio, que é a regra que importa.

### D-037 — Recusa vista na hora não vai para Pendências do gestor
**Decisão:** quando o gestor está com internet e o servidor recusa a ação, o erro aparece no próprio formulário e a operação recusada sai das Pendências locais. Só as recusas que chegam depois (de algo feito sem internet) ficam em Pendências.
**Motivo:** a pessoa já leu o erro e corrige ali mesmo; manter a pendência obrigaria a descartar algo já resolvido. O motorista mantém o comportamento da Fase 5 (aprovado). No servidor, a operação recusada continua registrada.

### D-038 — Painel calculado no servidor, com as fórmulas conferidas contra o aparelho
**Contexto:** a D-013 pôs as fórmulas só no aparelho, porque o painel precisaria funcionar offline. Na Fase 7 o usuário aprovou o painel **só online** (decisão B): somar meses de viagens no celular exigiria baixar tudo para o aparelho, e o gestor consulta o painel com internet.
**Decisão:**
- Módulo `relatorios`, só leitura: lê as tabelas por SQL e não chama nem é chamado por outro módulo (ArchUnit).
- Resultado: só viagens concluídas, pelo mês da chegada. Caixa: pela data de cada recebimento e despesa. Viagens em andamento e planejadas aparecem num bloco separado. Canceladas ficam fora do resultado, mas o dinheiro que saiu nelas entra no caixa.
- Consumo agregado: só com as viagens que têm litros informados, para não inflar o km/L.
- A exceção prevista na D-013 se cumpre: as fórmulas existem em Java e em TypeScript, testadas com os **mesmos casos** em `frontend/src/servicos/casos-indicadores.json`.
**Consequências:**
- O painel não abre sem internet.
- A ficha da viagem continua calculando no aparelho, também offline.
- O Excel sai dos mesmos números da tela, gerados no servidor com o Apache POI.

### D-039 — Sessões e tentativas de login ficam fora do backup
**Decisão:** o pg_dump leva a **estrutura** de `sessoes` e `tentativas_login`, mas não os dados (`--exclude-table-data`). Todas as outras tabelas vão inteiras, inclusive `codigos_redefinicao`, que guarda os códigos de emergência do gestor.
**Motivo:** um backup antigo restaurado não pode ressuscitar sessões já revogadas, como a de um aparelho revogado pelo gestor. Depois de uma restauração, todos entram de novo com a senha. As operações pendentes continuam no aparelho e são enviadas depois do login.

### D-040 — Restauração de verdade só num banco vazio
**Decisão:** o comando `restaurar` recusa um destino que já tenha qualquer tabela e exige `--confirmar` com o nome do banco de destino. A restauração roda numa única transação (`pg_restore --single-transaction`) e termina trocando a época de sincronização.
**Motivo:** com essa regra, não existe caminho que apague a produção. O banco antigo continua intacto até o dono trocar o endereço no Render, e a troca pode ser desfeita. No Neon, criar um banco ou uma branch nova é gratuito.

### D-041 — Resultado do backup no próprio banco, com um papel que só lê e insere
**Decisão:**
- A ferramenta grava cada execução na tabela `backups` (V5).
- O sistema mostra ao gestor uma faixa vermelha quando: o backup nunca rodou; a última execução falhou; o último sucesso tem mais de 36 h; ou o último teste de restauração falhou.
- Um único papel, `backup_frota`, faz as duas coisas: `pg_read_all_data` mais `INSERT` em `backups`, e nada além disso.
- O gestor vê a etapa que falhou; a mensagem técnica fica só no log do Actions.

**Motivo:**
- O e-mail do GitHub depende de alguém ler a caixa de entrada; a faixa aparece no sistema que o gestor usa todo dia.
- O limite de 36 h também pega o caso em que o GitHub desliga o agendamento depois de 60 dias sem commits.
- No plano havia dois papéis (leitura e inserção). Um só reduz os Secrets à metade sem dar poder de alteração: o teste confere que UPDATE, DELETE, CREATE e INSERT em outras tabelas são recusados.

### D-042 — Ferramenta de backup dentro do mesmo .jar, testada com pg_dump e rclone reais
**Decisão:**
- O código de backup do Sistema-Loja foi portado para `backup.ferramenta`: criptografia STREAM, pacote com manifesto, retenção, envio com `.parcial` e conferência de hash.
- O que mudou: o MySQL foi trocado pelo PostgreSQL, e a configuração passou a vir só de variáveis `BACKUP_*`. A trava de execução e o agendador interno saíram, porque o `concurrency` e o `schedule` do Actions fazem esses papéis.
- A ferramenta roda pelo mesmo `.jar`, com outra classe principal (`PropertiesLauncher`), e não usa Spring nem outros módulos (ArchUnit).
- O pg_dump lê o instantâneo exportado por uma transação REPEATABLE READ. Na mesma transação, a ferramenta tira a "impressão digital" do banco: linhas por tabela, totais de despesas e recebimentos válidos, hash dos totais de cada viagem, maior `seq` e histórico do Flyway. A restauração só vale se a impressão do banco restaurado for idêntica.
- Os testes usam PostgreSQL 17, pg_dump 17 e rclone de verdade; o "Drive" é um remote do tipo local. No CI as ferramentas são obrigatórias. No Windows sem cliente do PostgreSQL, o pg_dump roda num contêiner (`pg-docker.sh`).

**Motivo:**
- O prompt master manda reaproveitar a estratégia da loja depois de verificar a implementação real dela, e ela tinha testes de verdade.
- "O arquivo chegou ao Drive" não prova nada; a impressão digital prova que os dados voltam iguais.

**Consequência:** a conexão do backup precisa ser a **direta** do Neon (host sem `-pooler`), porque o instantâneo exige uma transação aberta. A ferramenta recusa o pooler com uma mensagem clara.

### D-043 — Gestor que toca em "Sair" leva os dados da frota embora do aparelho
**Contexto:** a D-016 (sem criptografia local) foi reavaliada na Fase 9 e mantida: uma chave guardada no próprio aparelho quase não protege, e um PIN a cada abertura fica como ideia para a Fase 10. Faltava um jeito simples de não deixar fretes, recebimentos e lucro num celular emprestado ou vendido.
**Decisão:** quando o **gestor** toca em "Sair", o banco local dele (`frota-u-<id>`) e o perfil offline são apagados, **desde que nada esteja na fila nem recusado**. Com algo pendente, nada é apagado: a tela já pede confirmação ("registros ainda não foram enviados") e a fila é enviada quando ele entrar de novo. O **motorista** mantém os dados: não recebe dado financeiro restrito e precisa reabrir offline na estrada.
**Consequências:** o gestor que entra de novo naquele aparelho baixa a frota outra vez (uma carga inicial). Fechar o aplicativo sem tocar em "Sair" não apaga nada.

### D-044 — Limite do corpo no servidor (256 KB / 64 KB) e lote por tamanho no aparelho
**Decisão:** um filtro (`LimiteDoCorpo`) recusa com **413 `CORPO_GRANDE`** os envios acima de 256 KB em `/api/sync/push` e de 64 KB nas demais rotas, antes de o JSON ser lido. O aparelho monta lotes de no máximo 100 operações **e** 200 KB.
- **Correção em 09/12/2026 (teste no celular da 10.8b):** a rota de envio de anexo (`POST /api/anexos`, D-057) tinha ficado com o limite de 64 KB, e as fotos de celular (177 KB e 488 KB) eram recusadas com 413. Ela passou a ter **6 MB**, o mesmo teto do multipart (5 MB por arquivo). Os testes da 10.8a não pegaram porque o MockMvc não declara o `Content-Length` do multipart, e o filtro só lia um corpo vazio. O teste novo declara o tamanho como o servidor real.
**Por quê:** com 512 MB de RAM, um corpo gigante (por erro ou de propósito) não pode chegar ao Jackson. A folga de 56 KB no aparelho cobre o envelope do JSON e as diferenças de contagem de bytes.

### D-045 — Recuperação do único gestor por um script SQL com pgcrypto
**Contexto:** D-007 deixou para a Fase 9 o caso "único gestor perdeu a senha e os códigos".
**Decisão:** `infra/recuperacao/recuperar-gestor.sql`, rodado pelo dono no SQL Editor do Neon. Um único bloco `DO` confere que o e-mail é de um gestor ativo, grava o hash BCrypt (custo 10) gerado pelo `pgcrypto` dentro do próprio banco, encerra as sessões, libera o limite de tentativas e registra na auditoria. A extensão é criada e removida pelo próprio script.
**Por quê:** nenhum código novo no servidor (uma "rota de recuperação" seria uma porta a mais) e nenhuma ferramenta a instalar. O teste `RecuperacaoManualDoGestorTest` roda o arquivo real e faz login com a senha nova, o que prova que o hash do pgcrypto (`$2a$`) é aceito pelo BCrypt do Spring.
**Consequência:** a senha temporária fica no histórico do SQL Editor; o guia manda trocá-la logo depois.

### D-046 — Aviso de espaço pelo tamanho do banco, a partir de 70%
**Decisão:** `GET /api/gestor/espaco` mede `pg_database_size(current_database())` contra `BANCO_LIMITE_MB` (padrão 1024) e o gestor vê uma faixa a partir de 70% (90% = crítico). A consulta é leve e só acontece com o gestor usando o aplicativo (abre + a cada 30 min).
**Por quê:** a API do Neon daria o número exato que ele cobra, mas exigiria uma chave de API guardada no Render. A medida do PostgreSQL é parecida; a folga de 30% cobre a diferença.

### D-047 — Instalação, servidor dormindo e domínio (Fase 9)
- **Convite de instalação:** Android e Chrome no computador recebem o botão "Instalar aplicativo" (evento `beforeinstallprompt`, capturado em `main.tsx` porque chega antes de qualquer tela); o iPhone recebe os 3 passos do Safari. "Agora não" esconde o convite por 30 dias; em "Minha conta" ele continua disponível.
- **Ícones:** PNGs gerados uma vez do `icone.svg` com o Chromium já instalado, sem dependência nova. O desenho definitivo fica para a Fase 10.
- **Render dormindo:** aceito (LIMITACOES.md). Um "pinger" a cada 10 min gastaria ~4.300 min/mês de Actions (limite grátis: 2.000) ou exigiria conta num serviço externo.
- **Domínio curto:** fora desta fase. É pago e precisa de autorização; OPERACAO.md §8 diz o que seria preciso.

### D-048 — Menu sanduíche e observação da finalização separada (Fase 10, etapa 10.1)
- **Menu:** abas principais à vista e um botão "Menu" com Alertas de KM, Minha conta e Sair. No celular do **gestor** (6 abas), as abas principais também vão para o menu, e os contadores escondidos (Decisões, Pendências) aparecem no botão. O motorista (2 abas) as mantém à vista. O estado "aberto" é derivado da rota em que o menu abriu: trocar de tela fecha sem efeito colateral.
- **Observação da finalização:** coluna própria `viagens.observacoes_finalizacao` (V6), e não o campo `observacoes`, que é do gestor e entra em conflito na sincronização. Escrita só na finalização (online ou pela fila, campo opcional `observacao`); a repetição da mesma finalização mantém a primeira. Visível para motorista e gestor.
- **Lembrete:** antes de finalizar, um resumo do que foi lançado (despesas, abastecimentos e litros, sem arredondar) e alertas sobre o consumo. O motorista tem "Lançar o que faltou", que abre a despesa sem perder o que já foi digitado; o gestor só vê o resumo (o formulário dele fecha ao abrir outro painel).

### D-049 — Categorias novas e responsável pela multa (Fase 10, etapa 10.2)
- **Categorias:** `TROCA_PECAS` ("Troca de peças") e `REPARO` ("Reparos"), com códigos curtos para caber na coluna de 12 caracteres sem mudar o tipo dela (V7). As 8 antigas continuam; nenhuma linha mudou.
- **Responsável:** coluna `despesas.responsavel_id` (V7), um usuário já cadastrado, sem tabela de funcionários. Opcional (as multas antigas não têm) e só em multa (`CHECK`). Só o gestor define, online ou offline pela fila; ele escolhe entre ativos e desativados, porque um ex-motorista continua respondendo pela multa que tomou.
- **Visibilidade (decisão do dono):** o motorista só vê o responsável quando é ele mesmo, e nesse caso a multa entra nas despesas dele, mesmo lançada pelo gestor. Quando quem lançou foi o gestor, o motorista não corrige nem cancela essa multa (DS5). Se o gestor aponta outra pessoa numa multa que o próprio motorista lançou, ele continua vendo a despesa, sem o nome. A filtragem é feita no servidor (API e pull).
- **Volta atrás:** só é simples antes de alguém usar as categorias novas; depois, só correção para a frente.

### D-050 — Coleta e entrega detalhadas e valores da carga (Fase 10, etapa 10.3)
- **Colunas novas e opcionais (V8)**, em vez de separar cidade e UF: `origem` e `destino` continuam "Cidade/UF". Separar exigiria adivinhar cidade e UF no texto livre das viagens antigas e mudar o Painel e o Excel. Nenhuma linha foi alterada.
- **Data prevista:** é a de **entrega** (decisão do dono).
- **Valores da carga e outros valores:** só o gestor vê (filtrado nos DTOs e no pull do motorista, com teste de contrato). São **informativos**, decisão do dono: não entram no lucro nem no "a receber".
- **O motorista vê** local, endereço, informações e data prevista, porque precisa chegar ao lugar certo. Só o gestor edita.
- **Volta atrás:** segura; a versão anterior ignora as colunas novas.

### D-051 — O motorista vê todas as despesas da viagem e o consumo médio (Fase 10, etapa 10.4)
- **Visibilidade (decisão A do plano, aprovada pelo dono):** o motorista recebe todas as despesas das viagens dele, inclusive as do gestor e as canceladas (riscadas, com o motivo). Substitui a regra anterior ("só as que ele lançou"). Despesa não é dado financeiro restrito; frete, recebimentos e lucro continuam fora.
- **Quem altera:** não muda. O campo `lancadaPorVoce`, só na visão do motorista, diz à tela onde mostrar "Cancelar"; o servidor recusa as outras com 422 `DESPESA_DE_OUTRA_PESSOA`.
- **Total:** calculado no aparelho a partir da lista; o `totalDespesas` continua fora do DTO do motorista.
- **Troca de motorista:** o módulo de viagens publica `MotoristaDaViagemTrocado` na mesma transação, e o financeiro reenvia as despesas ao novo motorista e as tira do anterior.
- **Consumo médio:** mesmo texto para os dois papéis. Sem KM final, "Calculado ao finalizar a viagem"; sem litros, "Não é possível calcular: …". Nunca estima.

### D-052 — Identidade visual inspirada no Lavacar Gestão, com tema por papel (Fase 10, etapa 10.5)
- **Origem:** o dono pediu um sistema "parecido com o app Lavacar Gestão, a estilização". O estilo foi tirado da folha de estilos e dos layouts do próprio Lavacar instalado (`tema-escuro.css`): azul-marinho `#0A0F1D`, azul `#5B8CFF`, verde para entradas, vermelho para despesas, amarelo `#F5C451` só na ação principal, painéis de vidro com cantos de 24 px, navegação em pílula com a tela atual em branco, fontes Inter e Sora.
- **Tema por papel (aprovado pelo dono):** gestor no tema escuro; motorista no tema claro, com a mesma identidade (barra azul-marinho, marca, botões azuis e amarelos, fontes), mas com painéis sólidos e alto contraste para ler no sol. O papel define o tema (`data-tema` no `<html>`); o aparelho lembra o último para a tela de entrada.
- **Mudança em 09/12/2026 (pedido do dono):** as telas sem login (entrar, criar conta, aguardando, recuperar senha) usam **sempre o tema escuro**, o padrão do sistema. O aparelho continua lembrando o tema do último papel, para o app logado do motorista abrir claro sem piscar.
- **Cores, mudança em 09/12/2026 (pedido do dono):** o aviso de nova versão, a faixa de sincronização e o quadro do anexo na fila deixaram o amarelo e usam o azul do sistema.
- **Vidro só em telas grandes (decisão D):** desfoque real (`backdrop-filter`) a partir de 1024 px e só no tema escuro. No celular os painéis são sólidos. Quem pede "reduzir transparência" no sistema também recebe painéis sólidos; vidro dentro de vidro não desfoca de novo. Impressão sempre no tema claro.
- **Cores como papéis:** as classes antigas (`asfalto`, `placa`, `linha`…) viraram papéis (texto, azul, borda) que cada tema preenche com variáveis CSS. As telas mudaram de tema sem reescrever cada classe.
- **Fontes:** Inter (400 a 700) e Sora (600), licença OFL, servidas pelo próprio site em `/fontes` e reduzidas aos caracteres do português (cerca de 109 KB no total). Entram no cache offline. Sem Google Fonts, sem dependência nova; a CSP não mudou.
- **Marca:** desenho próprio (caminhão em traço claro, ladrilho grafite com contorno turquesa e um trecho de estrada), no espírito do ladrilho do Lavacar, sem copiar o carro dele. Gera também os ícones do aplicativo instalado.
- **Contraste:** os pares de cor principais ficam entre 4,66:1 e 11,25:1 (WCAG AA). A placa do caminhão fica sempre branca com letras pretas, em qualquer tema.

### D-053 — Abas que dividem o cookie não misturam contas (correção depois da 10.5)
- **Problema (09/12/2026, iPhone do dono):** gestor e motorista no mesmo Safari, com mais de uma aba aberta. O gestor saiu numa aba, o que apagou o banco local dele (D-043), e o motorista entrou. Duas coisas aconteceram na outra aba, que ainda mostrava o gestor:
  - o Dexie **recriou** o banco do gestor;
  - a renovação pelo cookie devolveu o token **do motorista**, sem a aba perceber.

  A sincronização baixou os dados do motorista para dentro do banco do gestor e avançou o cursor. Resultado: viagens no formato do motorista (a tela de Viagens caía com `TypeError`), nenhum caminhão e "Tudo enviado". O banco do servidor estava íntegro (conferido só com leitura). O defeito foi reproduzido com duas abas no Chromium.
- **Correção:**
  - `/api/auth/renovar` devolve `usuarioId`. A aba compara com a dona dela e, se for outra pessoa, não usa o token e volta para a entrada;
  - o pull devolve `usuarioId`, e o aparelho não grava página de outra pessoa;
  - o banco apagado por outra aba fecha sem reabrir (o ouvinte de `versionchange` devolve `false` e impede o padrão do Dexie), e a aba sai da conta com aviso.
- **Aparelhos já afetados:** uma recarga única (`meta.recarga = 10.5.1`). Na primeira rodada com internet, os dados vindos do servidor são trocados pelos novos **na mesma transação da primeira página**. Sem internet, nada é apagado; a fila nunca é apagada.
- **Risco coberto também no sentido inverso:** uma aba do motorista que recebesse o token do gestor guardaria dados financeiros no armazenamento do aparelho. As mesmas conferências impedem isso.

### D-054 — Viagem concluída conta no lucro mesmo com chegada "prevista" (correção depois da 10.5)
- **Problema (09/12/2026):** a viagem de teste foi finalizada hoje com a chegada em 17/12, usada como previsão. O Painel conta as concluídas pela data de chegada, e o período padrão termina hoje. Por isso a viagem ficou fora do lucro operacional.
- **Decisão do dono:** viagem concluída conta, mesmo que antes da data prevista.
- **Painel e planilha:** a data da viagem no período passa a ser `LEAST(data_chegada, dia de finalizado_em em Brasília)`. O dia da finalização vem do relógio do servidor, então o relógio do celular não interfere. Uma finalização feita sem internet e enviada dias depois continua contando pela chegada informada, que é a mais antiga das duas. Nenhum dado gravado é alterado, e não há migração.
- **Daqui para frente:** saída e chegada não podem ser depois de hoje (`DATA_NO_FUTURO`, regra V2a), no aparelho e no servidor, inclusive na correção de datas pelo gestor. A previsão tem o campo próprio (data prevista de entrega, 10.3).
- **Risco aceito:** um celular com o relógio adiantado, sem internet, pode aceitar uma data que o servidor depois recusa. A operação vai para Pendências, como as outras recusas.

### D-055 — Comprovante da viagem montado no aparelho; planilha da viagem no servidor (etapa 10.6)
- **Comprovante em PDF:** uma página do app pronta para impressão, salva em PDF pelo próprio navegador (o mesmo recurso do Painel). É montada com os dados do aparelho, então **funciona sem internet**, e não precisa de biblioteca nova.
- **Separação por papel:** a via do motorista é montada com os dados que o servidor mandou para ele, que nunca trazem frete, recebimentos ou lucro (§6). A parte financeira só existe na via do gestor. Há teste de componente conferindo que a via do motorista não mostra nenhum desses textos.
- **Planilha da viagem (Excel):** gerada no servidor, com o Apache POI que já é usado na planilha do Painel. Usa as mesmas regras do Painel: despesas não canceladas, recebimentos não estornados, divisão com 2 casas arredondando meio para cima. Exige internet.
- **Custo aceito:** no iPhone, salvar o PDF passa pela tela de impressão (Compartilhar, Salvar em Arquivos). Não é um download direto.
- **Fica para a 10.8:** as referências dos anexos no comprovante.

### D-056 — Notificações Web Push com fila no banco e criptografia própria (etapa 10.7)
- **Quem recebe:** o motorista, quando uma viagem nova é dele (criada ou passada para ele); os gestores, quando uma viagem é iniciada ou finalizada. Quem fez a ação não recebe. Só recebe quem ativou em "Minha conta".
- **Garantias:** o módulo de viagens publica `ViagemMudouDeEtapa` dentro da transação, e a notificação é gravada na **mesma transação** (tabela `notificacoes`, migração V9). Se a ação for desfeita, a notificação some junto. Reenvios idempotentes não publicam o evento. Uma ação offline é notificada uma vez, quando chega ao servidor.
- **Envio:** periódico, com tentativas em 1, 5, 15 e 60 minutos. Depois de 5 tentativas ou 24 horas, desiste. Resposta 404 ou 410 desativa a inscrição. O reenvio leva a mesma etiqueta (`tag`), e o aparelho substitui em vez de duplicar.
- **Custo do Neon:** o envio só consulta o banco quando sabe que há algo a enviar (depois de um evento, na hora de uma tentativa marcada ou quando o servidor liga). Consultar a cada poucos segundos manteria o Neon acordado e gastaria as horas gratuitas.
- **Sem biblioteca nova:** a cifra (RFC 8291/8188) e o VAPID (RFC 8292) usam só o que o Java traz. A cifra foi conferida byte a byte contra o exemplo do apêndice A da RFC 8291. A alternativa era uma biblioteca de terceiros sem manutenção, que traz outras dependências junto.
- **Privacidade:** o texto leva só rota, placa, motorista, data e hora, nunca valores, porque aparece na tela bloqueada. A mensagem é cifrada para o aparelho, e o serviço de push não consegue lê-la.
- **Segurança:** o servidor só envia para os serviços de push dos navegadores, por HTTPS e sem seguir redirecionamento (evita SSRF). Ao sair da conta, a inscrição do aparelho é cancelada.
- **Configuração:** VAPID_PUBLICA, VAPID_PRIVADA e VAPID_CONTATO no Render. Sem elas, nada é gravado nem enviado, e a tela explica isso.
- **Limites:** no iPhone, só funciona com o app instalado na tela de início (iOS 16.4 ou mais novo). A entrega depende do serviço de push do fabricante, que pode atrasar com o celular em economia de bateria.

### D-057 — Anexos no Google Drive da conta A, pela API web (etapa 10.8)
- **Onde:** os arquivos ficam no Drive da conta A (15 GB grátis); o banco guarda só os dados de cada arquivo (tabela `anexos`, migração V10). Foram descartados o disco do Render, apagado a cada publicação, e o banco Neon, com pouco espaço e que incharia o backup.
- **Acesso:** refresh token OAuth da conta A, com o escopo `drive.file` (só os arquivos criados pelo sistema). O app OAuth precisa estar "Em produção"; em modo de teste, o token expira em 7 dias. Sem biblioteca do Google: o cliente HTTP do Java e a API web v3.
- **Quem vê e quem anexa:** segue as listas do financeiro (D-051). O motorista vê os anexos das despesas da viagem dele e anexa só nas que lançou. Recebimento é só do gestor, e o motorista recebe 404 até pelo ID.
- **Arquivo:** o tipo é conferido pelo conteúdo, e só são aceitos JPEG, PNG, WebP e PDF. O limite é 5 MB, e a foto é reduzida no celular para 1600 px e JPEG 80% (cerca de 300 KB). São até 10 anexos por lançamento.
- **Ordem:** o arquivo vai primeiro ao Drive e só depois a linha é gravada, porque o Drive não participa da transação. Se a gravação falhar, sobra um arquivo sem uso na pasta, o que é inofensivo e fica registrado no log. O envio repetido com o mesmo ID não manda o arquivo de novo.
- **Sem exclusão física:** a remoção pede motivo, fica na auditoria e esconde o anexo; o arquivo continua no Drive.
- **Etapas:** 10.8a (esta) funciona só com internet. Na 10.8b, a foto tirada sem sinal fica no aparelho e sobe depois, e o backup copia a pasta para o Drive B (D-058).

### D-058 — Anexos sem sinal pela fila do aparelho e cópia cifrada para o Drive do backup (etapa 10.8b)
Aprovada pelo dono em 09/12/2026 (A–D do plano da 10.8b).
- **A) Todo envio passa pela fila do aparelho, até com internet.** A foto é reduzida, gravada no IndexedDB (tabela `anexosNaFila`, banco local versão 3) com um ID gerado no aparelho e só depois enviada, sempre com esse mesmo ID. Assim a foto tirada sem sinal não se perde, e uma resposta perdida não duplica o anexo (o servidor já devolvia o anexo existente para o mesmo ID). Isso resolve a limitação da 10.8a.
  - **Ordem:** a foto de um lançamento que ainda está na fila de operações (ou foi recusado, virando pendência) espera o lançamento chegar ao servidor.
  - **Erros:** os passageiros (sem rede, sessão, 5xx, Drive fora, anexos desligados no servidor) só esperam a próxima rodada. Os definitivos (tipo, tamanho, limite, lançamento cancelado ou de outra pessoa) marcam o arquivo como "Não enviado", com o motivo. Ele só sai do aparelho quando a pessoa toca em "Descartar", como as pendências.
  - **Bytes como ArrayBuffer,** não Blob: versões antigas do Safari tinham defeitos com Blob no IndexedDB.
  - **Sem internet,** o botão de anexar aparece se a última resposta do servidor disse que os anexos estão ligados (guardada em `meta.anexosAtivos`).
  - **D-043:** o gestor que sai não apaga o aparelho se houver anexo na fila.
  - O envio dos anexos roda depois de cada sincronização, com trava própria entre abas, para uma foto demorada não segurar os registros.
- **B) Limite da fila:** 20 arquivos esperando envio por pessoa no aparelho (cerca de 6 MB). O limite de 10 por lançamento conta os do servidor e os da fila.
- **C) Credenciais do backup:** com o escopo `drive.file`, só o cliente OAuth que criou os arquivos os enxerga. Por isso o backup lê o Drive A com as **mesmas** credenciais do Render (3 Secrets novos no GitHub: `ANEXOS_DRIVE_*`). Quem tem acesso aos Secrets passa a poder ler e gravar os arquivos do sistema na conta A. Ampliar o escopo foi descartado (daria acesso ao Drive inteiro da conta A).
- **D) Cópia:** comando `copiar-anexos` da ferramenta de backup, num passo próprio do workflow, depois do banco. Copia para `Anexos/` no Drive B só os arquivos que faltam, cifrados com a mesma chave e o mesmo formato do backup (`Cripto`), conferidos por decifragem local e pelo MD5 do Drive, e nunca apaga nada lá. A recuperação é `baixar-anexos`, que decifra tudo para uma pasta. **Religar os arquivos a um Drive novo, atualizando os IDs no banco, não é automático.**
- **Sem migração, sem biblioteca nova, sem serviço pago.**


### D-059 — PostgreSQL 18 no backup, na restauração e nos testes
Aprovada pelo dono em 09/12/2026, depois da primeira execução real do backup.
- **O que aconteceu:** o projeto supunha um Neon com PostgreSQL 17, mas o banco de produção é **18**. Na primeira execução real, a ferramenta de backup recusou o `pg_dump` 17 na conferência inicial ("pg_dump 17 é mais antigo que o servidor 18"), sem gravar nada. A cópia dos anexos, que não usa o `pg_dump`, funcionou.
- **Decisão:** o cliente do PostgreSQL usado no backup e na restauração passa a ser o 18 (`postgresql-client-18`), e o banco descartável do teste de restauração usa `postgres:18-alpine`. Os testes de integração (Testcontainers) e os testes do backup no CI também passam para o 18, para testar a mesma versão de produção.
- **Fora desta decisão:** o banco local do `docker-compose.yml` continua no 17. Trocá-lo exige apagar o volume local, porque os arquivos de dados do 17 não abrem no 18. Isso não afeta a produção.
- **Lição:** conferir a versão do serviço de produção em vez de supor. A trava da própria ferramenta pegou o erro antes de existir um backup inválido.

### D-060 — Limpeza única dos dados de teste em produção
Pedida pelo dono em 09/12/2026, antes do uso real.
- **O que saiu:** as 4 viagens de teste (todas do caminhão ABC1234 e do motorista Teste1), com as 7 despesas, o recebimento, os 3 registros de anexo, o histórico, os registros de KM, as notificações e os registros de sincronização delas, e o caminhão ABC1234. O usuário Teste1 **fica**, a pedido do dono.
- **Exceção à regra "sem exclusão física":** feita direto no banco, numa transação só, com os gatilhos `*_sem_exclusao` e `historico_imutavel` desligados apenas dentro dela e religados no fim (conferido). A regra continua valendo para todo o resto; o sistema segue sem tela para apagar.
- **Mantido:** a auditoria (imutável), com uma linha nova `LIMPEZA_DADOS_TESTE` que registra o que saiu, e as `operacoes_processadas`, que impedem um aparelho de recriar uma viagem ao reenviar uma operação antiga.
- **Desfazer:** snapshot do Neon `antes-limpeza-testes-2026-12-09`, tirado antes da limpeza. Os backups anteriores também têm os dados.
- **Aparelhos:** exclusão não passa pelo cursor da sincronização. A marca `RECARGA` em `sincronizacao.ts` subiu para `2026-12-09-limpeza-testes`: cada aparelho baixa tudo de novo uma vez (a fila local fica). Trocar a época da sincronização foi descartado, porque faria os aparelhos reenviarem as operações confirmadas.
- **Fica para o dono:** as 3 fotos continuam no Drive da conta A (o servidor não apaga arquivos lá) e na cópia cifrada do Drive B.

### D-061 — KM com a casa decimal do hodômetro
Pedida pelo dono em 12/12/2026, depois de uma viagem real gravada com o KM 10 vezes maior.
- **O erro:** o campo de KM descartava vírgula e ponto e juntava os algarismos: "256836,5" virava 2.568.365 km. No iPhone, o teclado numérico do campo nem tinha separador, então o décimo do painel entrava como mais um algarismo.
- **Decisão:** o campo de KM (`CampoKm`) aceita vírgula ou ponto. O último separador é decimal se tiver no máximo 1 algarismo depois dele; com 3, é separador de milhar ("257.502"). A casa decimal aparece na tela, mas **só a parte inteira é gravada** (`lerKm`), e a ajuda do campo diz qual KM vai ficar registrado. O teclado passa a ser o decimal.
- **Descartado:** guardar o décimo (`NUMERIC(10,1)`), que exigiria migração e mudanças no servidor e na sincronização. Consequência: os KM rodados podem diferir em 1 km da conta feita com os décimos.
- **Sem mudança no servidor.** Um KM digitado sem separador ("2568365") continua sendo aceito; o alerta K1 é a proteção.
