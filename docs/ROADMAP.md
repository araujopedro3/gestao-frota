# Roadmap

Cada fase depende da aprovação da anterior. Legenda: ✅ concluída · 🟡 parcialmente concluída · ⏳ não iniciada · 🔒 bloqueada.

| Fase | Nome | Situação | Observações |
|---|---|---|---|
| 1 | Teste de viabilidade e análise do projeto anterior | ✅ | Aprovada em 07/12/2026. Render (Virginia) + Neon (us-east-1) viáveis. [Relatório](fase1-viabilidade.md) |
| 2 | Arquitetura e especificação | ✅ | Aprovada em 07/12/2026, com todas as decisões propostas: [regras](REGRAS-NEGOCIO.md), [dados](MODELO-DADOS.md), [sincronização](SINCRONIZACAO.md), [segurança](SEGURANCA.md), [API](API.md), [testes](TESTES.md), [decisões](DECISOES.md) |
| 3 | Fundação técnica e autenticação | ✅ | Aprovada em 07/12/2026. Publicada no Render (42 testes no back-end, 15 no front-end; subida 31,7 s). [Relatório](fase3-relatorio.md) |
| 4 | Gestão da frota e financeiro | ✅ | Aprovada em 08/12/2026, depois de testada pelo usuário em produção (66 testes no back-end, 24 no front-end). [Relatório](fase4-relatorio.md) |
| 5 | Offline do motorista | ✅ | Aprovada em 08/12/2026, depois de testada pelo usuário em produção (82 testes no back-end, 49 no front-end, com as melhorias pedidas na aprovação). [Relatório](fase5-relatorio.md) |
| 6 | Offline do gestor e conflitos | ⏳ | |
| 7 | Painel e relatórios | ⏳ | |
| 8 | Backup e recuperação | ⏳ | |
| 9 | PWA final e produção | ⏳ | |
| 10 | Evoluções | ⏳ | |

## O que já existe (07/12/2026)

| Item | Estado | Evidência |
|---|---|---|
| Esqueleto Spring Boot com módulos documentados | Implementado | `mvnw verify`: 3 testes, 0 falhas (PostgreSQL 17 real via Testcontainers) |
| `GET /api/saude` público; resto da API negado | Implementado | Teste `FrotaApplicationTest` |
| Esqueleto React + TS com status do servidor | Implementado | `npm test`: 4 testes; `npm run build` sem erros |
| Formatação pt-BR (R$, dd/mm/aaaa, São Paulo) | Implementado | `formato.test.ts` |
| Dockerfile de produção com CDS | Implementado e no ar | Render: `gestao-frota-j3n1.onrender.com` (relatório da Fase 1, §2.7) |
| CI no GitHub Actions | Implementado | Execução verde no commit `ab1e40c` (back-end, front-end e imagem) |
| Manifest do PWA | Parcial (sem Service Worker, sem ícones PNG) | — |
