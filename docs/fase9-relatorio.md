# Fase 9 — PWA final e produção: relatório

Plano aprovado em 09/12/2026 com as recomendações A a D. **Situação: implementada e testada localmente (e com o Chromium real); faltam os testes em Android e iPhone reais, que dependem do dono.** **Publicada em 09/12/2026** (commit `037bcef`; CI verde com 155 testes no back-end e 0 pulados; produção servindo o manifest novo, os ícones PNG e o `apple-touch-icon`; `/api/gestor/espaco` sem login → 401).

## 1. O que foi feito

**PWA**
- Ícones PNG (192, 512, maskable 512 com margem de recorte, Apple 180) gerados do `icone.svg` atual com o Chromium já instalado. Manifest completo (`id`, `description`, `lang`, `categories`, ícones `any` e `maskable`), metatags da Apple (`apple-touch-icon`, título "Frota") e os PNGs no cache do Service Worker.
- **Convite de instalação**: botão "Instalar aplicativo" no Android/Chrome (`beforeinstallprompt`) e os 3 passos do Safari no iPhone. "Agora não" esconde por 30 dias.
- **Minha conta → Este aparelho**: se o app está instalado, se o navegador protege os dados (`storage.persisted()`), botão "Proteger os dados" e o espaço em uso.
- **Gestor que sai leva os dados embora** (D-043), se nada estiver pendente.

**Produção e segurança**
- Limite do corpo: 413 `CORPO_GRANDE` acima de 256 KB (sincronização) ou 64 KB (resto), antes de ler o JSON. O aparelho monta lotes de até 200 KB (D-044). Pendência da Fase 5 resolvida.
- **IP real atrás do proxy confirmado por teste** (pendência aberta desde a especificação, SEGURANCA.md §4).
- Aviso de espaço no banco para o gestor a partir de 70% (D-046).
- Recuperação manual do único gestor: script SQL testado (D-045). Pendência da D-007 resolvida.
- Actions atualizadas (checkout v7, setup-java v6, setup-node v7): fim dos avisos do Node 20.
- Dependabot mensal e agrupado (Maven, npm, Actions, Docker).

**Documentação**: README reescrito; `OPERACAO.md` (produção, variáveis, publicação, vigilância, incidentes, recuperação, banco cheio, domínio); `INSTALACAO.md` (para motoristas e gestores); roteiro de testes nos aparelhos; D-043 a D-047; SEGURANCA, SINCRONIZACAO, API, LIMITACOES, ARQUITETURA e ROADMAP atualizados.

## 2. Arquivos

- **Front-end novos:** `public/icone-192.png`, `icone-512.png`, `icone-maskable-512.png`, `apple-touch-icon.png`; `src/servicos/instalacao.ts` (+ teste); `src/componentes/Instalacao.tsx`; `src/dados-locais/banco.test.ts`.
- **Front-end alterados:** `index.html`, `manifest.webmanifest`, `vite.config.ts` (lista do SW), `main.tsx`, `Casca.tsx`, `MinhaConta.tsx`, `SessaoContexto.tsx`, `banco.ts` (`apagarDadosSeNadaPendente`), `sincronizacao.ts` (`loteQueCabe`), `backup.ts` (`avisoDoEspaco`), `AvisoDeBackup.tsx` (faixa compartilhada + `AvisoDeEspaco`).
- **Back-end novos:** `usuarios/infraestrutura/LimiteDoCorpo.java`; `backup/aplicacao/EspacoNoBanco.java`; testes `LimiteDoCorpoTest`, `LimiteDoCorpoIntegracaoTest`, `IpRealAtrasDoProxyTest`, `RecuperacaoManualDoGestorTest`.
- **Back-end alterados:** `BackupController` (`GET /api/gestor/espaco`), `application.properties` (`app.banco.limite-mb`), `EstadoDoBackupTest`.
- **Infra/CI:** `infra/recuperacao/recuperar-gestor.sql`, `.github/dependabot.yml`, os 3 workflows, `.env.example`.
- **Docs:** `README.md`, `docs/OPERACAO.md`, `docs/INSTALACAO.md`, `docs/fase9-roteiro-aparelhos.md`, este relatório e os demais citados acima.

## 3. Decisões

- **D-043** — "Sair" do gestor apaga o banco local, só sem pendências. O motorista mantém (precisa reabrir offline e não tem dado financeiro). Alternativa descartada: criptografia com chave no aparelho (D-016 mantida).
- **D-044** — 256 KB/64 KB no servidor, 200 KB no aparelho. A folga evita que o aparelho monte um lote que o servidor recusa.
- **D-045** — Recuperação do gestor por SQL com pgcrypto: nenhuma rota nova no servidor (seria uma porta de entrada a mais) e nenhuma ferramenta para instalar.
- **D-046** — Espaço medido pelo PostgreSQL, não pela API do Neon (exigiria uma chave de API no Render).
- **D-047** — Convite de instalação; ícones sem dependência nova; servidor dormindo aceito; domínio fora.

## 4. Testes executados (com evidência)

