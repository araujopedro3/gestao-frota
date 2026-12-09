import { useEffect, useState } from 'react'
import { Aviso, Botao, Campo, PlacaDeCodigos } from '../componentes/ui.tsx'
import { api } from '../servicos/api.ts'
import { formatarData, formatarDataHora } from '../servicos/formato.ts'
import { useSessao } from '../sessao/contexto.ts'
import { EVENTO_DECISAO } from './Decisoes.tsx'
import type { Papel } from '../sessao/tipos.ts'

type Situacao = 'AGUARDANDO' | 'ATIVO' | 'INATIVO'

export interface UsuarioResumo {
  id: string
  nome: string
  email: string
  telefone: string | null
  papel: Papel
  situacao: Situacao
  criadoEm: string
}

interface Aparelho {
  id: string
  nome: string
  plataforma: string
  ativo: boolean
  criadoEm: string
  ultimaSincronizacao: string | null
}

const FILTROS: { valor: Situacao | null; rotulo: string }[] = [
  { valor: 'AGUARDANDO', rotulo: 'Aguardando' },
  { valor: 'ATIVO', rotulo: 'Ativos' },
  { valor: 'INATIVO', rotulo: 'Inativos' },
  { valor: null, rotulo: 'Todos' },
]

const NOME_SITUACAO: Record<Situacao, string> = { AGUARDANDO: 'Aguardando aprovação', ATIVO: 'Ativo', INATIVO: 'Inativo' }
const COR_SITUACAO: Record<Situacao, string> = {
  AGUARDANDO: 'bg-faixa text-asfalto', ATIVO: 'bg-placa text-white', INATIVO: 'bg-linha text-asfalto',
}

export default function Usuarios() {
  const [filtro, setFiltro] = useState<Situacao | null>('AGUARDANDO')
  const [lista, setLista] = useState<UsuarioResumo[] | null>(null)
  const [erro, setErro] = useState<string | null>(null)
  // Muda depois de cada ação (aprovar, desativar...) para buscar a lista de novo.
  const [versao, setVersao] = useState(0)

  useEffect(() => {
    // Se o filtro mudar antes de a resposta chegar, a resposta antiga é descartada: sem isto, clicar rápido em
    // "Aguardando" e depois em "Ativos" poderia terminar mostrando a lista de aguardando.
    let atual = true
    api<UsuarioResumo[]>('GET', `/gestor/usuarios${filtro ? `?situacao=${filtro}` : ''}`)
      .then((l) => { if (atual) { setLista(l); setErro(null) } })
      .catch((e: unknown) => { if (atual) setErro(e instanceof Error ? e.message : 'Não foi possível carregar os usuários.') })
    return () => { atual = false }
  }, [filtro, versao])

  const recarregar = async () => setVersao((v) => v + 1)

  return (
    <>
      <h1 className="text-3xl font-bold">Usuários</h1>
      <div role="group" aria-label="Filtrar por situação" className="-mx-5 flex gap-2 overflow-x-auto px-5 pb-1">
        {FILTROS.map((f) => (
          <button key={f.rotulo} type="button" aria-pressed={filtro === f.valor} onClick={() => setFiltro(f.valor)}
            className={`min-h-12 shrink-0 rounded-full border-2 px-4 font-semibold ${
              filtro === f.valor ? 'border-asfalto bg-asfalto text-white' : 'border-linha bg-white'}`}>
            {f.rotulo}
          </button>
        ))}
      </div>
      {erro && <Aviso tipo="erro">{erro}</Aviso>}
      {lista === null && !erro && <p className="text-asfalto-suave">Carregando…</p>}
      {lista?.length === 0 && (
        <p className="text-asfalto-suave">
          {filtro === 'AGUARDANDO' ? 'Ninguém aguardando aprovação.' : 'Nenhum usuário nesta lista.'}
        </p>
      )}
      <ul className="flex flex-col gap-3">
        {lista?.map((u) => <LinhaUsuario key={u.id} usuario={u} aoMudar={recarregar} />)}
      </ul>
    </>
  )
}

type Painel = null | 'desativar' | 'promover' | 'codigo' | 'aparelhos'

