# Roadmap

Cada fase depende da aprovação da anterior. Legenda: ✅ concluída · 🟡 parcialmente concluída · ⏳ não iniciada · 🔒 bloqueada.

| Fase | Nome | Situação | Observações |
|---|---|---|---|
| 1 | Teste de viabilidade e análise do projeto anterior | ✅ | Aprovada em 07/12/2026. Render (Virginia) + Neon (us-east-1) viáveis. [Relatório](fase1-viabilidade.md) |
| 2 | Arquitetura e especificação | ✅ | Aprovada em 07/12/2026, com todas as decisões propostas: [regras](REGRAS-NEGOCIO.md), [dados](MODELO-DADOS.md), [sincronização](SINCRONIZACAO.md), [segurança](SEGURANCA.md), [API](API.md), [testes](TESTES.md), [decisões](DECISOES.md) |
| 3 | Fundação técnica e autenticação | ✅ | Aprovada em 07/12/2026. Publicada no Render (42 testes no back-end, 15 no front-end; subida 31,7 s). [Relatório](fase3-relatorio.md) |
| 4 | Gestão da frota e financeiro | ✅ | Aprovada em 08/12/2026, depois de testada pelo usuário em produção (66 testes no back-end, 24 no front-end). [Relatório](fase4-relatorio.md) |
| 5 | Offline do motorista | ✅ | Aprovada em 08/12/2026, depois de testada pelo usuário em produção (82 testes no back-end, 49 no front-end, com as melhorias pedidas na aprovação). [Relatório](fase5-relatorio.md) |
| 6 | Offline do gestor e conflitos | ✅ | Aprovada em 09/12/2026, depois de testada pelo usuário em produção (95 testes no back-end, 59 no front-end). [Relatório](fase6-relatorio.md) |
| 7 | Painel e relatórios | ✅ | Aprovada em 09/12/2026, depois de publicada (CI verde). [Relatório](fase7-relatorio.md) |
| 8 | Backup e recuperação | 🟡 | Implementada e testada com PostgreSQL, pg_dump 17 e rclone reais em 09/12/2026. **Falta a configuração com as contas do dono** (Neon, Drive B, Secrets) e o primeiro teste real. [Guia](BACKUP.md) · [Relatório](fase8-relatorio.md) |
| 9 | PWA final e produção | ✅ | Aprovada em 09/12/2026 depois de testada pelo usuário no iPhone (persistência por vários dias e Android real ainda em observação). Publicada (commit `037bcef`, CI verde) (ícones, instalação, proteção dos dados, limites, revisão de segurança, operação). **Faltam os testes em Android e iPhone reais** ([roteiro](fase9-roteiro-aparelhos.md)). [Relatório](fase9-relatorio.md) |
| 10 | Evoluções | 🟡 | Em andamento por etapas ([relatório](fase10-relatorio.md)): 10.1 implementada em 09/12/2026. | Ver os [lembretes para o fim do projeto](#lembretes-para-o-fim-do-projeto) e a [atualização pedida pelo usuário](fase10-atualizacao.md). |

## Lembretes para o fim do projeto

Pedidos do usuário em 08/12/2026, para tratar na reta final (Fases 9 e 10):
- **Domínio curto** no lugar de `gestao-frota-j3n1.onrender.com`. Antes de registrar, pedir autorização, porque é um serviço pago.
- **PWA no iOS:** conferir a instalação pelo Safari ("Adicionar à Tela de Início"), ícones e tela de abertura, e os limites do iOS (armazenamento, Service Worker e sincronização em segundo plano).
- **Instalação no Android:** botão ou convite "Instalar aplicativo" e teste num celular de verdade.
- **Atualização do sistema (09/12/2026):** regras, notificações, anexos, PDF da viagem, menu sanduíche e identidade visual nova. Pedido já filtrado contra o que existe em [fase10-atualizacao.md](fase10-atualizacao.md).

## O que já existe (07/12/2026)

| Item | Estado | Evidência |
|---|---|---|
| Esqueleto Spring Boot com módulos documentados | Implementado | `mvnw verify`: 3 testes, 0 falhas (PostgreSQL 17 real via Testcontainers) |
| `GET /api/saude` público; resto da API negado | Implementado | Teste `FrotaApplicationTest` |
| Esqueleto React + TS com status do servidor | Implementado | `npm test`: 4 testes; `npm run build` sem erros |
| Formatação pt-BR (R$, dd/mm/aaaa, São Paulo) | Implementado | `formato.test.ts` |
| Dockerfile de produção com CDS | Implementado e no ar | Render: `gestao-frota-j3n1.onrender.com` (relatório da Fase 1, §2.7) |
| CI no GitHub Actions | Implementado | Execução verde no commit `ab1e40c` (back-end, front-end e imagem) |
| Manifest do PWA | Completo na Fase 9 (ícones PNG 192/512, maskable e Apple) | `Page.getInstallabilityErrors` vazio no Chromium |
