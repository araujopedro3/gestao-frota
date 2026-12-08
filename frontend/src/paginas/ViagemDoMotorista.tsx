import { useCallback, useEffect, useState } from 'react'
import { Link, useParams } from 'react-router'
import { FormDespesa, ListaDespesas } from '../componentes/Lancamentos.tsx'
import { Placa } from '../componentes/Placa.tsx'
import { Aviso, Avisos, Botao, Campo, Dado } from '../componentes/ui.tsx'
import { useExecucao } from '../componentes/useExecucao.ts'
import { api } from '../servicos/api.ts'
import { formatarData, formatarDataHora, formatarDecimal } from '../servicos/formato.ts'
import {
  COR_STATUS, NOME_EVENTO, NOME_STATUS, TEXTO_AVISO, hojeIso, type Acao, type Despesa, type ItemHistorico,
  type ViagemMotorista,
} from '../servicos/operacao.ts'

/**
 * Tela do motorista na estrada: o essencial grande e no topo (rota, placa, botão de iniciar/finalizar),
 * despesas logo abaixo. Nenhum valor de frete existe aqui.
 */
export default function ViagemDoMotorista() {
  const { id } = useParams()
  const [v, setV] = useState<ViagemMotorista | null>(null)
  const [despesas, setDespesas] = useState<Despesa[]>([])
  const [historico, setHistorico] = useState<ItemHistorico[]>([])
  const [avisos, setAvisos] = useState<string[]>([])
  const [erro, setErro] = useState<string | null>(null)
  const [lancando, setLancando] = useState(false)
  const [versao, setVersao] = useState(0)

  useEffect(() => {
    let atual = true
    Promise.all([
      api<ViagemMotorista>('GET', `/motorista/viagens/${id}`),
      api<Despesa[]>('GET', `/motorista/viagens/${id}/despesas`),
      api<ItemHistorico[]>('GET', `/motorista/viagens/${id}/historico`),
    ]).then(([viagem, d, h]) => {
      if (!atual) return
      setV(viagem); setDespesas(d); setHistorico(h); setErro(null)
    }).catch((e: unknown) => { if (atual) setErro(e instanceof Error ? e.message : 'Não foi possível carregar.') })
    return () => { atual = false }
  }, [id, versao])

  const concluir = useCallback((novos: string[] = []) => {
    setLancando(false)
    setAvisos(novos)
    setVersao((x) => x + 1)
  }, [])

  if (!v) return erro ? <Aviso tipo="erro">{erro}</Aviso> : <p className="text-asfalto-suave">Carregando…</p>

  return (
    <>
      <Link to="/" className="font-semibold underline underline-offset-4">Voltar às minhas viagens</Link>
      <header className="flex flex-col gap-2">
        <div className="flex flex-wrap items-start justify-between gap-2">
          <h1 className="text-3xl font-bold">{v.origem} → {v.destino}</h1>
          <span className={`rounded px-2 py-1 font-semibold ${COR_STATUS[v.status]}`}>{NOME_STATUS[v.status]}</span>
        </div>
        <div className="flex flex-wrap items-center gap-3">
          <Placa placa={v.caminhao.placa} />
          <span className="text-lg">{v.caminhao.modelo}</span>
        </div>
      </header>
      {erro && <Aviso tipo="erro">{erro}</Aviso>}
      <Avisos avisos={avisos} textos={TEXTO_AVISO} />

      {(v.status === 'PLANEJADA' || v.status === 'EM_ANDAMENTO') && (
        <Transicao viagem={v} aoConcluir={concluir} />
      )}

      <section aria-labelledby="t-dados" className="bg-white p-4">
        <h2 id="t-dados" className="sr-only">Dados da viagem</h2>
        <dl className="grid grid-cols-2 gap-4">
          <Dado rotulo="Cliente">{v.cliente ?? '—'}</Dado>
          <Dado rotulo="Carga">{v.carga ?? '—'}</Dado>
          <Dado rotulo="Peso">{v.pesoKg ? `${formatarDecimal(v.pesoKg, 0)} kg` : '—'}</Dado>
          <Dado rotulo="Saída">{v.dataSaida ? formatarData(v.dataSaida) : '—'}</Dado>
          <Dado rotulo="KM na saída">{v.kmInicial !== null ? formatarDecimal(String(v.kmInicial), 0) : '—'}</Dado>
          <Dado rotulo="KM na chegada">{v.kmFinal !== null ? formatarDecimal(String(v.kmFinal), 0) : '—'}</Dado>
        </dl>
        {v.observacoes && <p className="mt-3 max-w-prose">{v.observacoes}</p>}
      </section>

      <section aria-labelledby="t-despesas" className="flex flex-col gap-3">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <h2 id="t-despesas" className="text-2xl font-semibold">Minhas despesas</h2>
          {v.status === 'EM_ANDAMENTO' && !lancando && <Botao onClick={() => setLancando(true)}>Lançar despesa</Botao>}
        </div>
        {v.status === 'PLANEJADA' && <p className="text-asfalto-suave">Inicie a viagem para lançar despesas.</p>}
        {lancando && (
          <FormDespesa url={`/motorista/viagens/${v.id}/despesas`} aoConcluir={concluir} aoFechar={() => setLancando(false)} />
        )}
        <ListaDespesas despesas={despesas} urlCancelar={(d) => `/motorista/despesas/${d.id}/cancelar`}
          podeCancelar={() => v.status === 'EM_ANDAMENTO'} aoMudar={() => concluir()} />
      </section>

      <section aria-labelledby="t-historico" className="flex flex-col gap-3">
        <h2 id="t-historico" className="text-2xl font-semibold">Histórico</h2>
        <ol className="flex flex-col gap-2 border-l-4 border-linha pl-4">
          {historico.map((h) => (
            <li key={h.id}>
              <span className="font-semibold">{NOME_EVENTO[h.evento] ?? h.evento}</span>
              <span className="text-asfalto-suave">, {formatarDataHora(h.ocorridoEm)}</span>
            </li>
          ))}
        </ol>
      </section>
    </>
  )
}