function LinhaUsuario({ usuario: u, aoMudar }: { usuario: UsuarioResumo; aoMudar: () => Promise<void> }) {
  const { usuario: eu } = useSessao()
  const souEu = eu?.id === u.id
  const [painel, setPainel] = useState<Painel>(null)
  const [erro, setErro] = useState<string | null>(null)
  const [ocupado, setOcupado] = useState(false)
  const [senha, setSenha] = useState('')
  const [codigo, setCodigo] = useState<{ codigo: string; expiraEm: string } | null>(null)
  const [aparelhos, setAparelhos] = useState<Aparelho[] | null>(null)

  async function executar(acao: () => Promise<unknown>, recarregar = true) {
    setErro(null)
    setOcupado(true)
    try {
      await acao()
      // Aprovar, desativar ou promover muda a lista de motoristas que o aparelho guarda: sincroniza já.
      window.dispatchEvent(new Event(EVENTO_DECISAO))
      if (recarregar) await aoMudar()
    } catch (e) {
      setErro(e instanceof Error ? e.message : 'A ação falhou.')
    } finally {
      setOcupado(false)
    }
  }

  function abrir(p: Painel) {
    setErro(null)
    setSenha('')
    setPainel(painel === p ? null : p)
    if (p === 'aparelhos' && painel !== 'aparelhos') {
      void executar(async () => setAparelhos(await api<Aparelho[]>('GET', `/gestor/usuarios/${u.id}/dispositivos`)), false)
    }
  }

  return (
    <li className="border-l-8 border-asfalto bg-white px-4 py-4">
      <div className="flex flex-wrap items-start justify-between gap-2">
        <div>
          <p className="text-xl font-semibold">{u.nome}{souEu && <span className="font-normal text-asfalto-suave"> (você)</span>}</p>
          <p className="break-all text-asfalto-suave">{u.email}{u.telefone && `, ${u.telefone}`}</p>
          <p className="text-sm text-asfalto-suave">
            {u.papel === 'GESTOR' ? 'Gestor' : 'Motorista'}, cadastro em {formatarData(u.criadoEm)}
          </p>
        </div>
        <span className={`rounded px-2 py-1 text-sm font-semibold ${COR_SITUACAO[u.situacao]}`}>
          {NOME_SITUACAO[u.situacao]}
        </span>
      </div>

      <div className="mt-4 flex flex-wrap gap-2">
        {u.situacao !== 'ATIVO' && (
          <Botao disabled={ocupado} onClick={() => void executar(() => api('POST', `/gestor/usuarios/${u.id}/aprovar`))}>
            {u.situacao === 'AGUARDANDO' ? 'Aprovar' : 'Reativar'}
          </Botao>
        )}
        {u.situacao === 'ATIVO' && !souEu && (
          <Botao variante="perigo" onClick={() => abrir('desativar')}>Desativar</Botao>
        )}
        {u.situacao === 'ATIVO' && u.papel === 'MOTORISTA' && (
          <Botao variante="secundario" onClick={() => abrir('promover')}>Tornar gestor</Botao>
        )}
        {!souEu && u.situacao !== 'AGUARDANDO' && (
          <Botao variante="secundario" onClick={() => { setCodigo(null); abrir('codigo') }}>Código de recuperação</Botao>
        )}
        <Botao variante="secundario" onClick={() => abrir('aparelhos')}>Aparelhos</Botao>
      </div>

      {erro && <div className="mt-4"><Aviso tipo="erro">{erro}</Aviso></div>}

      {painel === 'desativar' && (
        <div className="mt-4 flex flex-col gap-3 border-t-2 border-linha pt-4">
          <p>{u.nome} perde o acesso na hora, em todos os aparelhos. Os registros feitos por essa pessoa continuam.</p>
          <div className="flex flex-wrap gap-2">
            <Botao variante="perigo" disabled={ocupado}
              onClick={() => void executar(() => api('POST', `/gestor/usuarios/${u.id}/desativar`))}>
              Desativar {u.nome.split(' ')[0]}
            </Botao>
            <Botao variante="secundario" onClick={() => setPainel(null)}>Cancelar</Botao>
          </div>
        </div>
      )}

      {painel === 'promover' && (
        <form className="mt-4 flex flex-col gap-3 border-t-2 border-linha pt-4"
          onSubmit={(e) => { e.preventDefault(); void executar(() => api('POST', `/gestor/usuarios/${u.id}/promover`, { senhaConfirmacao: senha })) }}>
          <p>Como gestor, {u.nome} verá fretes, recebimentos e lucro, e poderá aprovar e desativar pessoas.
            Para confirmar, digite a sua senha.</p>
          <Campo rotulo="Sua senha" type="password" autoComplete="current-password" value={senha}
            onChange={(e) => setSenha(e.target.value)} />
          <Botao type="submit" disabled={ocupado || !senha}>Tornar {u.nome.split(' ')[0]} gestor</Botao>
        </form>
      )}

      {painel === 'codigo' && (
        <div className="mt-4 flex flex-col gap-3 border-t-2 border-linha pt-4">
          {codigo ? (
            <>
              <p>Passe este código para {u.nome} por um canal de confiança. Vale até {formatarDataHora(codigo.expiraEm)} e serve uma vez.</p>
              <PlacaDeCodigos codigos={[codigo.codigo]} />
            </>
          ) : (
            <>
              <p>Gera um código para {u.nome} criar uma senha nova. Um código anterior ainda não usado deixa de valer.</p>
              <Botao disabled={ocupado} onClick={() => void executar(async () =>
                setCodigo(await api('POST', `/gestor/usuarios/${u.id}/codigo-redefinicao`)), false)}>
                Gerar código
              </Botao>
            </>
          )}
        </div>
      )}

      {painel === 'aparelhos' && (
        <div className="mt-4 border-t-2 border-linha pt-4">
          {aparelhos === null && !erro && <p className="text-asfalto-suave">Carregando…</p>}
          {aparelhos?.length === 0 && <p className="text-asfalto-suave">Nenhum aparelho usado ainda.</p>}
          <ul className="flex flex-col gap-3">
            {aparelhos?.map((a) => (
              <li key={a.id} className="flex flex-wrap items-center justify-between gap-2">
                <div>
                  <p className="font-semibold">{a.nome}</p>
                  <p className="text-sm text-asfalto-suave">
                    Primeiro acesso em {formatarData(a.criadoEm)}{a.ativo ? '' : '. Revogado'}
                  </p>
                </div>
                {a.ativo && (
                  <Botao variante="perigo" disabled={ocupado} onClick={() => void executar(async () => {
                    await api('POST', `/gestor/dispositivos/${a.id}/revogar`)
                    setAparelhos(await api<Aparelho[]>('GET', `/gestor/usuarios/${u.id}/dispositivos`))
                  }, false)}>
                    Revogar
                  </Botao>
                )}
              </li>
            ))}
          </ul>
        </div>
      )}
    </li>
  )
}
