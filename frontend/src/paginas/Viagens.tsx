import { useEffect, useState, type FormEvent } from 'react'
import { Link, useNavigate } from 'react-router'
import { Placa } from '../componentes/Placa.tsx'
import { CampoCidade } from '../componentes/CampoCidade.tsx'
import { Aviso, Botao, Campo, CampoNumero, Selecao, Texto } from '../componentes/ui.tsx'
import { api } from '../servicos/api.ts'
import { cidadesUsadas } from '../servicos/cidades.ts'
import { formatarData, formatarMoeda } from '../servicos/formato.ts'
import {
  COR_STATUS, NOME_STATUS, paraDecimalDaApi, type Acao, type Caminhao, type StatusViagem, type ViagemGestor,
} from '../servicos/operacao.ts'
import type { UsuarioResumo } from './Usuarios.tsx'

const FILTROS: { valor: StatusViagem | null; rotulo: string }[] = [
  { valor: 'EM_ANDAMENTO', rotulo: 'Em andamento' },
  { valor: 'PLANEJADA', rotulo: 'Planejadas' },
  { valor: 'CONCLUIDA', rotulo: 'Concluídas' },
  { valor: 'CANCELADA', rotulo: 'Canceladas' },
  { valor: null, rotulo: 'Todas' },
]

export default function Viagens() {
  const [filtro, setFiltro] = useState<StatusViagem | null>(null)
  const [lista, setLista] = useState<ViagemGestor[] | null>(null)
  const [erro, setErro] = useState<string | null>(null)
  const [nova, setNova] = useState(false)

  useEffect(() => {
    let atual = true
    api<ViagemGestor[]>('GET', `/gestor/viagens${filtro ? `?status=${filtro}` : ''}`)
      .then((l) => { if (atual) { setLista(l); setErro(null) } })
      .catch((e: unknown) => { if (atual) setErro(e instanceof Error ? e.message : 'Não foi possível carregar.') })
    return () => { atual = false }
  }, [filtro])

  return (
    <>
      <div className="flex flex-wrap items-center justify-between gap-3">
        <h1 className="text-3xl font-bold">Viagens</h1>
        {!nova && <Botao onClick={() => setNova(true)}>Nova viagem</Botao>}
      </div>
      {nova && <FormNovaViagem aoCancelar={() => setNova(false)} cidadesDaFrota={cidadesUsadas(lista ?? [])} />}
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
      {lista?.length === 0 && <p className="text-asfalto-suave">Nenhuma viagem nesta lista.</p>}
      <ul className="flex flex-col gap-3">
        {lista?.map((v) => (
          <li key={v.id}>
            <Link to={`/viagens/${v.id}`} className="block border-l-8 border-asfalto bg-white px-4 py-4 hover:bg-white/70">
              <div className="flex flex-wrap items-start justify-between gap-2">
                <p className="text-xl font-semibold">{v.origem} → {v.destino}</p>
                <span className={`rounded px-2 py-1 text-sm font-semibold ${COR_STATUS[v.status]}`}>
                  {NOME_STATUS[v.status]}
                </span>
              </div>
              <div className="mt-2 flex flex-wrap items-center gap-x-4 gap-y-2 text-asfalto-suave">
                <Placa placa={v.caminhao.placa} />
                <span>{v.motorista.nome}</span>
                {v.dataSaida && <span>Saída {formatarData(v.dataSaida)}</span>}
                <span className="font-semibold text-asfalto tabular-nums">Frete {formatarMoeda(v.valorFrete)}</span>
                {v.alertas.length > 0 && <span className="rounded bg-faixa px-2 text-asfalto">Alerta de KM</span>}
              </div>
            </Link>
          </li>
        ))}
      </ul>
    </>
  )
}

