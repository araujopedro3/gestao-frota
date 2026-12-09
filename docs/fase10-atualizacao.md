# Fase 10 — Atualização pedida pelo usuário (registrada em 09/12/2026)

O usuário entregou um prompt de atualização ("Atualização do sistema de gestão de frota") para ser feito **junto com a Fase 10**. Este documento guarda esse pedido **já filtrado**:

- o que o sistema já faz foi retirado (§1);
- o que outra fase já cobre está marcado com a fase (§2);
- o que sobra é o trabalho real da Fase 10 (§3);
- os pontos que contrariam regras atuais estão em §4 e precisam de decisão antes de implementar.

**Como executar (do próprio prompt, mantido):**
- Etapa 1, análise: refazer a comparação abaixo com o código da época, que terá mudado.
- Etapa 2, plano em etapas menores, aguardando aprovação.
- Etapa 3, implementar só a etapa aprovada.
- Etapa 4, testes.
- Etapa 5, relatório por etapa.
- Regras gerais: nada fora do escopo; nenhuma dependência nova sem aprovação; migração de banco só depois de apresentar a estrutura atual e a proposta, os impactos, a estratégia e a volta (rollback); nunca apagar dados; preservar arquitetura, offline e sincronização. Qualquer ideia nova entra como **sugestão**.

## 1. Já existe (retirado do pedido)

| Pedido | Onde já está |
|---|---|
| Motorista sem frete, recebimentos, lucro, a receber e margem, **no servidor** (APIs e sincronização), e não só escondido na tela | DTOs por papel e testes de contrato (Fases 3 a 6) |
| Gestor com acesso completo a viagens, motoristas, caminhões, despesas e recebimentos | Fases 3 e 4 |
| Viagem criada pelo gestor e atribuída ao motorista; KM inicial confirmado no início; KM final no fim | Fase 4 |
| Data e hora de início e de fim registradas automaticamente | `iniciado_em` e `finalizado_em`, com o relógio do servidor, mais a hora no aparelho; a tela mostra a data, e no histórico a hora |
| KM percorridos = KM final − KM inicial | Ficha da viagem |
| Despesa com categoria, descrição, valor, data e responsável pelo lançamento; gestor e motorista lançam, cada um com suas permissões | Fase 4 (`criado_por`, regras DS1 a DS8) |
| Categorias Combustível, Pedágio, Alimentação, Hospedagem, Manutenção, Multa e Outros | Existem (e também Chapa) |
| Vários abastecimentos por viagem, com os litros somados; consumo = km / litros; sem litros, não estimar | Ficha do gestor ("Consumo", "—" sem dados) |
| Funcionamento offline e sincronização sem duplicar | Fases 5 e 6 (idempotência por ID da operação) |
| Atualização dos indicadores ao finalizar | Calculados na hora, a partir dos dados |

## 2. Coberto por outras fases (não repetir na Fase 10)

| Pedido | Fase |
|---|---|
| Dashboard do gestor com indicadores e gráficos, separado da aba Viagens | **Fase 7** (painel) |
| Exportação Excel e PDF de relatórios do gestor | **Fase 7** |
| Ícones do PWA (tamanhos), favicon, manifest e instalação | **Fase 9**; o *desenho* da logo é da Fase 10 (§3.8) |
| Anexos e fotos de comprovantes | Já previstos na Fase 10 do prompt master |

## 3. O que falta fazer

1. **Menu sanduíche** com Alertas de KM e Minha conta, como base para itens futuros. Resolve também as abas cortadas no celular, problema já registrado.
2. **Viagem com coleta e destino detalhados.**
   - Empresa ou local, endereço, cidade, UF e informações adicionais, nos dois pontos.
   - Data prevista.
   - "Valor da carga" (o valor da mercadoria, diferente do frete) e "outros valores", só para o gestor.
   - Hoje origem e destino são só "Cidade/UF": precisa de migração e de cuidado com as viagens já gravadas.
3. **Notificações:**
   - para o motorista, quando recebe uma viagem nova;
   - para o gestor, quando uma viagem é iniciada ou finalizada (com viagem, motorista, caminhão, data e hora, e o evento).
   - Não existe nenhuma estrutura de notificação hoje.
   - Opção gratuita: Web Push com chaves VAPID, sem serviço pago. No iPhone, só funciona com o app instalado na tela inicial (iOS 16.4 ou mais novo).
   - Um evento feito offline é notificado quando chega ao servidor; sem duplicar, usando o ID da operação.
4. **Finalização** pedindo também observações e lembrando despesas e abastecimentos.
5. **Categorias novas:** "Troca de peças" e "Reparos". As existentes não somem, para não perder dados.
6. **Multa com funcionário responsável**, escolhido entre os usuários cadastrados (sem tabela nova de funcionários) e ligado à viagem.
7. **Anexos:**
   - Comprovantes de despesas (gestor e motorista).
   - Comprovantes de recebimentos (só o gestor).
   - Decisão de armazenamento: o disco do Render se apaga a cada reinício, e o Neon gratuito tem 0,5 GB. Proposta do usuário (09/12/2026): Google Drive de uma conta A, com o backup numa conta B. Análise em [fase8-backup.md §4](fase8-backup.md#4-sobre-os-anexos-no-drive-pergunta-do-usuário-em-09122026).
8. **Comprovante PDF da viagem finalizada:**
   - versão do motorista, sem nada financeiro restrito;
   - versão do gestor, completa, com resultado e referências dos anexos;
   - Excel da viagem para o gestor.
   - Reaproveitar o mecanismo de exportação da Fase 7.
9. **Consumo médio** também na tela e no PDF do motorista, com a frase "não é possível calcular" quando faltam litros.
10. **Identidade visual nova:**
    - azul-marinho, azul e branco, no lugar do verde atual;
    - logo própria (caminhão, rota, GPS), criada do zero. A imagem citada no pedido é de terceiros e serve só de inspiração; não pode ser copiada.
    - Gestor: glassmorphism (painéis translúcidos, desfoque). Motorista: as mesmas cores, com fundos sólidos e alto contraste para o sol.
11. **Ícone para APK:** o projeto é um PWA. Um APK exige empacotar o PWA (TWA, por exemplo com Bubblewrap), um item novo a decidir. Ligado ao lembrete "Instalação no Android".

## 4. Conflitos com regras atuais: decidir antes de implementar

- **Despesas que o motorista vê.**
  - O pedido diz que o motorista vê as "despesas registradas" e o "total de despesas da viagem", e que o PDF dele traz o detalhamento dos gastos.
  - Hoje o motorista vê **só as despesas que ele lançou** (SINCRONIZACAO §4.3), e o usuário confirmou esse comportamento em 09/12/2026.
  - Decidir: o motorista passa a ver as despesas do gestor naquela viagem, com ou sem valor, ou o total e o PDF dele cobrem só as dele?
- **"Viagens pendentes"** no dashboard: confirmar se significa "planejadas, ainda não iniciadas".
- **Dashboard "semelhante ao Sistema-Loja":** o projeto Sistema-Loja não está neste repositório. Será preciso o usuário mostrar o código ou capturas de tela.
- **Glassmorphism no celular do gestor:** desfoque e transparência perdem legibilidade no sol, e o gestor também usa celular. Prever uma versão de alto contraste.

## 5. Sugestões anotadas (não implementar sem aprovação)

- Alerta de **distância impossível**: em 09/12/2026 uma viagem de teste ficou com 59 milhões de km por erro de digitação, e o sistema só avisou.