| O quê | Resultado |
|---|---|
| `./mvnw verify` (Docker, pg_dump 17 e rclone reais) | **155 testes, 0 falhas, 0 pulados** (Fase 8: 141). BUILD SUCCESS |
| `npm test` | **94 testes**, 17 arquivos, 0 falhas (Fase 8: 81) |
| `npm run build` e `npx oxlint` | sem erros, 0 avisos |
| Chromium real sobre o build (`vite preview`), via protocolo de depuração | Service Worker `activated`; `Page.getInstallabilityErrors` = **[]**; manifest sem erros; os 5 ícones e o manifest no cache; **sem internet**, a página abre ("Gestão de Frota", tela montada) e o ícone 512 responde 200 `image/png` |
| `IpRealAtrasDoProxyTest` com `forward-headers-strategy=none` (contraprova) | **falha** como esperado ("outra pessoa, outro IP real" recebeu 429), então o teste mede de fato a configuração |
| Produção (`curl`, só leitura) | `/api/saude` 200 em 0,65 s; CSP, HSTS, `nosniff`, `X-Frame-Options: DENY`, `Referrer-Policy: no-referrer`, `Permissions-Policy`; `/api` com `Cache-Control: no-store` |
| `npm audit` (com e sem as de desenvolvimento) | 0 vulnerabilidades |

Testes novos, por comportamento: lote > 256 KB → 413 e 200 KB passa; outra rota > 64 KB → 413; envio sem `Content-Length` acima do limite não chega ao controller, e abaixo chega inteiro; IP inventado não escapa do limite e o vizinho com outro IP real não é bloqueado; script de recuperação: login com a senha nova, sessão antiga cai, auditoria gravada, pgcrypto removido; e-mail de motorista → erro e nada muda; esquecer a senha-modelo → erro; espaço: regra 70/90 e valor igual ao `pg_database_size`, motorista → 403; aparelho: lote corta em 100 ou 200 KB sem mudar a ordem e sempre envia ao menos 1; gestor sem pendências → banco apagado, com fila → nada apagado; convite: instalado, Android, iPhone, sem evento, dispensa de 30 dias; faixa de espaço aparece com 73%.

## 5. O que NÃO foi testado

- **Android e iPhone reais**: instalação, ícone na tela inicial, sessão do PWA no iOS após dias, `storage.persist()` no Safari, atualização com fila pendente em aparelho ([roteiro](fase9-roteiro-aparelhos.md)).
- A janela de instalação de verdade (`prompt()`): o Chromium sem tela não a mostra; só foi confirmado que o app é **instalável**.
- O botão "Sair" do gestor ligado à tela (a função foi testada; a ligação em `SessaoContexto` não tem teste de componente).
- Configurações do painel do Render (*Health Check Path*, *Auto-Deploy*): não tenho acesso; ficaram na lista do dono (OPERACAO.md §9).
- Os workflows com as Actions novas: só rodam no GitHub, depois do push.
- O `INSTALACAO.md` ficou **sem capturas de tela**: as boas são as dos aparelhos reais, pedidas no roteiro.

## 6. Problemas encontrados

- Um `grep` meu deu a falsa impressão de que só um PNG entrava no cache do SW e de que a produção não mandava os cabeçalhos de segurança (HEAD + `\r`). Conferido de outra forma, estava tudo certo; nada foi mudado por causa disso.
- No teste de D-043 inverti a ordem dos argumentos de `enfileirar`; corrigido no teste.
- A pendência do `X-Forwarded-For` estava marcada "confirmar na Fase 3" e não tinha sido confirmada. Agora tem teste.

## 7. Pendências

- Testes nos aparelhos (dono).
- Render: *Health Check Path* `/api/saude` e *Auto-Deploy* após o CI (dono).
- Configuração do backup (Fase 8, BACKUP.md §2) (dono).
- Desenho definitivo do ícone/logo: Fase 10.
- PIN do aplicativo (D-016): ideia para a Fase 10.

## 8. Como validar

1. `cd backend && ./mvnw verify` e `cd frontend && npm test && npm run build && npx oxlint`.
2. `cd frontend && npm run build && npx vite preview`, abrir `http://localhost:4173` no Chrome: DevTools → Application → Manifest sem erros e o ícone de instalar na barra de endereço; Minha conta → Este aparelho.
3. Depois de publicado: seguir o [roteiro dos aparelhos](fase9-roteiro-aparelhos.md).

## 9. Situação

✅ **Aprovada pelo usuário em 09/12/2026**, depois de testar no iPhone ("pelo que testei no iOS está correto"). Registro do que essa aprovação cobre e do que não cobre:
- **iPhone:** testado pelo usuário, sem falhas relatadas. Os itens de **persistência ao longo de dias** (B6: 3 dias sem abrir; B7: fila de um dia para o outro) não podiam estar prontos no dia da publicação; ficam como observação contínua. Se o iPhone pedir login ou perder a fila depois de alguns dias, isso vira correção.
- **Android:** não relatado. O Chromium confirmou que o app é instalável e abre offline, mas um aparelho Android real não foi testado.

## 10. Posso seguir para a próxima fase?

Sim: o usuário aprovou e pediu para prosseguir. Próximo passo: plano da Fase 10.
