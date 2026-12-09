# Regras de negócio

> Especificação da Fase 2. Situação: **planejado** (nada disto está implementado ainda). Fonte: [PROMPT-MASTER.md](PROMPT-MASTER.md) §6, §8 e §9.4; decisões em [DECISOES.md](DECISOES.md).

Como ler: cada regra diz **onde é garantida**.
- **Domínio:** a entidade Java recusa o estado inválido.
- **Banco:** uma restrição do PostgreSQL recusa, mesmo que o código tenha um erro.
- **Caso de uso:** a regra depende de outros registros, por exemplo "o caminhão está ativo?".

O aplicativo também valida no aparelho, para dar resposta rápida offline, mas **o servidor sempre revalida** (§17: "não confiar em validações exclusivamente no frontend").

---

## 1. Papéis e permissões

| Ação | Gestor | Motorista |
|---|---|---|
| Ver viagens | Todas | Só as **suas**; viagens de outros respondem 404 |
| Ver frete, recebimentos, lucro, a receber, margem | Sim | **Nunca**: os campos não existem no DTO do motorista |
| Criar, editar e cancelar viagem | Sim | Não |
| Iniciar e finalizar viagem (KM inicial e final) | Sim, **em nome do motorista**, com justificativa (D-011) | Sim, nas suas viagens |
| Lançar despesa | Em qualquer viagem, em qualquer estado (despesa administrativa, D-018) | Só na **sua** viagem `EM_ANDAMENTO` |
| Corrigir e cancelar despesa | Qualquer uma, com justificativa | Só as **suas**, e só enquanto a viagem estiver `EM_ANDAMENTO` |
| Registrar e estornar recebimento | Sim | Não |
| Caminhões: cadastrar, editar, desativar | Sim | Não (vê placa e modelo do caminhão das suas viagens) |
| Usuários: aprovar, desativar, promover a gestor (D-010), gerar código de redefinição (D-007) | Sim | Não |
| Painel, relatórios, exportações | Sim | Não |
| Auditoria e histórico | Tudo | Histórico **operacional** das suas viagens (sem eventos financeiros) |
| Resolver conflitos | Sim | Vê os próprios, como "aguardando o gestor" |

**Por que 404 e não 403 para a viagem de outro motorista:** com 403, o sistema confirmaria que aquele ID existe. Com 404, quem troca o ID na URL não aprende nada (§11, "proteção contra acesso por alteração de IDs"). A consulta já é filtrada pelo dono, por exemplo `buscarPorIdEMotorista(id, usuarioLogado)`.

---

## 2. Usuários

| # | Regra | Onde |
|---|---|---|
| U1 | E-mail único, normalizado (sem espaços nas pontas e em minúsculas) antes de gravar e de buscar | Domínio + índice único no banco |
| U2 | **O primeiro cadastro vira GESTOR ativo, de forma atômica.** A tabela `sistema` tem uma única linha. O cadastro executa `UPDATE sistema SET gestor_inicial_id = :id WHERE id = 1 AND gestor_inicial_id IS NULL` na mesma transação do `INSERT` do usuário. Só uma transação consegue atualizar a linha; as demais encontram o campo preenchido e criam MOTORISTA inativo | Caso de uso + bloqueio de linha do banco |
| U3 | Os cadastros seguintes são sempre MOTORISTA **inativo**. O corpo da requisição **não tem** campo de papel; se alguém enviar `"papel": "GESTOR"`, o campo é ignorado (e há teste para isso) | DTO de cadastro + teste |
| U4 | Usuário inativo não acessa nada: o login é recusado e as sessões existentes são revogadas ao desativar | Caso de uso + filtro de autenticação |
| U5 | O gestor aprova (ativa) ou desativa usuários. Não pode desativar nem rebaixar a si mesmo | Caso de uso |
| U6 | Promoção a gestor: exige gestor ativo e a confirmação da senha dele; o promovido precisa estar ativo; gera auditoria (D-010) | Caso de uso |
| U7 | Senha: mínimo de 8 caracteres e máximo de 72 **bytes** (limite do BCrypt; acima disso, o resto seria ignorado sem aviso) | Domínio |

