# Arquitetura

> Documento inicial. A especificação completa (modelo de dados, contratos da API, sincronização, conflitos, autenticação) é o entregável da **Fase 2**.

## Visão geral

**Monólito modular** em um único processo Spring Boot, que serve:
- a API REST (`/api/**`);
- o front-end React compilado (copiado para `static/` no build da imagem);
- os arquivos do PWA (manifest, ícones e Service Worker).

Por que monólito e não microsserviços? O plano gratuito oferece 1 instância com 512 MB e 0,1 CPU. Um único processo é o que cabe, e o volume de uma frota pequena não justifica a complexidade de serviços distribuídos. A separação em **módulos** preserva a organização e permite extrair partes no futuro, se houver necessidade real.

```
 Celular (PWA)                                   Render (Docker)                 Neon
┌────────────────────────┐   HTTPS   ┌──────────────────────────────┐   JDBC   ┌──────────┐
│ React + IndexedDB      │ ────────> │ Spring Boot                  │ ───────> │PostgreSQL│
│ fila de operações      │ <──────── │  API + front-end + PWA       │          └──────────┘
│ (outbox) e cópia local │           │  (sem estado em disco)       │
└────────────────────────┘           └──────────────────────────────┘
```

## Módulos do back-end

| Pacote | Responsabilidade | Fase |
|---|---|---|
| `compartilhado` | Dinheiro (BigDecimal), relógio do servidor, erros, segurança base, saúde | 3 |
| `usuarios` | Cadastro, aprovação, autenticação, papéis e dispositivos | 3 |
| `frota` | Caminhões e quilometragem | 4 |
| `viagens` | Viagens, ciclo de vida e histórico | 4 |
| `financeiro` | Despesas, recebimentos, estornos e fórmulas | 4 |
| `sincronizacao` | Push/pull, idempotência, sequência de alterações e conflitos | 5–6 |
| `auditoria` | Trilha de auditoria | 3+ |
| `relatorios` | Painel, indicadores e exportações | 7 |

### Camadas dentro de cada módulo

| Camada | Contém | Pode depender de |
|---|---|---|
| `dominio` | Entidades, objetos de valor, regras e invariantes | nada além de JPA e Java |
| `aplicacao` | Casos de uso, transações e orquestração | `dominio` |
| `infraestrutura` | Repositórios, integrações e configuração técnica | `dominio`, `aplicacao` |
| `api` | Controllers REST e DTOs (por papel quando houver dados restritos) | `aplicacao` |

Exemplo prático: "motorista lança despesa".
- O controller em `financeiro.api` recebe o DTO.
- O caso de uso em `financeiro.aplicacao` abre a transação, confere se a viagem está `EM_ANDAMENTO` e pertence ao motorista.
- A entidade `Despesa` em `financeiro.dominio` recusa valor ≤ 0.
- O repositório em `financeiro.infraestrutura` grava.

A regra mora **uma vez** no domínio. O controller e o front-end não a repetem.

## Princípios já fixados

- Valores monetários: `BigDecimal` no Java, `NUMERIC(15,2)` no banco, texto decimal no JSON. Nunca `float`/`double`.
- Datas de auditoria pelo relógio do servidor; exibição em `America/Sao_Paulo`, formato dd/mm/aaaa.
- A aplicação não guarda estado em disco nem depende de estado em memória que precise sobreviver a reinícios (o Render reinicia e suspende).
- Configuração e segredos somente por variáveis de ambiente.
- Separação de dados por papel **no servidor** (DTOs distintos), nunca só escondendo na interface.
