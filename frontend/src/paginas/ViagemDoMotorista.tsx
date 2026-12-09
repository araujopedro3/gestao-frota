import { useCallback, useState } from 'react'
import { Link, useParams } from 'react-router'
import { AnexosDoLancamento, AvisoDosAnexos } from '../componentes/Anexos.tsx'
import { useAnexosDaViagem } from '../componentes/useAnexosDaViagem.ts'
import { FormDespesa, ListaDespesas, SeloPendente } from '../componentes/Lancamentos.tsx'
import { DetalhesNaFicha } from '../componentes/DetalhesDaViagem.tsx'
import { LembreteDeFinalizacao } from '../componentes/LembreteDeFinalizacao.tsx'
import { Placa } from '../componentes/Placa.tsx'
import { Aviso, Avisos, Botao, CLASSE_BOTAO_LINK, Campo, CampoNumero, Dado, Texto } from '../componentes/ui.tsx'
import { useExecucao } from '../componentes/useExecucao.ts'
import { useLocal, useSincronizacao, type ResultadoRegistro } from '../dados-locais/contexto.ts'
import { despesasComFila, historicoComFila, viagemComFila, type DespesaLocal, type ViagemLocal } from '../dados-locais/visao.ts'
import { formatarData, formatarDataHora, formatarDecimal, formatarMoeda, referenciaKm } from '../servicos/formato.ts'
import { consumoDaViagem, somar } from '../servicos/financas.ts'
import {
  COR_STATUS, NOME_EVENTO, NOME_STATUS, TEXTO_AVISO, hojeIso, type ViagemMotorista,
} from '../servicos/operacao.ts'

/** Mensagem curta depois de uma ação: confirmada pelo servidor, guardada no aparelho ou recusada. */
interface Retorno {
  avisos: string[]
  guardada: boolean
  recusa: ResultadoRegistro['recusa']
}

/**
 * Tela do motorista na estrada: o essencial grande e no topo (rota, placa, botão de iniciar/finalizar),
 * despesas logo abaixo. Tudo é lido do aparelho e toda ação vai primeiro para a fila: funciona sem sinal.
 * Nenhum valor de frete existe aqui.
 */