**Por que a U2 usa `UPDATE ... WHERE ... IS NULL`:** se dois cadastros chegam no mesmo milissegundo, um `SELECT count(*)` seguido de `INSERT` deixaria os dois verem "zero usuários" e criaria **dois gestores**. O `UPDATE` condicional transforma a verificação e a gravação numa única operação atômica do banco, e o teste de concorrência da Fase 3 vai disparar os cadastros em paralelo para provar isso.

---

## 3. Caminhões

| # | Regra | Onde |
|---|---|---|
| C1 | Placa única, em maiúsculas, sem hífen nem espaço, no padrão antigo (`ABC1234`) ou Mercosul (`ABC1D23`): `^[A-Z]{3}[0-9][A-Z0-9][0-9]{2}$` | Domínio + `CHECK` e índice único |
| C2 | Ano entre 1950 e o ano atual + 1 | Domínio |
| C3 | Capacidade em kg > 0 | Domínio + `CHECK` |
| C4 | Caminhão **inativo** não entra em nova viagem nem em troca de caminhão de viagem (§8.1.6). As viagens antigas continuam com ele | Caso de uso |
| C5 | Desativar um caminhão com viagem `EM_ANDAMENTO` é recusado | Caso de uso |

---

## 4. Viagens

### 4.1 Estados e transições

```
            iniciar (motorista ou gestor em nome)        finalizar
PLANEJADA ─────────────────────────────────► EM_ANDAMENTO ─────────────► CONCLUIDA
    │                                              │
    └──────────── cancelar (só gestor) ────────────┴──────► CANCELADA
```

- Não existe volta: `CONCLUIDA` e `CANCELADA` são finais.
- **Cancelar uma viagem `CONCLUIDA` não é permitido.** O §8.6 só lista as transições acima. Se uma viagem concluída foi lançada por engano, o caminho é corrigir os dados com justificativa. Esse ponto pode ser revisto na aprovação da fase.

### 4.2 Regras

| # | Regra (§8.1) | Onde |
|---|---|---|
| V1 | KM final ≥ KM inicial | Domínio + `CHECK` |
| V2 | Data de chegada ≥ data de saída | Domínio + `CHECK` |
| V2a | Saída e chegada não podem ser depois de hoje (Brasília, relógio do servidor): `DATA_NO_FUTURO`. Vale para iniciar, finalizar e para a correção de datas pelo gestor. A previsão usa a data prevista de entrega (D-054) | Domínio + aparelho |
| V3 | Peso acima da capacidade do caminhão gera **aviso** (`PESO_ACIMA_DA_CAPACIDADE`), sem bloquear. O aviso volta na resposta e é registrado no histórico | Caso de uso |
| V4 | Motorista só lança despesa na **sua** viagem `EM_ANDAMENTO` | Caso de uso |
| V5 | Motorista só opera as **suas** viagens | Caso de uso (consulta filtrada pelo dono) |
| V6 | Caminhão inativo não entra em viagem nova | Caso de uso |
| V7 | Motorista inativo não inicia viagem; viagem nova só pode ser atribuída a motorista ativo | Caso de uso |
| V8 | No máximo **uma** viagem `EM_ANDAMENTO` por caminhão | Índice único parcial `WHERE status = 'EM_ANDAMENTO'` |
| V9 | No máximo **uma** viagem `EM_ANDAMENTO` por motorista (D-012) | Índice único parcial |
| V10 | Viagem cancelada fica fora dos indicadores operacionais | Cálculo (§5) |
| V11 | Viagem nunca é apagada | Sem `DELETE` no código + **gatilho no banco** que recusa `DELETE` em viagens, despesas, recebimentos, auditoria e histórico |
| V12 | Cancelar exige motivo (mínimo de 5 caracteres) e registra quem cancelou e quando, pelo relógio do servidor | Domínio + `CHECK` (estado `CANCELADA` ⇒ campos preenchidos) |
| V13 | Iniciar exige KM inicial e data de saída; finalizar exige KM final e data de chegada | Domínio + `CHECK` por estado |
| V14 | Frete ≥ 0 e nunca abaixo da soma dos recebimentos válidos (§8.4) | Caso de uso com bloqueio da linha da viagem |

