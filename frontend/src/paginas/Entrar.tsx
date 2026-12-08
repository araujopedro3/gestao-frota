import { useState, type FormEvent } from 'react'
import { Link, useNavigate } from 'react-router'
import { Aviso, Botao, Campo } from '../componentes/ui.tsx'
import { TelaAvulsa } from '../componentes/TelaAvulsa.tsx'
import { ApiErro } from '../servicos/api.ts'
import { useSessao } from '../sessao/contexto.ts'

export default function Entrar() {
  const { entrar, aviso } = useSessao()
  const navegar = useNavigate()
  const [email, setEmail] = useState('')
  const [senha, setSenha] = useState('')
  const [erro, setErro] = useState<string | null>(null)
  const [enviando, setEnviando] = useState(false)

  async function enviar(e: FormEvent) {
    e.preventDefault()
    setErro(null)
    setEnviando(true)
    try {
      await entrar(email, senha)
      navegar('/', { replace: true })
    } catch (err) {
      if (err instanceof ApiErro && err.codigo === 'AGUARDANDO_APROVACAO') {
        navegar('/aguardando', { replace: true })
        return
      }
      setErro(err instanceof Error ? err.message : 'Não foi possível entrar.')
    } finally {
      setEnviando(false)
    }
  }

  return (
    <TelaAvulsa titulo="Entrar">
      <form onSubmit={enviar} className="flex flex-col gap-5" noValidate>
        {aviso && !erro && <Aviso tipo="atencao">{aviso}</Aviso>}
        {erro && <Aviso tipo="erro">{erro}</Aviso>}
        <Campo rotulo="E-mail" type="email" autoComplete="username" inputMode="email" required
          value={email} onChange={(e) => setEmail(e.target.value)} />
        <Campo rotulo="Senha" type="password" autoComplete="current-password" required
          value={senha} onChange={(e) => setSenha(e.target.value)} />
        <Botao type="submit" disabled={enviando}>{enviando ? 'Entrando…' : 'Entrar'}</Botao>
      </form>
      <div className="flex flex-col gap-3 border-t-2 border-linha pt-6">
        <Link to="/criar-conta" className="font-semibold text-placa underline underline-offset-4">Criar conta</Link>
        <Link to="/recuperar-senha" className="font-semibold text-placa underline underline-offset-4">Esqueci minha senha</Link>
      </div>
    </TelaAvulsa>
  )
}