function Transicao({ viagem: v, aoConcluir }: { viagem: ViagemMotorista; aoConcluir: (avisos: string[]) => void }) {
  const iniciar = v.status === 'PLANEJADA'
  const [km, setKm] = useState('')
  const [data, setData] = useState(hojeIso())
  const { erro, ocupado, executar } = useExecucao()
  return (
    <form className="flex flex-col gap-4 border-l-8 border-faixa bg-white p-4" onSubmit={(e) => {
      e.preventDefault()
      void executar(async () => {
        const corpo = iniciar
          ? { kmInicial: Number(km.replace(/\D/g, '')), dataSaida: data, ocorridoEm: new Date().toISOString() }
          : { kmFinal: Number(km.replace(/\D/g, '')), dataChegada: data, ocorridoEm: new Date().toISOString() }
        const r = await api<Acao<ViagemMotorista>>('POST', `/motorista/viagens/${v.id}/${iniciar ? 'iniciar' : 'finalizar'}`, corpo)
        setKm('')
        aoConcluir(r.avisos)
      })
    }}>
      <h2 className="text-2xl font-semibold">{iniciar ? 'Começar a viagem' : 'Cheguei ao destino'}</h2>
      <div className="grid gap-4 sm:grid-cols-2">
        <Campo rotulo={iniciar ? 'KM do painel agora' : 'KM do painel na chegada'} inputMode="numeric"
          autoComplete="off" value={km} onChange={(e) => setKm(e.target.value)} required
          ajuda={!iniciar && v.kmInicial !== null ? `Na saída: ${formatarDecimal(String(v.kmInicial), 0)}` : undefined} />
        <Campo rotulo={iniciar ? 'Data de saída' : 'Data de chegada'} type="date" value={data}
          onChange={(e) => setData(e.target.value)} required />
      </div>
      {erro && <Aviso tipo="erro">{erro}</Aviso>}
      <Botao type="submit" disabled={ocupado} className="sm:max-w-md">
        {iniciar ? 'Iniciar viagem' : 'Finalizar viagem'}
      </Botao>
    </form>
  )
}