**Por que V8 e V9 também ficam no banco:** dois aparelhos offline podem iniciar viagens com o mesmo caminhão e sincronizar ao mesmo tempo. A validação em Java lê "nenhuma viagem em andamento" nas duas transações, e as duas passariam. O índice único parcial é a última barreira: a segunda gravação falha, e a operação vira pendência com o motivo `CAMINHAO_EM_USO`.

### 4.3 O que o gestor pode editar em cada estado

| Campo | PLANEJADA | EM_ANDAMENTO | CONCLUIDA | CANCELADA |
|---|---|---|---|---|
| Cliente, origem, destino, carga, peso, observações | Sim | Sim | Sim | Não |
| Frete | Sim | Sim | Sim (respeitando V14) | Não |
| Motorista | Sim | Sim, com justificativa (o motorista anterior perde a viagem do aparelho no próximo pull) | Não | Não |
| Caminhão | Sim | Sim, com justificativa | Não | Não |
| KM e datas | — | **Correção** com justificativa (§6) | **Correção** com justificativa | Não |

Toda edição gera um evento no histórico da viagem e um registro na auditoria com os valores anteriores e posteriores.

---

## 5. Quilometragem (§8.2)

Cada leitura de hodômetro vira um registro em `registros_km` com o **KM esperado**, que é a `ultima_km_conhecida` do caminhão naquele momento.

| # | Regra |
|---|---|
| K1 | Ao iniciar, se `km_inicial ≠ ultima_km_conhecida`, é aberto um **alerta** `KM_DIVERGENTE` com a diferença. **Não bloqueia.** Exemplos: diferença positiva = o caminhão rodou sem viagem registrada; negativa = provável erro de digitação |
| K2 | KM percorridos = `km_final − km_inicial` (só existe em viagem concluída) |
| K3 | Ao concluir, `ultima_km_conhecida = max(ultima_km_conhecida, km_final)`. Usar o máximo evita que uma viagem **antiga**, sincronizada tarde por um aparelho que estava offline, faça o hodômetro "voltar" |
| K4 | O gestor corrige KM com justificativa: a viagem é atualizada, nasce um registro `CORRECAO` e o alerta fica `CORRIGIDO`. Ele também pode **aceitar** a divergência (o alerta fica `ACEITO`), por exemplo depois de uma troca de painel |
| K5 | Só o gestor pode baixar a `ultima_km_conhecida`, e somente por correção |

---

## 6. Despesas (§8.3)

| # | Regra | Onde |
|---|---|---|
| DS1 | Valor > 0, com duas casas decimais | Domínio + `CHECK` |
| DS2 | Categoria entre: COMBUSTIVEL, PEDAGIO, ALIMENTACAO, HOSPEDAGEM, MANUTENCAO, TROCA_PECAS ("Troca de peças"), REPARO ("Reparos"), CHAPA, MULTA, OUTROS (as duas novas desde a V7) | Domínio + `CHECK` |
| DS2a | Multa pode ter um **responsável**, escolhido entre os usuários cadastrados (ativos ou não). Opcional, só em multa (`CHECK`), e **só o gestor** define ou troca. Mudar a categoria retira o responsável. O motorista vê a multa em que ele é o responsável, mesmo lançada pelo gestor, mas não a corrige nem cancela; nas outras multas, o nome do responsável não chega a ele (D-049) | Caso de uso + `CHECK` |
| DS3 | `litros` só em COMBUSTIVEL, e > 0 quando informado | Domínio + `CHECK` |
| DS4 | Motorista lança despesa só na sua viagem `EM_ANDAMENTO` (V4) | Caso de uso |
| DS5 | Motorista corrige ou cancela só as **próprias** despesas e só enquanto a viagem estiver `EM_ANDAMENTO`. Depois disso, só o gestor. Desde a Fase 10 ele **vê** todas as despesas da viagem (D-051), mas as do gestor continuam só do gestor | Caso de uso |
| DS6 | Corrigir = alterar os campos com auditoria (antes e depois). Cancelar = preencher `cancelado_em`, `cancelado_por` e `motivo_cancelamento`. **Nunca DELETE** | Domínio + gatilho do banco |
| DS7 | Data da despesa fora do período da viagem gera **aviso**, sem bloquear | Caso de uso |
| DS8 | O gestor pode lançar despesa em viagem `CONCLUIDA` ou `CANCELADA` com justificativa. É assim que uma despesa real, feita offline numa viagem que foi cancelada, deixa de ficar presa nas pendências (§8.6) | Caso de uso |

