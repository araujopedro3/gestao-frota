// Gera o DRIVE_REFRESH_TOKEN da conta A (etapa 10.8, D-057). Roda no SEU computador, uma vez.
//
//   node infra/anexos/gerar-token-drive.mjs <caminho-do-client_secret.json> <arquivo-de-saida.txt>
//
// O client_secret.json é o que o Google Cloud baixa ao criar o cliente OAuth do tipo "App para computador".
// O script abre um endereço local, você entra com a conta A no navegador e autoriza; o resultado (as três
// variáveis para o Render) vai para o arquivo de saída. Nada é mostrado na tela, e nada vai para o repositório.
// Escopo: drive.file (o sistema só enxerga os arquivos que ele mesmo criar).
import { createHash, randomBytes } from 'node:crypto'
import { existsSync, readFileSync, writeFileSync } from 'node:fs'
import { createServer } from 'node:http'

const [credenciais, saida] = process.argv.slice(2)
if (!credenciais || !saida) {
  console.error('Uso: node infra/anexos/gerar-token-drive.mjs <client_secret.json> <arquivo-de-saida.txt>')
  process.exit(1)
}
if (existsSync(saida)) {
  console.error(`O arquivo ${saida} já existe. Escolha outro nome (o script não sobrescreve).`)
  process.exit(1)
}
const json = JSON.parse(readFileSync(credenciais, 'utf8'))
const c = json.installed ?? json.web
if (!c?.client_id || !c?.client_secret) {
  console.error('Este arquivo não parece o client_secret.json de um cliente OAuth "App para computador".')
  process.exit(1)
}
const estado = randomBytes(16).toString('hex')
const verificador = randomBytes(32).toString('base64url')
const desafio = createHash('sha256').update(verificador).digest('base64url')

const servidor = createServer(async (req, res) => {
  const url = new URL(req.url, 'http://127.0.0.1')
  if (url.pathname !== '/') { res.writeHead(404); res.end(); return }
  const fim = (texto) => { res.writeHead(200, { 'Content-Type': 'text/plain; charset=utf-8' }); res.end(texto); servidor.close() }
  if (url.searchParams.get('state') !== estado) return fim('Resposta inesperada (state diferente). Rode o script de novo.')
  const codigo = url.searchParams.get('code')
  if (!codigo) return fim(`O Google não autorizou: ${url.searchParams.get('error') ?? 'sem código'}.`)
  const r = await fetch('https://oauth2.googleapis.com/token', {
    method: 'POST', headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
    body: new URLSearchParams({ code: codigo, client_id: c.client_id, client_secret: c.client_secret,
      redirect_uri: redirecionamento, grant_type: 'authorization_code', code_verifier: verificador }),
  })
  const t = await r.json()
  if (!r.ok || !t.refresh_token) {
    console.error(`Falhou (HTTP ${r.status}, ${t.error ?? 'sem refresh_token'}). Confira se o app está "Em produção".`)
    return fim('Falhou. Veja a mensagem no terminal.')
  }
  writeFileSync(saida, [
    'Anexos no Google Drive (etapa 10.8). NÃO coloque este arquivo no Git nem mande para ninguém.',
    'Copie cada linha como uma variável de ambiente no Render (Environment):', '',
    `DRIVE_CLIENT_ID=${c.client_id}`, `DRIVE_CLIENT_SECRET=${c.client_secret}`, `DRIVE_REFRESH_TOKEN=${t.refresh_token}`, '',
    'Para cortar o acesso: myaccount.google.com > Segurança > Apps com acesso à conta > remover.', '',
  ].join('\n'), { mode: 0o600 })
  console.log(`Pronto: as três variáveis estão em ${saida}.`)
  fim('Pronto. Pode fechar esta aba e voltar ao terminal.')
})
let redirecionamento
servidor.listen(0, '127.0.0.1', () => {
  redirecionamento = `http://127.0.0.1:${servidor.address().port}`
  const auth = new URL('https://accounts.google.com/o/oauth2/v2/auth')
  auth.search = new URLSearchParams({ client_id: c.client_id, redirect_uri: redirecionamento, response_type: 'code',
    scope: 'https://www.googleapis.com/auth/drive.file', access_type: 'offline', prompt: 'consent', state: estado,
    code_challenge: desafio, code_challenge_method: 'S256' }).toString()
  console.log('Abra este endereço no navegador e entre com a CONTA A (a que vai guardar os anexos):\n')
  console.log(auth.toString() + '\n')
})
