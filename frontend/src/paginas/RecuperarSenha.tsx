import { useState, type FormEvent } from 'react'
import { Link } from 'react-router'
import { Aviso, Botao, Campo } from '../componentes/ui.tsx'
import { TelaAvulsa } from '../componentes/TelaAvulsa.tsx'
import { api } from '../servicos/api.ts'

/** Sem e-mail (D-007): o motorista recebe o código do gestor; o gestor usa um dos seus códigos de emergência. */
export default function RecuperarSenha() {
  const [dados, setDados] = useState({ email: '', codigo: '', novaSenha: '', confirmacao: '' })
  const [erro, setErro] = useState<string | null>(null)
  const [enviando, setEnviando] = useState(false)
  const [pronto, setPronto] = useState(false)

  const mudar = (campo: keyof typeof dados) => (e: { target: { value: string } }) =>
    setDados({ ...dados, [campo]: e.target.value })

  async function enviar(e: FormEvent) {
    e.preventDefault()
    setErro(null)
    if (dados.novaSenha !== dados.confirmacao) {
      setErro('As duas senhas não são iguais.')
      return
    }
    setEnviando(true)
    try {
      await api('POST', '/auth/redefinir', { email: dados.email, codigo: dados.codigo, novaSenha: dados.novaSenha })
      setPronto(true)
    } catch (err) {
      setErro(err instanceof Error ? err.message : 'Não foi possível trocar a senha.')
    } finally {
      setEnviando(false)
    }
  }

  if (pronto) {
    return (
      <TelaAvulsa titulo="Senha trocada">
        <Aviso tipo="sucesso">Senha trocada. Por segurança, todos os aparelhos foram desconectados.</Aviso>
        <Link to="/entrar" className="font-semibold text-placa underline underline-offset-4">Entrar com a nova senha</Link>
      </TelaAvulsa>
    )
  }

  return (
    <TelaAvulsa titulo="Recuperar senha">
      <p>
        Peça ao gestor um código de recuperação. Ele vale por 24 horas e serve uma vez só. Se você é o gestor,
        use um dos códigos que recebeu ao criar a conta.
      </p>
      <form onSubmit={enviar} className="flex flex-col gap-5" noValidate>
        {erro && <Aviso tipo="erro">{erro}</Aviso>}
        <Campo rotulo="E-mail" type="email" autoComplete="username" inputMode="email" value={dados.email}
          onChange={mudar('email')} />
        <Campo rotulo="Código" autoComplete="one-time-code" autoCapitalize="characters" spellCheck={false}
          placeholder="XXXX-XXXX-XXXX" value={dados.codigo} onChange={mudar('codigo')} />
        <Campo rotulo="Nova senha" type="password" autoComplete="new-password" value={dados.novaSenha}
          onChange={mudar('novaSenha')} ajuda="Pelo menos 8 caracteres." />
        <Campo rotulo="Repita a nova senha" type="password" autoComplete="new-password" value={dados.confirmacao}
          onChange={mudar('confirmacao')} />
        <Botao type="submit" disabled={enviando}>{enviando ? 'Trocando…' : 'Trocar senha'}</Botao>
      </form>
      <Link to="/entrar" className="font-semibold text-placa underline underline-offset-4">Voltar para a entrada</Link>
    </TelaAvulsa>
  )
}
