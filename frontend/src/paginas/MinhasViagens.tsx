import { useEffect, useState } from 'react'
import { Link } from 'react-router'
import { Placa } from '../componentes/Placa.tsx'
import { Aviso } from '../componentes/ui.tsx'
import { api } from '../servicos/api.ts'
import { formatarData } from '../servicos/formato.ts'
import { COR_STATUS, NOME_STATUS, type ViagemMotorista } from '../servicos/operacao.ts'

type Situacao = 'ATUAIS' | 'HISTORICO'

/** Lista do motorista: só as viagens dele, sem nenhum valor em dinheiro (o servidor nem envia). */
export default function MinhasViagens() {
  const [situacao, setSituacao] = useState<Situacao>('ATUAIS')
  const [lista, setLista] = useState<ViagemMotorista[] | null>(null)
  const [erro, setErro] = useState<string | null>(null)

  useEffect(() => {
    let atual = true
    api<ViagemMotorista[]>('GET', `/motorista/viagens?situacao=${situacao}`)
      .then((l) => { if (atual) { setLista(l); setErro(null) } })
      .catch((e: unknown) => { if (atual) setErro(e instanceof Error ? e.message : 'Não foi possível carregar.') })
    return () => { atual = false }
  }, [situacao])

  return (
    <>
      <h1 className="text-3xl font-bold">Minhas viagens</h1>
      <div role="group" aria-label="Quais viagens" className="flex gap-2">
        {([['ATUAIS', 'Atuais'], ['HISTORICO', 'Anteriores']] as const).map(([valor, rotulo]) => (
          <button key={valor} type="button" aria-pressed={situacao === valor} onClick={() => setSituacao(valor)}
            className={`min-h-12 rounded-full border-2 px-5 font-semibold ${
              situacao === valor ? 'border-asfalto bg-asfalto text-white' : 'border-linha bg-white'}`}>
            {rotulo}
          </button>
        ))}
      </div>
      {erro && <Aviso tipo="erro">{erro}</Aviso>}
      {lista === null && !erro && <p className="text-asfalto-suave">Carregando…</p>}
      {lista?.length === 0 && (
        <p className="text-asfalto-suave">
          {situacao === 'ATUAIS' ? 'Nenhuma viagem programada para você agora.' : 'Nenhuma viagem anterior.'}
        </p>
      )}
      <ul className="flex flex-col gap-3">
        {lista?.map((v) => (
          <li key={v.id}>
            <Link to={`/minhas-viagens/${v.id}`}
              className={`block border-l-8 bg-white px-4 py-4 ${v.status === 'EM_ANDAMENTO' ? 'border-faixa' : 'border-asfalto'}`}>
              <div className="flex flex-wrap items-start justify-between gap-2">
                <p className="text-xl font-semibold">{v.origem} → {v.destino}</p>
                <span className={`rounded px-2 py-1 text-sm font-semibold ${COR_STATUS[v.status]}`}>{NOME_STATUS[v.status]}</span>
              </div>
              <div className="mt-2 flex flex-wrap items-center gap-3 text-asfalto-suave">
                <Placa placa={v.caminhao.placa} />
                {v.carga && <span>{v.carga}</span>}
                {v.dataSaida && <span>Saída {formatarData(v.dataSaida)}</span>}
              </div>
            </Link>
          </li>
        ))}
      </ul>
    </>
  )
}
