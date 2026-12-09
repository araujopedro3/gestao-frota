# Arquitetura

> Especificação da Fase 2. Situação: o **esqueleto** existe (módulos vazios, saúde, segurança base, CI, Docker). O restante está **planejado**. Documentos irmãos: [REGRAS-NEGOCIO.md](REGRAS-NEGOCIO.md), [MODELO-DADOS.md](MODELO-DADOS.md), [SINCRONIZACAO.md](SINCRONIZACAO.md), [SEGURANCA.md](SEGURANCA.md), [API.md](API.md), [TESTES.md](TESTES.md), [DECISOES.md](DECISOES.md).

## 1. Visão geral

**Monólito modular** em um único processo Spring Boot (§4), que serve:
- a API REST (`/api/**`);
- o front-end React compilado (copiado para `static/` no build da imagem);
- os arquivos do PWA (manifest, ícones e Service Worker).

**Por que monólito, e não microsserviços:** o plano gratuito oferece 1 instância com 512 MB e 0,1 CPU, e na Fase 1 a aplicação já usou cerca de 195 MB. Só cabe um processo, e o volume de uma frota pequena não justifica a complexidade de serviços distribuídos. A divisão em **módulos** preserva a organização e permite extrair partes no futuro, se houver necessidade real.

```
 Celular (PWA)                                   Render (Docker, Virginia)        Neon (us-east-1)
┌────────────────────────┐   HTTPS   ┌──────────────────────────────┐   JDBC   ┌──────────┐
│ React + IndexedDB      │ ────────> │ Spring Boot                  │ ───────> │PostgreSQL│
│ fila de operações      │ <──────── │  API + front-end + PWA       │  2–4 ms  └──────────┘
│ (outbox) e cópia local │           │  (sem estado em disco)       │
└────────────────────────┘           └──────────────────────────────┘
   offline-first:                      acorda em ~34 s após 15 min parado
   a tela nunca espera o servidor      (medido na Fase 1)
```

**Preparado para hospedagem paga (§3):** a mesma imagem Docker roda numa VPS Linux. Toda a configuração vem por variáveis de ambiente, e nada depende de recurso exclusivo do Render ou do Neon além de um PostgreSQL 17 comum.

---

## 2. Back-end

### 2.1 Módulos

| Pacote | Responsabilidade | Fase |
|---|---|---|
| `compartilhado` | Dinheiro (`BigDecimal`), relógio do servidor (`Clock`), erros (Problem Details), segurança base, saúde | 3 |
| `usuarios` | Cadastro, primeiro gestor, aprovação, promoção, sessões e tokens, aparelhos, limite de tentativas, redefinição de senha | 3 |
| `auditoria` | Registro de auditoria (só inserção) e consulta | 3 |
| `frota` | Caminhões, registros de KM e alertas | 4 |
| `viagens` | Viagens, estados, histórico | 4 |
| `financeiro` | Despesas, recebimentos, estornos, invariantes financeiras | 4 |
| `sincronizacao` | Push (idempotência, ordem, dependências), pull (sequência, cursor, filtro por papel), conflitos, pendências da frota, log | 5–6 |
| `backup` | Ferramenta de linha de comando do backup (`ferramenta`, roda no GitHub Actions, sem Spring) e as faixas de aviso do gestor: estado do backup e espaço no banco (`aplicacao`/`api`). D-041, D-042, D-046, [BACKUP.md](BACKUP.md) | 8, 9 |
| `relatorios` | Painel do gestor e planilha, só leitura e só online (D-038; a D-013 previa o cálculo no aparelho) | 7 |

### 2.2 Camadas dentro de cada módulo

| Camada | Contém | Pode depender de |
|---|---|---|
| `dominio` | Entidades, objetos de valor, regras e invariantes | Nada além de JPA e Java |
| `aplicacao` | Casos de uso, transações, orquestração, auditoria e registro de alterações | `dominio` e a `aplicacao` de outros módulos |
| `infraestrutura` | Repositórios, configuração técnica | `dominio`, `aplicacao` |
| `api` | Controllers REST e **DTOs por papel** | `aplicacao` |

Um caso de uso, por exemplo "motorista lança despesa", percorre as camadas assim:
- O controller em `financeiro.api`, **ou** o processador de push em `sincronizacao`, chama `LancarDespesa` em `financeiro.aplicacao`.
- O caso de uso abre a transação, bloqueia a viagem, confere se ela está `EM_ANDAMENTO` e pertence ao motorista, cria a `Despesa` e grava.
- Na mesma transação, registra a auditoria e a alteração (para o pull).
- A entidade `Despesa`, em `financeiro.dominio`, recusa valor ≤ 0.

