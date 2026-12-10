# Anexos no Google Drive: configuração (etapa 10.8, D-057)

Passo a passo para o dono ligar os anexos de comprovantes. Enquanto ele não for feito, o sistema funciona
normalmente e a tela da viagem diz "Os anexos de comprovantes ainda não foram configurados no servidor".

**Conta A** é a conta Google que vai guardar os arquivos (15 GB grátis, divididos com o Gmail dela). A conta B, do
backup, recebe uma cópia cifrada dos anexos toda noite (10.8b): veja BACKUP.md §2.6, que usa os mesmos três valores
do passo 2 como Secrets do GitHub.

**Sem sinal (10.8b):** a foto anexada fica guardada no celular e sobe sozinha quando a conexão voltar.

## 1. Projeto e cliente OAuth no Google Cloud (uma vez, cerca de 15 minutos)

1. Entre em https://console.cloud.google.com com a **conta A**. Crie um projeto, por exemplo "gestao-frota-anexos".
2. **APIs e serviços → Biblioteca:** ative a **Google Drive API**.
3. **Tela de consentimento OAuth** (em alguns painéis, "Google Auth Platform"):
   - tipo **Externo**;
   - nome do app: "Gestão de Frota";
   - e-mail de suporte: o da conta A;
   - escopo: `.../auth/drive.file`. É um escopo "não sensível": não exige verificação do Google.
   - **Branding** (exigido para publicar): domínio autorizado `gestao-frota-j3n1.onrender.com` (o `onrender.com`
     sozinho é recusado: é compartilhado), página inicial `https://gestao-frota-j3n1.onrender.com` e política de
     privacidade `https://gestao-frota-j3n1.onrender.com/privacidade.html`. **Sem logotipo:** com logo, o Google
     exige verificação.
4. Na mesma tela, **publique o app ("Em produção")**. Em modo de teste, o acesso **expira em 7 dias** e os anexos
   param de funcionar.
5. **Credenciais → Criar credenciais → ID do cliente OAuth:**
   - tipo **App para computador**;
   - baixe o JSON (client_secret_….json) para uma pasta fora do repositório.

## 2. Gerar o token (no seu computador)

```
node infra/anexos/gerar-token-drive.mjs C:\caminho\client_secret.json C:\Users\pedro\Documents\gestao-frota-drive-PRODUCAO.txt
```

- O script mostra um endereço. Abra-o no navegador, entre com a **conta A** e autorize.
  - O Google pode avisar "app não verificado". É o seu próprio app: clique em "Avançado → Acessar".
- As três variáveis vão para o arquivo de saída. Nada aparece na tela.
- Não mande esse arquivo para ninguém e não o coloque no Git.

## 3. Render

Em **Environment**, crie `DRIVE_CLIENT_ID`, `DRIVE_CLIENT_SECRET` e `DRIVE_REFRESH_TOKEN` com os valores do arquivo.
Salve: o Render reinicia o serviço.

## 4. Conferir

1. Abra uma viagem em andamento e anexe uma foto numa despesa.
2. No Drive da conta A, aparece a pasta **"Gestão de Frota - anexos"** com o arquivo.
3. Toque em "Ver foto" no aplicativo.

Se der "Não foi possível guardar o arquivo agora", veja o log do Render, procurando por "Anexo". Os motivos comuns:
- `invalid_grant`: o token foi revogado, ou o app ficou em modo de teste e o token expirou. Volte ao passo 2.
- `HTTP 403`: a Google Drive API não está ativada no projeto.

## Cuidados

- **Não mexa** na pasta "Gestão de Frota - anexos" pelo Drive: o sistema guarda o identificador de cada arquivo.
  - Renomear não atrapalha.
  - Apagar ou mover para a lixeira faz o anexo parar de abrir no sistema.
- **Cortar o acesso** (por exemplo, se o token vazar):
  1. Entre em myaccount.google.com → Segurança → Apps com acesso à conta e remova "Gestão de Frota".
  2. Gere um token novo (passo 2).
- **Espaço:** a foto é reduzida no celular, para cerca de 300 KB. 15 GB comportam dezenas de milhares de
  comprovantes, mas o Gmail da conta A usa o mesmo espaço.
