# Fase 9 — Roteiro de testes em aparelhos reais

Estes testes **dependem do dono** (um Android e um iPhone de verdade) e não podem ser substituídos pelo Chromium do computador: o Safari do iOS tem regras próprias de armazenamento, cookies e Service Worker. Até serem feitos, a Fase 9 fica 🟡.

Anote em cada item: **OK**, **FALHOU** (com o que apareceu na tela) ou **NÃO FEITO**. Use uma conta de motorista e a de gestor; uma viagem planejada para o motorista ajuda.

## A. Android (Chrome)

| # | Passo | Esperado |
|---|---|---|
| A1 | Abrir o endereço no Chrome e entrar como motorista | Convite "Instale o aplicativo neste aparelho" com o botão **Instalar aplicativo** |
| A2 | Tocar em Instalar aplicativo | Janela do Chrome; depois, ícone **Frota** (caminhão em fundo azul) na tela inicial, sem bordas brancas |
| A3 | Abrir pelo ícone | Tela cheia, sem barra de endereço; continua conectado (não pede login) |
| A4 | Minha conta → Este aparelho | "Aplicativo instalado"; "dados protegidos" (ou o botão Proteger os dados) e o espaço em uso |
| A5 | Modo avião; fechar o app (tirar dos recentes); abrir pelo ícone | Abre sem internet, com as viagens; aviso "Sem conexão. Você pode continuar registrando normalmente." |
| A6 | Ainda em modo avião: iniciar a viagem e lançar uma despesa | Registro aceito; topo mostra "2 registros aguardando envio" |
| A7 | Fechar o app de novo e reabrir (ainda sem internet) | Os 2 registros continuam na fila |
| A8 | Tirar o modo avião, com o app aberto | Envia sozinho; "Tudo enviado". No computador, como gestor, a viagem aparece iniciada com a despesa |
| A9 | Depois de uma publicação nova (combinar comigo), abrir o app com um registro na fila | "Nova versão do aplicativo disponível."; tocar em Atualizar agora → app recarrega e o registro continua na fila e é enviado |
| A10 | Entrar como **gestor** no mesmo aparelho, esperar a carga, tocar em Sair | Volta para a tela de entrada; ao entrar de novo, a frota é baixada outra vez (D-043) |

## B. iPhone (Safari)

| # | Passo | Esperado |
|---|---|---|
| B1 | Abrir o endereço no Safari e entrar como motorista | Convite com os **3 passos do Safari** (sem botão de instalar) |
| B2 | Compartilhar → Adicionar à Tela de Início | Ícone **Frota** com o caminhão (não uma captura da página) e nome "Frota" |
| B3 | Abrir pelo ícone | Tela cheia. **Anotar:** pediu login de novo? (esperado: sim, na primeira vez) |
| B4 | Minha conta → Este aparelho | "Aplicativo instalado"; anotar o que diz sobre proteção e o espaço |
| B5 | Repetir A5 a A8 (modo avião, fechar, reabrir, registrar, voltar a internet) | Mesmo resultado do Android |
| B6 | **Persistência:** deixar o app instalado sem abrir por **3 dias** e abrir com internet | Continua conectado (sem pedir senha) e com os dados. Se pedir login, anotar quantos dias passaram |
| B7 | **Persistência com fila:** em modo avião, registrar uma despesa; fechar; abrir de novo no dia seguinte | A despesa continua na fila e é enviada ao voltar a internet |
| B8 | Repetir A9 (versão nova) | Mesmo resultado do Android |

## C. O que me mandar

- A tabela preenchida (pode ser foto ou texto).
- Capturas de tela dos itens que falharem e das telas A2/B2 (ícone) e A4/B4 (Este aparelho), que entram no [INSTALACAO.md](INSTALACAO.md).
- Modelo e versão de cada aparelho (ex.: "Galaxy A55, Android 15, Chrome 131"; "iPhone 13, iOS 18.2").