**A regra mora uma vez, no domínio e no caso de uso.** O controller REST e o push offline são apenas **duas portas de entrada** para o mesmo caso de uso. Assim, uma despesa lançada online na Fase 4 e outra lançada offline na Fase 5 passam exatamente pelas mesmas validações.

### 2.3 Dependências entre módulos

```
compartilhado ◄── todos
auditoria     ◄── usuarios, frota, viagens, financeiro, sincronizacao
usuarios      ◄── frota, viagens, financeiro, sincronizacao
frota         ◄── viagens
viagens       ◄── financeiro
sincronizacao ──► aplicacao de todos (despacha as operações do push)
```

- Sem ciclos: `financeiro` conhece `viagens`, mas `viagens` não conhece `financeiro`.
- A regra "o frete não pode ficar abaixo do recebido" (R5) precisa dos dois módulos. Ela fica num caso de uso de `financeiro` (`AlterarFrete`), que `viagens` expõe através de uma interface.
- Um teste de arquitetura (ArchUnit, só em teste, a confirmar na Fase 3) pode verificar essas setas automaticamente.

### 2.4 Registro de alterações para a sincronização
Todo caso de uso que grava uma entidade sincronizável chama `RegistroDeAlteracoes.registrar(entidade, id, motoristaId)` **na mesma transação** (D-014). Esquecer essa chamada faria o aparelho **nunca** receber a mudança. Por isso, um teste de integração por caso de uso confere que a gravação gerou uma linha em `alteracoes`.

---

## 3. Front-end

### 3.1 Estrutura

```
frontend/src/
├── app/                rotas, layout, inicialização, Service Worker
├── compartilhado/      formatação pt-BR (já existe), Dinheiro em centavos BigInt, componentes de interface
├── autenticacao/       login, cadastro, redefinição, sessão em memória, renovação sob navigator.locks
├── dados-locais/       Dexie: banco por usuário, migrações, stores servidor_* e visão combinada
├── sincronizacao/      outbox, motor de push e pull, espera crescente, indicadores, pendências, conflitos
├── financeiro/         fórmulas dos indicadores (implementação única, D-013)
├── motorista/          minhas viagens, iniciar, lançar despesa, finalizar, histórico
└── gestor/             painel, viagens, caminhões, usuários, relatórios e exportação
```

### 3.2 Como as telas leem e gravam dados
As telas **nunca** chamam `fetch` diretamente. Elas usam **repositórios** (`viagensRepositorio.listar()`, `despesasRepositorio.lancar(...)`). Isso permite trocar o que há por trás sem refazer as telas:

| Fase | O que o repositório faz |
|---|---|
| 4 (online) | Chama a API REST |
| 5 (motorista) e 6 (gestor) | **Lê** a visão local (estado do servidor + operações pendentes) e **grava** na outbox. O motor de sincronização conversa com o servidor em segundo plano |

### 3.3 Princípio da tela
Toda ação responde **imediatamente** com o dado local. A sincronização é um processo à parte, e o resultado dela aparece nos indicadores (SINCRONIZACAO.md §9). Nenhum botão fica "carregando" à espera do servidor (§3), com exceção do que exige conexão (D-008), que avisa antes: "Esta ação precisa de internet".

### 3.4 Bibliotecas
Lista proposta em D-009: Tailwind CSS 4, React Router, Dexie, Chart.js, write-excel-file e impressão para PDF. Cada uma será conferida (licença, tamanho, manutenção) e aprovada **na fase em que entrar**.

---

## 4. Princípios fixados

- Dinheiro: `BigDecimal` no Java, `NUMERIC(15,2)` no banco, texto decimal no JSON, centavos `BigInt` no TypeScript. Nunca `float`/`double` nem `number` para dinheiro.
- Datas de negócio (`DATE`) informadas pelo usuário; datas de auditoria pelo relógio do servidor; exibição em `America/Sao_Paulo`, dd/mm/aaaa.
- Nada de estado importante em disco ou em memória do servidor: sessões, limite de tentativas e fila ficam no PostgreSQL.
- Configuração e segredos somente por variáveis de ambiente.
- Separação de dados por papel **no servidor** (DTOs distintos e filtro no pull), nunca só escondendo na interface.
- Sem exclusão física dos registros de negócio, garantido também por gatilho no banco.
- O servidor é a fonte da verdade e **revalida tudo** que chega do aparelho.