function FormNovaViagem({ aoCancelar, cidadesDaFrota }: { aoCancelar: () => void; cidadesDaFrota: string[] }) {
  const navegar = useNavigate()
  const [motoristas, setMotoristas] = useState<UsuarioResumo[]>([])
  const [caminhoes, setCaminhoes] = useState<Caminhao[]>([])
  const [f, setF] = useState({ motoristaId: '', caminhaoId: '', cliente: '', origem: '', destino: '', carga: '',
    pesoKg: '', valorFrete: '', observacoes: '' })
  const [erro, setErro] = useState<string | null>(null)
  const [ocupado, setOcupado] = useState(false)

  useEffect(() => {
    let atual = true
    Promise.all([api<UsuarioResumo[]>('GET', '/gestor/usuarios?situacao=ATIVO'), api<Caminhao[]>('GET', '/gestor/caminhoes')])
      .then(([u, c]) => {
        if (!atual) return
        setMotoristas(u.filter((x) => x.papel === 'MOTORISTA'))
        setCaminhoes(c.filter((x) => x.ativo))
      })
      .catch((e: unknown) => { if (atual) setErro(e instanceof Error ? e.message : 'Não foi possível carregar.') })
    return () => { atual = false }
  }, [])

  const campo = (nome: keyof typeof f) => ({
    value: f[nome],
    onChange: (e: { target: { value: string } }) => setF((x) => ({ ...x, [nome]: e.target.value })),
  })

  async function salvar(e: FormEvent) {
    e.preventDefault()
    const valorFrete = paraDecimalDaApi(f.valorFrete)
    if (!valorFrete) { setErro('Frete: informe o valor em reais, por exemplo 10.000,00.'); return }
    const pesoKg = f.pesoKg ? paraDecimalDaApi(f.pesoKg) : null
    if (f.pesoKg && !pesoKg) { setErro('Peso: informe os quilos, por exemplo 24.000.'); return }
    setErro(null)
    setOcupado(true)
    try {
      const r = await api<Acao<ViagemGestor>>('POST', '/gestor/viagens', {
        ...f, valorFrete, pesoKg, id: crypto.randomUUID(),
      })
      navegar(`/viagens/${r.viagem.id}`, { state: { avisos: r.avisos } })
    } catch (e) {
      setErro(e instanceof Error ? e.message : 'Não foi possível criar a viagem.')
      setOcupado(false)
    }
  }

  return (
    <form onSubmit={(e) => void salvar(e)} className="flex flex-col gap-4 bg-white p-4">
      <h2 className="text-xl font-semibold">Nova viagem</h2>
      {motoristas.length === 0 && (
        <Aviso tipo="atencao">Nenhum motorista ativo. Aprove os motoristas na aba Usuários.</Aviso>
      )}
      <div className="grid gap-4 sm:grid-cols-2">
        <Selecao rotulo="Motorista" required {...campo('motoristaId')}>
          <option value="">Escolha</option>
          {motoristas.map((m) => <option key={m.id} value={m.id}>{m.nome}</option>)}
        </Selecao>
        <Selecao rotulo="Caminhão" required {...campo('caminhaoId')}>
          <option value="">Escolha</option>
          {caminhoes.map((c) => <option key={c.id} value={c.id}>{c.placa}, {c.modelo}</option>)}
        </Selecao>
        <CampoCidade rotulo="Origem" required {...campo('origem')} daFrota={cidadesDaFrota} ajuda="Ex.: Rio Verde/GO" />
        <CampoCidade rotulo="Destino" required {...campo('destino')} daFrota={cidadesDaFrota} ajuda="Ex.: Santos/SP" />
        <Campo rotulo="Cliente" required {...campo('cliente')} />
        <Campo rotulo="Carga" opcional {...campo('carga')} />
        <CampoNumero rotulo="Peso (kg)" casas={2} opcional {...campo('pesoKg')} />
        <CampoNumero rotulo="Frete (R$)" casas={2} required {...campo('valorFrete')} />
      </div>
      <Texto rotulo="Observações" opcional {...campo('observacoes')} />
      {erro && <Aviso tipo="erro">{erro}</Aviso>}
      <div className="flex flex-wrap gap-2">
        <Botao type="submit" disabled={ocupado}>Criar viagem</Botao>
        <Botao variante="secundario" onClick={aoCancelar}>Cancelar</Botao>
      </div>
    </form>
  )
}