export default function ViagemDoMotorista() {
  const { id = '' } = useParams()
  const { banco, registrar } = useSincronizacao()
  const [retorno, setRetorno] = useState<Retorno | null>(null)
  const [lancando, setLancando] = useState(false)
  const anexos = useAnexosDaViagem(id)

  const dados = useLocal(async () => {
    const [viagem, despesas, historico, fila, todas] = await Promise.all([
      banco.viagens.get(id), banco.despesas.where('viagemId').equals(id).toArray(),
      banco.historico.where('viagemId').equals(id).toArray(), banco.fila.orderBy('ordem').toArray(),
      banco.viagens.toArray(),
    ])
    if (!viagem) return null
    return {
      v: viagemComFila(viagem, fila),
      kmDeReferencia: kmDeReferencia(viagem, todas.map((x) => viagemComFila(x, fila))),
      despesas: despesasComFila(id, despesas, fila),
      historico: historicoComFila(id, historico, fila),
    }
  }, [banco, id])

  const concluir = useCallback((r: ResultadoRegistro) => {
    setLancando(false)
    setRetorno({ avisos: r.avisos, guardada: !r.enviada && !r.recusa, recusa: r.recusa })
  }, [])

  if (dados === undefined) return <p className="text-asfalto-suave">Carregando…</p>
  if (dados === null) {
    return (
      <>
        <Link to="/" className="font-semibold underline underline-offset-4">Voltar às minhas viagens</Link>
        <Aviso tipo="erro">Esta viagem não está mais com você. Se precisar dela, fale com o gestor.</Aviso>
      </>
    )
  }
  const { v, despesas, historico, kmDeReferencia: kmBase } = dados

  return (
    <>
      <Link to="/" className="font-semibold underline underline-offset-4">Voltar às minhas viagens</Link>
      <header className="flex flex-col gap-2">
        <div className="flex flex-wrap items-start justify-between gap-2">
          <h1 className="text-3xl font-bold">{v.origem} → {v.destino}</h1>
          <span className={`rounded-full px-3 py-1 font-semibold ${COR_STATUS[v.status]}`}>{NOME_STATUS[v.status]}</span>
        </div>
        <div className="flex flex-wrap items-center gap-3">
          <Placa placa={v.caminhao.placa} />
          <span className="text-lg">{v.caminhao.modelo}</span>
          {v.pendente && <SeloPendente />}
        </div>
      </header>
      {retorno?.recusa && (
        <Aviso tipo="erro">
          <p>{retorno.recusa.mensagem}</p>
          {retorno.recusa.sugestao && <p>{retorno.recusa.sugestao}</p>}
        </Aviso>
      )}
      {retorno?.guardada && (
        <Aviso tipo="sucesso">Guardado neste aparelho. Será enviado sozinho assim que houver conexão.</Aviso>
      )}
      <Avisos avisos={retorno?.avisos ?? []} textos={TEXTO_AVISO} />

      {(v.status === 'PLANEJADA' || v.status === 'EM_ANDAMENTO') && (
        <Transicao key={v.status} viagem={v} kmBase={kmBase} despesas={despesas} aoConcluir={concluir}
          aoLancarDespesa={() => {
            // O formulário de despesa abre lá embaixo; o que já foi digitado na finalização continua aqui.
            setLancando(true)
            requestAnimationFrame(() => document.getElementById('t-despesas')?.scrollIntoView?.({ behavior: 'smooth' }))
          }} />
      )}

      {v.status === 'CONCLUIDA' && (
        <Link to={`/minhas-viagens/${v.id}/comprovante`} className={CLASSE_BOTAO_LINK}>Comprovante da viagem (PDF)</Link>
      )}

      <section aria-labelledby="t-dados" className="bg-superficie p-4">
        <h2 id="t-dados" className="sr-only">Dados da viagem</h2>
        <dl className="grid grid-cols-2 gap-4">
          <Dado rotulo="Cliente">{v.cliente ?? '—'}</Dado>
          <Dado rotulo="Carga">{v.carga ?? '—'}</Dado>
          <Dado rotulo="Peso">{v.pesoKg ? `${formatarDecimal(v.pesoKg, 0)} kg` : '—'}</Dado>
          <Dado rotulo="Saída">{v.dataSaida ? formatarData(v.dataSaida) : '—'}</Dado>
          <Dado rotulo="KM na saída">{v.kmInicial !== null ? formatarDecimal(String(v.kmInicial), 0) : '—'}</Dado>
          <Dado rotulo="KM na chegada">{v.kmFinal !== null ? formatarDecimal(String(v.kmFinal), 0) : '—'}</Dado>
        </dl>
        <p className="mt-3"><span className="font-semibold">Consumo médio: </span>{consumoDaViagem(v, despesas)}</p>
        <DetalhesNaFicha d={v} />
        {v.observacoes && <p className="mt-3 max-w-prose">{v.observacoes}</p>}
        {v.observacoesFinalizacao && (
          <p className="mt-3 max-w-prose"><span className="font-semibold">Na chegada: </span>{v.observacoesFinalizacao}</p>
        )}
      </section>

      <section aria-labelledby="t-despesas" className="flex flex-col gap-3">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <h2 id="t-despesas" className="text-2xl font-semibold">Despesas da viagem</h2>
          {v.status === 'EM_ANDAMENTO' && !lancando && <Botao onClick={() => setLancando(true)}>Lançar despesa</Botao>}
        </div>
        {v.status === 'PLANEJADA' && <p className="text-asfalto-suave">Inicie a viagem para lançar despesas.</p>}
        {lancando && (
          <FormDespesa aoFechar={() => setLancando(false)} aoConcluir={() => undefined}
            aoSalvar={async (d) => {
              const r = await registrar({ tipo: 'REGISTRAR_DESPESA', viagemId: v.id, ...d })
              concluir(r)
              return r.avisos
            }} />
        )}
        {despesas.some((d) => !d.cancelada) && (
          <p className="text-lg"><span className="font-semibold">Total: </span>
            {formatarMoeda(somar(despesas.filter((d) => !d.cancelada).map((d) => d.valor), 2))}</p>
        )}
        {/* Todas as despesas da viagem (D-051); ele só cancela as que lançou, e só com a viagem em andamento. */}
        <ListaDespesas despesas={despesas} aoMudar={() => undefined}
          podeCancelar={(d) => v.status === 'EM_ANDAMENTO' && d.lancadaPorVoce !== false}
          etiqueta={(d) => (d.lancadaPorVoce === false ? 'Lançada pelo gestor' : null)}
          responsavel={(d) => (d.responsavelId ? 'Multa sob sua responsabilidade' : null)}
          cancelar={async (d, motivo) => {
            concluir(await registrar({ tipo: 'CANCELAR_DESPESA', viagemId: v.id, despesaId: d.id, motivo }))
          }}
          extra={(d) => (
            // Vê os anexos de todas as despesas da viagem; anexa só nas que ele lançou (D-057).
            <AnexosDoLancamento anexos={anexos} alvo="DESPESA" alvoId={d.id} pendente={d.pendente}
              podeAnexar={!d.cancelada && d.lancadaPorVoce !== false} podeRemover={(a) => a.enviadoPorVoce} />
          )} />
        {despesas.length > 0 && <AvisoDosAnexos anexos={anexos} />}
      </section>

      <section aria-labelledby="t-historico" className="flex flex-col gap-3">
        <h2 id="t-historico" className="text-2xl font-semibold">Histórico</h2>
        <ol className="flex flex-col gap-2 border-l-4 border-linha pl-4">
          {historico.map((h) => (
            <li key={h.id}>
              <span className="font-semibold">{NOME_EVENTO[h.evento] ?? h.evento}</span>
              <span className="text-asfalto-suave">, {formatarDataHora(h.ocorridoEm)}</span>
              {h.pendente && <span className="text-asfalto-suave"> (aguardando envio)</span>}
            </li>
          ))}
        </ol>
      </section>
    </>
  )
}

