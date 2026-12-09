import { useEffect, useState, type FormEvent, type ReactNode } from 'react'
import { EsteAparelho } from '../componentes/Instalacao.tsx'
import { Aviso, Botao, Campo, PlacaDeCodigos } from '../componentes/ui.tsx'
import { api } from '../servicos/api.ts'
import { formatarDataHora } from '../servicos/formato.ts'
import { useSessao } from '../sessao/contexto.ts'
import {
  ativarNotificacoes, desativarNotificacoes, estadoNotificacoes, type EstadoNotificacoes,
} from '../servicos/notificacoes.ts'

interface SessaoAberta {
  id: string
  aparelho: string
  criadaEm: string
  ultimoUsoEm: string
  atual: boolean
}

export default function MinhaConta() {
  const { usuario } = useSessao()
  return (
    <>
      <h1 className="text-3xl font-bold">Minha conta</h1>
      <Notificacoes gestor={usuario?.papel === 'GESTOR'} />
      <TrocarSenha />
      <Sessoes />
      <EsteAparelho />
      {usuario?.papel === 'GESTOR' && <CodigosDeEmergencia />}
    </>
  )
}

function Secao({ titulo, children }: { titulo: string; children: ReactNode }) {
  return (
    <section className="flex flex-col gap-4 bg-superficie px-4 py-5">
      <h2 className="text-xl font-bold">{titulo}</h2>
      {children}
    </section>
  )
}

const EXPLICACAO: Record<EstadoNotificacoes, string> = {
  SEM_SUPORTE: 'Este navegador não oferece notificações. No Android, use o Chrome; no computador, Chrome, Edge ou Firefox.',
  INSTALAR_PRIMEIRO: 'No iPhone, as notificações só funcionam com o aplicativo instalado: Compartilhar → "Adicionar à Tela de Início". Depois, abra pelo ícone e volte aqui (iOS 16.4 ou mais novo).',
  DESLIGADAS_NO_SERVIDOR: 'As notificações ainda não foram configuradas no servidor.',
  BLOQUEADAS: 'As notificações estão bloqueadas para este aplicativo. Libere nas configurações do aparelho e volte aqui.',
  INATIVAS: 'Desligadas neste aparelho.',
  ATIVAS: 'Ligadas neste aparelho.',
}

function Notificacoes({ gestor }: { gestor: boolean }) {
  const [estado, setEstado] = useState<EstadoNotificacoes | null>(null)
  const [erro, setErro] = useState<string | null>(null)
  const [ocupado, setOcupado] = useState(false)

  useEffect(() => {
    let ativo = true
    estadoNotificacoes().then((e) => { if (ativo) setEstado(e) })
      .catch(() => { if (ativo) setErro('Sem conexão agora: não deu para conferir as notificações.') })
    return () => { ativo = false }
  }, [])

  const executar = (acao: () => Promise<void>) => {
    setOcupado(true)
    setErro(null)
    // A ação começa aqui, no toque: o iPhone só mostra o pedido de permissão se ele vier direto do toque.
    acao().then(() => estadoNotificacoes()).then(setEstado)
      .catch((e: unknown) => setErro(e instanceof Error ? e.message : 'Não foi possível mudar as notificações.'))
      .finally(() => setOcupado(false))
  }

  return (
    <Secao titulo="Notificações">
      <p>
        {gestor
          ? 'Receba um aviso quando uma viagem for iniciada ou finalizada.'
          : 'Receba um aviso quando uma viagem nova for passada para você.'}
        {' '}O aviso não mostra valores.
      </p>
      {estado && <p className="font-semibold">{EXPLICACAO[estado]}</p>}
      {erro && <Aviso tipo="erro">{erro}</Aviso>}
      {estado === 'INATIVAS' && (
        <Botao disabled={ocupado} onClick={() => executar(ativarNotificacoes)}>
          {ocupado ? 'Ativando…' : 'Ativar notificações'}
        </Botao>
      )}
      {estado === 'ATIVAS' && (
        <Botao variante="secundario" disabled={ocupado} onClick={() => executar(desativarNotificacoes)}>
          {ocupado ? 'Desativando…' : 'Desativar neste aparelho'}
        </Botao>
      )}
    </Secao>
  )
}

