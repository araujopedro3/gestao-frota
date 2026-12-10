import { useState } from 'react'
import { Link } from 'react-router'
import { SeloPendente } from '../componentes/Lancamentos.tsx'
import { Placa } from '../componentes/Placa.tsx'
import { Campo } from '../componentes/ui.tsx'
import { buscarViagens } from '../dados-locais/busca.ts'
import { useLocal, useSincronizacao } from '../dados-locais/contexto.ts'
import { ehAtual, ordenarViagens, viagemComFila } from '../dados-locais/visao.ts'
import { formatarData } from '../servicos/formato.ts'
import { COR_STATUS, NOME_STATUS } from '../servicos/operacao.ts'

type Situacao = 'ATUAIS' | 'HISTORICO'

/**
 * Lista do motorista, lida do aparelho: abre na hora, com ou sem internet. Só as viagens dele e sem nenhum
 * valor em dinheiro (o servidor nem envia).
 */
export default function MinhasViagens() {
  const { banco, estado } = useSincronizacao()
  const [situacao, setSituacao] = useState<Situacao>('ATUAIS')
  const [busca, setBusca] = useState('')
  const lista = useLocal(async () => {
    const [viagens, fila] = await Promise.all([banco.viagens.toArray(), banco.fila.orderBy('ordem').toArray()])
    return ordenarViagens(viagens.map((v) => viagemComFila(v, fila))
      .filter((v) => (situacao === 'ATUAIS') === ehAtual(v)))
  }, [banco, situacao])
  const nuncaSincronizou = estado.ultimaSincronizacao === null
  const encontradas = lista && buscarViagens(lista, busca)
  const buscando = busca.trim() !== ''

  return (
    <>
      <h1 className="text-3xl font-bold">Minhas viagens</h1>
      <div role="group" aria-label="Quais viagens" className="flex gap-2">
        {([['ATUAIS', 'Atuais'], ['HISTORICO', 'Anteriores']] as const).map(([valor, rotulo]) => (
          <button key={valor} type="button" aria-pressed={situacao === valor} onClick={() => setSituacao(valor)}
            className={`min-h-12 rounded-full border-2 px-5 font-semibold ${
              situacao === valor ? 'border-asfalto bg-asfalto text-fundo' : 'border-linha bg-superficie'}`}>
            {rotulo}
          </button>
        ))}
      </div>
      {lista && lista.length > 0 && (
        <Campo rotulo="Buscar viagem" type="search" value={busca} onChange={(e) => setBusca(e.target.value)}
          placeholder="Cidade, cliente, carga, placa ou data" autoComplete="off" />
      )}
      {buscando && encontradas?.length === 0 && lista && lista.length > 0 && (
        <p className="text-asfalto-suave">Nenhuma viagem encontrada para "{busca.trim()}".</p>
      )}
      {(lista === undefined || (lista.length === 0 && nuncaSincronizou && estado.sincronizando)) && (
        <p className="text-asfalto-suave">Carregando…</p>
      )}
      {lista?.length === 0 && nuncaSincronizou && !estado.sincronizando && (
        <p className="text-asfalto-suave">
          Suas viagens ainda não foram baixadas para este aparelho. Conecte-se à internet uma vez para baixá-las.
        </p>
      )}
      {lista?.length === 0 && !nuncaSincronizou && (
        <p className="text-asfalto-suave">
          {situacao === 'ATUAIS' ? 'Nenhuma viagem programada para você agora.' : 'Nenhuma viagem anterior.'}
        </p>
      )}
      <ul className="flex flex-col gap-3">
        {encontradas?.map((v) => (
          <li key={v.id}>
            <Link to={`/minhas-viagens/${v.id}`}
              className={`block border-l-8 bg-superficie px-4 py-4 ${v.status === 'EM_ANDAMENTO' ? 'border-faixa' : 'border-placa'}`}>
              <div className="flex flex-wrap items-start justify-between gap-2">
                <p className="text-xl font-semibold">{v.origem} → {v.destino}</p>
                <span className={`rounded-full px-3 py-1 text-sm font-semibold ${COR_STATUS[v.status]}`}>{NOME_STATUS[v.status]}</span>
              </div>
              <div className="mt-2 flex flex-wrap items-center gap-3 text-asfalto-suave">
                <Placa placa={v.caminhao.placa} />
                {v.carga && <span>{v.carga}</span>}
                {v.dataSaida && <span>Saída {formatarData(v.dataSaida)}</span>}
                {v.pendente && <SeloPendente />}
              </div>
            </Link>
          </li>
        ))}
      </ul>
    </>
  )
}