---

## 7. Recebimentos (§8.4)

| # | Regra | Onde |
|---|---|---|
| R1 | Valor > 0 | Domínio + `CHECK` |
| R2 | Forma entre: PIX, DINHEIRO, TRANSFERENCIA, BOLETO, CHEQUE, CARTAO, OUTRO | Domínio + `CHECK` |
| R3 | **Soma dos recebimentos válidos ≤ frete.** A transação bloqueia a linha da viagem (`SELECT ... FOR UPDATE`), soma, valida e grava. Dois recebimentos simultâneos não conseguem passar juntos do frete | Caso de uso + bloqueio |
| R4 | Estorno exige motivo; o recebimento fica com `cancelado_em`, `cancelado_por` e `motivo_estorno`. Nunca é apagado | Domínio |
| R5 | Reduzir o frete abaixo do total recebido é **recusado** (`FRETE_ABAIXO_DO_RECEBIDO`). O gestor precisa estornar recebimentos antes | Caso de uso com o mesmo bloqueio da R3 |
| R6 | Não há recebimento em viagem `CANCELADA`; os que já existiam são preservados e podem ser estornados | Caso de uso |

---

## 8. Cancelamento de viagem (§8.6)

- Só o gestor cancela, com motivo, em viagem `PLANEJADA` ou `EM_ANDAMENTO`.
- Despesas e recebimentos já registrados **continuam lá**, sem alteração.
- Operações offline de outros aparelhos que cheguem depois do cancelamento, como uma despesa do motorista, são **recusadas com o motivo `VIAGEM_CANCELADA`** e vão para as **Pendências**. Elas ficam no aparelho do motorista **e** numa lista do gestor ("pendências da frota"). O gestor pode transformar a despesa pendente em despesa administrativa da viagem cancelada (regras DS6 e DS8) ou deixá-la registrada como recusada, mas nunca some sem rastro.

---

## 9. Fórmulas financeiras (§8.5)

### 9.1 Registros válidos
- **Viagem válida para indicadores:** `EM_ANDAMENTO` ou `CONCLUIDA` (D-017). `PLANEJADA` ainda não aconteceu; `CANCELADA` está excluída (§8.1.10).
- **Despesa válida:** `cancelado_em` vazio.
- **Recebimento válido:** `cancelado_em` vazio (não estornado).

### 9.2 Por viagem

| Indicador | Fórmula | Unidade | Se não houver dado |
|---|---|---|---|
| Faturamento | frete | R$ | — |
| Despesas | Σ despesas válidas | R$ | 0,00 |
| Lucro operacional | frete − despesas | R$ (pode ser negativo) | — |
| Recebido | Σ recebimentos válidos | R$ | 0,00 |
| Saldo de caixa | recebido − despesas | R$ (pode ser negativo) | — |
| A receber | frete − recebido | R$ (nunca negativo, por R3) | — |
| Margem | lucro ÷ frete × 100 | % | frete = 0 → **indisponível** |
| KM rodados | km_final − km_inicial | km | viagem não concluída → indisponível |
| Frete/KM | frete ÷ KM | R$/km | KM indisponível ou 0 → indisponível |
| Custo/KM | despesas ÷ KM | R$/km | idem |
| Frete/tonelada | frete ÷ (peso_kg ÷ 1000) | R$/t | peso ausente ou 0 → indisponível |
| Consumo médio | KM ÷ Σ litros de COMBUSTIVEL | km/L | ver 9.4 |

