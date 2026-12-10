# Gestão de Frota de Caminhões

Sistema para controlar viagens, motoristas, caminhões, despesas, recebimentos e resultados financeiros de uma frota. Funciona como **PWA offline-first**: instalado no celular, o aplicativo continua utilizável sem internet e sincroniza quando a conexão volta.

**No ar:** https://gestao-frota-j3n1.onrender.com (planos gratuitos do Render e do Neon; o primeiro acesso do dia pode levar até um minuto).

> **Situação (09/12/2026):** as 10 fases do projeto estão concluídas e aprovadas, e o sistema está em uso em produção, com backup, anexos e notificações configurados. Depois delas veio a primeira melhoria, a busca de viagens. Detalhes em [docs/ROADMAP.md](docs/ROADMAP.md).

## O que o sistema faz

- **Motorista:** vê e busca as próprias viagens, inicia e finaliza com KM, lança despesas (com litros no abastecimento) e anexa fotos ou PDFs de comprovantes, tudo **sem internet** se preciso. Nunca recebe frete, recebimentos nem lucro (a separação é feita no servidor).
- **Gestor:** cadastra caminhões, motoristas e viagens; aprova cadastros; registra recebimentos; resolve conflitos e pendências da sincronização; acompanha o **painel** (lucro, custo/KM, consumo, por caminhão e motorista); busca viagens por cidade, cliente, carga, placa, motorista ou data; gera o comprovante da viagem em PDF e relatórios em Excel. Também funciona offline.
- **Avisos e anexos:** notificações no celular (Web Push) e comprovantes guardados no Google Drive.
- **Segurança e confiabilidade:** sessões com renovação e revogação por aparelho, limite de tentativas, auditoria, nenhuma exclusão física de viagens, despesas ou recebimentos, backup cifrado diário com teste de restauração mensal.

Para instalar no celular: [docs/INSTALACAO.md](docs/INSTALACAO.md).

## Stack

| Camada | Tecnologia |
|---|---|
| Back-end | Java 21, Spring Boot 4.2 ([D-003](docs/DECISOES.md)), Spring Security, Spring Data JPA/Hibernate, Flyway, Bean Validation |
| Front-end | React 19, TypeScript, Vite, Tailwind, PWA (Service Worker próprio + IndexedDB com Dexie) |
| Banco | PostgreSQL 18 (Neon no plano gratuito) |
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
│       ├── relatorios/      painel do gestor e exportação em Excel
│       ├── backup/          ferramenta de backup, estado do backup e espaço no banco
│       └── auditoria/       trilha de auditoria
├── frontend/                React + TypeScript + Vite (PWA)
├── docs/                    documentação técnica, decisões e relatórios de fase
├── infra/                   SQL de operação (papel do backup, recuperação do gestor)
├── poc/fase1-viabilidade/   prova de conceito da Fase 1 (medições; o serviço no Render já foi apagado)
├── .github/workflows/       CI, backup diário e teste de restauração mensal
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
cd frontend && npm test && npm run build && npx oxlint
```

## Imagem de produção

```bash
docker build -t gestao-frota .
docker run -p 8080:8080 --env-file .env gestao-frota
```

## Documentação

Operação e uso:
- [docs/OPERACAO.md](docs/OPERACAO.md): produção, variáveis, publicação, o que vigiar, incidentes, recuperação do gestor
- [docs/INSTALACAO.md](docs/INSTALACAO.md): instalar no Android e no iPhone
- [docs/BACKUP.md](docs/BACKUP.md): backup cifrado, teste de restauração e configuração
- [docs/ANEXOS-DRIVE.md](docs/ANEXOS-DRIVE.md): anexos no Google Drive

Projeto:
- [docs/ROADMAP.md](docs/ROADMAP.md): fases e situação de cada uma
- [docs/ARQUITETURA.md](docs/ARQUITETURA.md): organização do código e princípios
- [docs/DECISOES.md](docs/DECISOES.md): registro de decisões técnicas
- [docs/LIMITACOES.md](docs/LIMITACOES.md): limitações dos serviços gratuitos e do modo offline
- [docs/fase1-viabilidade.md](docs/fase1-viabilidade.md): relatório da Fase 1 (medições e análise do projeto anterior)
- [docs/fase10-relatorio.md](docs/fase10-relatorio.md): relatório da Fase 10 e fechamento do projeto
- [docs/PROMPT-MASTER.md](docs/PROMPT-MASTER.md): requisitos originais (fonte única)

Especificação (Fase 2):
- [docs/REGRAS-NEGOCIO.md](docs/REGRAS-NEGOCIO.md): permissões, estados, regras e fórmulas financeiras
- [docs/MODELO-DADOS.md](docs/MODELO-DADOS.md): tabelas, restrições e índices
- [docs/SINCRONIZACAO.md](docs/SINCRONIZACAO.md): offline-first, push/pull, conflitos e pendências
- [docs/SEGURANCA.md](docs/SEGURANCA.md): autenticação, autorização, dados locais e auditoria
- [docs/API.md](docs/API.md): contratos REST e DTOs por papel
- [docs/TESTES.md](docs/TESTES.md): estratégia de testes e cenários obrigatórios
- [docs/fase2-ferramentas.md](docs/fase2-ferramentas.md): ferramentas e skills disponíveis
