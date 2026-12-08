import { useState, type FormEvent } from 'react'
import { Link, useNavigate } from 'react-router'
import { Aviso, Botao, Campo, PlacaDeCodigos } from '../componentes/ui.tsx'
import { TelaAvulsa } from '../componentes/TelaAvulsa.tsx'
import { api, ApiErro } from '../servicos/api.ts'

interface RespostaCadastro {
  situacao: 'GESTOR_ATIVO' | 'AGUARDANDO_APROVACAO'
  codigosEmergencia?: string[]
}

export default function CriarConta() {
  const navegar = useNavigate()
  const [dados, setDados] = useState({ nome: '', email: '', telefone: '', senha: '', confirmacao: '' })
  const [erros, setErros] = useState<Record<string, string>>({})
  const [erroGeral, setErroGeral] = useState<string | null>(null)
  const [enviando, setEnviando] = useState(false)
  const [codigos, setCodigos] = useState<string[] | null>(null)

  const mudar = (campo: keyof typeof dados) => (e: { target: { value: string } }) =>
    setDados({ ...dados, [campo]: e.target.value })

  async function enviar(e: FormEvent) {
    e.preventDefault()
    const novos: Record<string, string> = {}
    if (!dados.nome.trim()) novos.nome = 'Informe seu nome.'
    if (!dados.email.trim()) novos.email = 'Informe seu e-mail.'
    if (dados.senha.length < 8) novos.senha = 'A senha precisa ter pelo menos 8 caracteres.'
    if (dados.senha !== dados.confirmacao) novos.confirmacao = 'As duas senhas não são iguais.'
    setErros(novos)
    setErroGeral(null)
    if (Object.keys(novos).length > 0) return

    setEnviando(true)
    try {
      const r = await api<RespostaCadastro>('POST', '/auth/cadastro', {
        nome: dados.nome, email: dados.email, senha: dados.senha, telefone: dados.telefone || undefined,
      })
      if (r.situacao === 'GESTOR_ATIVO' && r.codigosEmergencia) setCodigos(r.codigosEmergencia)
      else navegar('/aguardando', { replace: true })
    } catch (err) {
      if (err instanceof ApiErro && err.codigo === 'EMAIL_JA_CADASTRADO') setErros({ email: err.message })
      else if (err instanceof ApiErro && err.codigo.startsWith('SENHA_')) setErros({ senha: err.message })
      else if (err instanceof ApiErro && err.codigo === 'EMAIL_INVALIDO') setErros({ email: err.message })
      else setErroGeral(err instanceof Error ? err.message : 'Não foi possível criar a conta.')
    } finally {
      setEnviando(false)
    }
  }

  if (codigos) {
    return (
      <TelaAvulsa titulo="Você é o gestor">
        <p>
          A sua foi a primeira conta criada, então você administra o sistema. Guarde os códigos abaixo em um lugar
          seguro, fora deste celular. Se esquecer a senha, cada código serve uma vez para criar uma nova.
        </p>
        <PlacaDeCodigos codigos={codigos} />
        <Aviso tipo="atencao">Estes códigos não aparecem de novo. Anote ou tire uma foto antes de continuar.</Aviso>
        <Botao onClick={() => navegar('/entrar', { replace: true })}>Já guardei, quero entrar</Botao>
      </TelaAvulsa>
    )
  }

  return (
    <TelaAvulsa titulo="Criar conta">
      <form onSubmit={enviar} className="flex flex-col gap-5" noValidate>
        {erroGeral && <Aviso tipo="erro">{erroGeral}</Aviso>}
        <Campo rotulo="Nome" autoComplete="name" value={dados.nome} onChange={mudar('nome')} erro={erros.nome} />
        <Campo rotulo="E-mail" type="email" autoComplete="email" inputMode="email" value={dados.email}
          onChange={mudar('email')} erro={erros.email} />
        <Campo rotulo="Telefone (opcional)" type="tel" autoComplete="tel" inputMode="tel" value={dados.telefone}
          onChange={mudar('telefone')} />
        <Campo rotulo="Senha" type="password" autoComplete="new-password" value={dados.senha}
          onChange={mudar('senha')} erro={erros.senha} ajuda="Pelo menos 8 caracteres." />
        <Campo rotulo="Repita a senha" type="password" autoComplete="new-password" value={dados.confirmacao}
          onChange={mudar('confirmacao')} erro={erros.confirmacao} />
        <Botao type="submit" disabled={enviando}>{enviando ? 'Criando…' : 'Criar conta'}</Botao>
      </form>
      <Link to="/entrar" className="font-semibold text-placa underline underline-offset-4">Já tenho conta</Link>
    </TelaAvulsa>
  )
}
