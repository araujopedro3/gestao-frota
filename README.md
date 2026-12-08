# Gestão de Frota de Caminhões

Sistema para controlar viagens, motoristas, caminhões, despesas, recebimentos e resultados financeiros de uma frota. Funciona como **PWA offline-first**: o aplicativo continua utilizável sem internet e sincroniza quando a conexão volta.

> **Situação atual:** esqueleto técnico no ar no Render; Fase 1 concluída; Fase 2 (especificação) aguardando aprovação. **Nenhuma funcionalidade de negócio está implementada ainda.** Veja [docs/ROADMAP.md](docs/ROADMAP.md).

## Stack

| Camada | Tecnologia |
|---|---|
| Back-end | Java 21, Spring Boot 3.5 (migração para 4.x aprovada para o início da Fase 3, [D-003](docs/DECISOES.md)), Spring Security, Spring Data JPA/Hibernate, Flyway, Bean Validation |
| Front-end | React 19, TypeScript, Vite, PWA (Service Worker + IndexedDB, a partir da Fase 5) |
| Banco | PostgreSQL 17 (Neon no plano gratuito) |
| Testes | JUnit 5, Mockito, Testcontainers (PostgreSQL real), Vitest |
| Hospedagem | Render (Docker, plano gratuito, Virginia) + Neon (us-east-1) — confirmado na Fase 1 |

## Estrutura

```
gestao-frota/
├── backend/                 Spring Boot (monólito modular)
│   └── src/main/java/br/com/gestaofrota/
│       ├── compartilhado/   utilitários transversais, saúde, segurança base
│       ├── usuarios/        cadastro, aprovação, autenticação, dispositivos
│       ├── frota/           caminhões e quilometragem
│       ├── viagens/         viagens e histórico
│       ├── financeiro/      despesas, recebimentos, cálculos
│       ├── sincronizacao/   push/pull offline, idempotência, conflitos
│       ├── auditoria/       trilha de auditoria
│       └── relatorios/      painel, indicadores, exportações
├── frontend/                React + TypeScript + Vite (PWA)
├── docs/                    documentação técnica, decisões e relatórios de fase
├── poc/fase1-viabilidade/   prova de conceito DESCARTÁVEL da Fase 1 (medições)
├── .github/workflows/       CI (testes back-end, front-end e build da imagem)
├── Dockerfile               imagem única de produção (API + front-end + PWA)
├── docker-compose.yml       PostgreSQL de desenvolvimento
└── .env.example             variáveis de ambiente documentadas
```

Cada módulo do back-end segue a divisão **domínio → aplicação → infraestrutura → api** (ver [docs/ARQUITETURA.md](docs/ARQUITETURA.md)).

## Como rodar em desenvolvimento

Pré-requisitos: **JDK 21**, **Node 24**, **Docker Desktop** em execução.

```bash
# 1. Banco local
docker compose up -d

# 2. Back-end (porta 8080) — variáveis de .env.example
cd backend
export DB_URL=jdbc:postgresql://127.0.0.1:5433/gestao_frota DB_USERNAME=frota_app DB_PASSWORD=dev_frota_senha
./mvnw spring-boot:run

# 3. Front-end (porta 5173, repassa /api ao back-end)
cd frontend
npm install
npm run dev
```

> No Windows, se o `java` padrão não for o 21, defina `JAVA_HOME` para um JDK 21 antes do `mvnw`.

## Testes

```bash
cd backend  && ./mvnw verify      # exige Docker (Testcontainers sobe um PostgreSQL real)
cd frontend && npm test && npm run build
```

## Imagem de produção

```bash
docker build -t gestao-frota .
docker run -p 8080:8080 --env-file .env gestao-frota
```

## Documentação

- [docs/ROADMAP.md](docs/ROADMAP.md): fases e situação de cada uma
- [docs/ARQUITETURA.md](docs/ARQUITETURA.md): organização do código e princípios
- [docs/DECISOES.md](docs/DECISOES.md): registro de decisões técnicas
- [docs/LIMITACOES.md](docs/LIMITACOES.md): limitações dos serviços gratuitos e do modo offline
- [docs/fase1-viabilidade.md](docs/fase1-viabilidade.md): relatório da Fase 1 (medições e análise do projeto anterior)
- [docs/PROMPT-MASTER.md](docs/PROMPT-MASTER.md): requisitos originais (fonte única)

Especificação (Fase 2):
- [docs/REGRAS-NEGOCIO.md](docs/REGRAS-NEGOCIO.md): permissões, estados, regras e fórmulas financeiras
- [docs/MODELO-DADOS.md](docs/MODELO-DADOS.md): tabelas, restrições e índices
- [docs/SINCRONIZACAO.md](docs/SINCRONIZACAO.md): offline-first, push/pull, conflitos e pendências
- [docs/SEGURANCA.md](docs/SEGURANCA.md): autenticação, autorização, dados locais e auditoria
- [docs/API.md](docs/API.md): contratos REST e DTOs por papel
- [docs/TESTES.md](docs/TESTES.md): estratégia de testes e cenários obrigatórios
- [docs/fase2-ferramentas.md](docs/fase2-ferramentas.md): ferramentas e skills disponíveis