/**
 * Último KM conhecido do caminhão: o do servidor ou, se for maior, o KM de chegada de outra viagem com a mesma
 * placa feita neste aparelho (ex.: o motorista terminou uma viagem offline e já vai começar a próxima).
 */
function kmDeReferencia(v: ViagemMotorista, doAparelho: ViagemMotorista[]): number | null {
  const kms = doAparelho.filter((x) => x.id !== v.id && x.caminhao.placa === v.caminhao.placa && x.kmFinal != null)
    .map((x) => x.kmFinal as number)
  const todos = [v.caminhao.ultimaKm ?? null, ...kms].filter((k): k is number => k != null)
  return todos.length ? Math.max(...todos) : null
}

function Transicao({ viagem: v, kmBase, despesas, aoConcluir, aoLancarDespesa }: {
  viagem: ViagemLocal; kmBase: number | null; despesas: DespesaLocal[]; aoConcluir: (r: ResultadoRegistro) => void
  aoLancarDespesa: () => void
}) {
  const { registrar } = useSincronizacao()
  const iniciar = v.status === 'PLANEJADA'
  const [km, setKm] = useState('')
  const [data, setData] = useState(hojeIso())
  const [observacao, setObservacao] = useState('')
  const { erro, ocupado, executar } = useExecucao()
  return (
    <form className="flex flex-col gap-4 border-l-8 border-faixa bg-superficie p-4" onSubmit={(e) => {
      e.preventDefault()
      const numero = Number(km.replace(/\D/g, ''))
      void executar(async () => {
        if (!numero) throw new Error('Informe o KM do painel.')
        if (data > hojeIso()) throw new Error('A data não pode ser depois de hoje.')
        if (!iniciar && v.kmInicial !== null && numero < v.kmInicial) {
          throw new Error(`O KM da chegada não pode ser menor que o da saída (${formatarDecimal(String(v.kmInicial), 0)}).`)
        }
        aoConcluir(await registrar(iniciar
          ? { tipo: 'INICIAR_VIAGEM', viagemId: v.id, km: numero, data }
          : { tipo: 'FINALIZAR_VIAGEM', viagemId: v.id, km: numero, data, observacao }))
      })
    }}>
      <h2 className="text-2xl font-semibold">{iniciar ? 'Começar a viagem' : 'Cheguei ao destino'}</h2>
      <div className="grid gap-4 sm:grid-cols-2">
        <CampoNumero rotulo={iniciar ? 'KM do painel agora' : 'KM do painel na chegada'} casas={0}
          value={km} onChange={(e) => setKm(e.target.value)} required
          placeholder={referenciaKm(iniciar ? kmBase : v.kmInicial)}
          ajuda={iniciar
            ? (kmBase != null ? 'Em cinza, o último KM registrado deste caminhão. Digite o que o painel mostra agora.' : undefined)
            : (v.kmInicial !== null ? `Na saída: ${formatarDecimal(String(v.kmInicial), 0)}` : undefined)} />
        <Campo rotulo={iniciar ? 'Data de saída' : 'Data de chegada'} type="date" value={data} max={hojeIso()}
          onChange={(e) => setData(e.target.value)} required />
      </div>
      {!iniciar && (
        <>
          <Texto rotulo="Observações da chegada" opcional maxLength={1000} value={observacao}
            onChange={(e) => setObservacao(e.target.value)}
            ajuda="Ex.: descarga atrasou, avaria na carga, problema no caminhão." />
          <LembreteDeFinalizacao despesas={despesas} quem="motorista" aoLancarDespesa={aoLancarDespesa} />
        </>
      )}
      {erro && <Aviso tipo="erro">{erro}</Aviso>}
      <Botao type="submit" variante="destaque" disabled={ocupado} className="sm:max-w-md">
        {iniciar ? 'Iniciar viagem' : 'Finalizar viagem'}
      </Botao>
    </form>
  )
}