### 9.3 Exemplo com números

Viagem concluída: frete **R$ 10.000,00**; KM 81.000 → 82.250 (**1.250 km**); peso **25.000 kg**.
Despesas: combustível R$ 3.000,00 (600 L), pedágio R$ 450,00, alimentação R$ 150,00 e uma alimentação de R$ 80,00 **cancelada**.
Recebimentos: R$ 6.000,00 e um de R$ 1.000,00 **estornado**.

| Indicador | Conta | Resultado |
|---|---|---|
| Despesas | 3.000 + 450 + 150 (os 80 cancelados não entram) | R$ 3.600,00 |
| Lucro operacional | 10.000 − 3.600 | R$ 6.400,00 |
| Recebido | 6.000 (o estornado não entra) | R$ 6.000,00 |
| Saldo de caixa | 6.000 − 3.600 | R$ 2.400,00 |
| A receber | 10.000 − 6.000 | R$ 4.000,00 |
| Margem | 6.400 ÷ 10.000 × 100 | 64,00% |
| Frete/KM | 10.000 ÷ 1.250 | R$ 8,00/km |
| Custo/KM | 3.600 ÷ 1.250 | R$ 2,88/km |
| Frete/tonelada | 10.000 ÷ 25 | R$ 400,00/t |
| Consumo médio | 1.250 ÷ 600 = 2,0833… | 2,08 km/L |

Este exemplo vira o **primeiro caso de teste** das fórmulas (TESTES.md).

### 9.4 Consumo médio: quando há "informações suficientes"
O consumo só é exibido se a viagem estiver concluída **e todas** as despesas válidas de COMBUSTIVEL tiverem `litros`. Se uma delas estiver sem litros, a soma ficaria menor que o real e o consumo sairia **otimista**. Nesse caso, o indicador mostra "indisponível: abastecimento sem litros". Mesmo completo, é **aproximado**: o tanque pode não ter saído nem voltado cheio. A tela diz isso.

### 9.5 Totais de um período, caminhão ou motorista
- **Soma-se primeiro, divide-se depois.** O frete/KM de um mês é `Σ frete ÷ Σ KM`, e não a média dos frete/KM de cada viagem. Por exemplo, com uma viagem de 100 km a R$ 10/km e outra de 1.000 km a R$ 5/km, a média simples daria R$ 7,50, mas o real é (1.000 + 5.000) ÷ 1.100 = R$ 5,45/km.
- **Os indicadores por KM só usam viagens com KM conhecido**, no numerador e no denominador. Uma viagem em andamento não entra no frete/KM, porque senão o frete dela entraria sem os quilômetros correspondentes.
- **Resultado do período = viagens concluídas pela data de chegada**, para todos os valores daquela viagem: frete e despesas. Se a chegada informada for depois do dia da finalização, vale o dia da finalização (D-038, que substituiu a data de saída da D-017, e D-054). Assim, a identidade **lucro = faturamento − despesas** vale em qualquer recorte. O caixa usa a data de cada lançamento.
- **"A receber geral"** do painel considera todas as viagens válidas, sem filtro de período.
- **Viagens canceladas** aparecem numa linha separada do painel ("despesas e recebimentos em viagens canceladas"), fora dos totais operacionais. Assim, dinheiro gasto ou recebido não some do relatório.

### 9.6 Precisão e arredondamento
- Os valores em R$ são **somados exatamente** (centavos inteiros: `BigDecimal` no Java, `BigInt` no TypeScript, D-013).
- As divisões (margem, por KM, por tonelada, consumo) são feitas com precisão total e **arredondadas uma única vez, na exibição**, para 2 casas, com **arredondamento comercial** (meio para cima: 2,885 → 2,89).
- Nenhum indicador usa `float`/`double` (§3) nem o `number` do JavaScript para dinheiro.