function TrocarSenha() {
  const [d, setD] = useState({ atual: '', nova: '', confirmacao: '' })
  const [msg, setMsg] = useState<{ tipo: 'erro' | 'sucesso'; texto: string } | null>(null)
  const [enviando, setEnviando] = useState(false)

  async function enviar(e: FormEvent) {
    e.preventDefault()
    if (d.nova !== d.confirmacao) {
      setMsg({ tipo: 'erro', texto: 'As duas senhas novas não são iguais.' })
      return
    }
    setEnviando(true)
    setMsg(null)
    try {
      await api('POST', '/eu/senha', { senhaAtual: d.atual, novaSenha: d.nova })
      setD({ atual: '', nova: '', confirmacao: '' })
      setMsg({ tipo: 'sucesso', texto: 'Senha trocada. Os outros aparelhos foram desconectados.' })
    } catch (err) {
      setMsg({ tipo: 'erro', texto: err instanceof Error ? err.message : 'Não foi possível trocar a senha.' })
    } finally {
      setEnviando(false)
    }
  }

  return (
    <Secao titulo="Trocar senha">
      <form onSubmit={enviar} className="flex max-w-md flex-col gap-4" noValidate>
        {msg && <Aviso tipo={msg.tipo}>{msg.texto}</Aviso>}
        <Campo rotulo="Senha atual" type="password" autoComplete="current-password" value={d.atual}
          onChange={(e) => setD({ ...d, atual: e.target.value })} />
        <Campo rotulo="Nova senha" type="password" autoComplete="new-password" value={d.nova}
          onChange={(e) => setD({ ...d, nova: e.target.value })} ajuda="Pelo menos 8 caracteres." />
        <Campo rotulo="Repita a nova senha" type="password" autoComplete="new-password" value={d.confirmacao}
          onChange={(e) => setD({ ...d, confirmacao: e.target.value })} />
        <Botao type="submit" disabled={enviando}>Trocar senha</Botao>
      </form>
    </Secao>
  )
}

function Sessoes() {
  const [lista, setLista] = useState<SessaoAberta[] | null>(null)
  const [erro, setErro] = useState<string | null>(null)

  const [versao, setVersao] = useState(0)

  useEffect(() => {
    let atual = true
    api<SessaoAberta[]>('GET', '/eu/sessoes')
      .then((l) => { if (atual) setLista(l) })
      .catch((e: unknown) => { if (atual) setErro(e instanceof Error ? e.message : 'Não foi possível carregar os aparelhos.') })
    return () => { atual = false }
  }, [versao])

  async function encerrar(id: string) {
    setErro(null)
    try {
      await api('DELETE', `/eu/sessoes/${id}`)
      setVersao((v) => v + 1)
    } catch (e) {
      setErro(e instanceof Error ? e.message : 'Não foi possível desconectar.')
    }
  }

  return (
    <Secao titulo="Aparelhos conectados">
      {erro && <Aviso tipo="erro">{erro}</Aviso>}
      <ul className="flex flex-col gap-3">
        {lista?.map((s) => (
          <li key={s.id} className="flex flex-wrap items-center justify-between gap-2">
            <div>
              <p className="font-semibold">{s.aparelho}{s.atual && ' (este aparelho)'}</p>
              <p className="text-sm text-asfalto-suave">Último uso em {formatarDataHora(s.ultimoUsoEm)}</p>
            </div>
            {!s.atual && <Botao variante="perigo" onClick={() => void encerrar(s.id)}>Desconectar</Botao>}
          </li>
        ))}
      </ul>
    </Secao>
  )
}

function CodigosDeEmergencia() {
  const [senha, setSenha] = useState('')
  const [codigos, setCodigos] = useState<string[] | null>(null)
  const [erro, setErro] = useState<string | null>(null)

  async function gerar(e: FormEvent) {
    e.preventDefault()
    setErro(null)
    try {
      setCodigos((await api<{ codigos: string[] }>('POST', '/gestor/eu/codigos-emergencia', { senhaConfirmacao: senha })).codigos)
      setSenha('')
    } catch (err) {
      setErro(err instanceof Error ? err.message : 'Não foi possível gerar os códigos.')
    }
  }

  return (
    <Secao titulo="Códigos de emergência">
      {codigos ? (
        <>
          <PlacaDeCodigos codigos={codigos} />
          <Aviso tipo="atencao">Os códigos antigos não valem mais. Guarde estes fora deste aparelho; eles não aparecem de novo.</Aviso>
        </>
      ) : (
        <form onSubmit={gerar} className="flex max-w-md flex-col gap-4">
          <p>Servem para você recuperar a sua senha sem depender de ninguém. Gerar uma lista nova invalida a anterior.</p>
          {erro && <Aviso tipo="erro">{erro}</Aviso>}
          <Campo rotulo="Sua senha" type="password" autoComplete="current-password" value={senha}
            onChange={(e) => setSenha(e.target.value)} />
          <Botao type="submit" disabled={!senha}>Gerar códigos novos</Botao>
        </form>
      )}
    </Secao>
  )
}
