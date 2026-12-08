import { useEffect, useState } from 'react'
import { Link } from 'react-router'
import { FormMotivo } from '../componentes/Lancamentos.tsx'
import { Placa } from '../componentes/Placa.tsx'
import { Aviso } from '../componentes/ui.tsx'
import { api } from '../servicos/api.ts'
import { formatarDataHora, formatarDecimal } from '../servicos/formato.ts'
import type { LeituraKm } from '../servicos/operacao.ts'

/**
 * KM informado diferente do último conhecido (K1–K4). O alerta nunca impediu o motorista de sair; aqui o gestor
 * decide: aceita (ex.: painel trocado) ou abre a viagem e corrige o KM.
 */
export default function AlertasKm() {
  const [lista, setLista] = useState<LeituraKm[] | null>(null)
  const [erro, setErro] = useState<string | null>(null)
  const [versao, setVersao] = useState(0)

  useEffect(() => {
    let atual = true
    api<LeituraKm[]>('GET', '/gestor/alertas-km')
      .then((l) => { if (atual) { setLista(l); setErro(null) } })
      .catch((e: unknown) => { if (atual) setErro(e instanceof Error ? e.message : 'Não foi possível carregar.') })
    return () => { atual = false }
  }, [versao])

  return (
    <>
      <h1 className="text-3xl font-bold">Alertas de KM</h1>
      {erro && <Aviso tipo="erro">{erro}</Aviso>}
      {lista === null && !erro && <p className="text-asfalto-suave">Carregando…</p>}
      {lista?.length === 0 && <p className="text-asfalto-suave">Nenhum alerta aberto. Os KM informados batem.</p>}
      <ul className="flex flex-col gap-3">
        {lista?.map((l) => (
          <li key={l.id} className="border-l-8 border-faixa bg-white px-4 py-4">
            <div className="flex flex-wrap items-center gap-3">
              <Placa placa={l.placa} />
              <span className="text-lg font-semibold tabular-nums">
                Informado {formatarDecimal(String(l.km), 0)}
                {l.kmEsperado !== null && `, esperado ${formatarDecimal(String(l.kmEsperado), 0)}`}
              </span>
            </div>
            <p className="mt-1 text-asfalto-suave">
              {l.registradoPor}, {formatarDataHora(l.registradoEm)}
              {l.diferenca !== null && `. Diferença de ${formatarDecimal(String(Math.abs(l.diferenca)), 0)} km`}
            </p>
            <div className="mt-3 flex flex-wrap items-start gap-2">
              {l.viagemId && (
                <Link to={`/viagens/${l.viagemId}`}
                  className="inline-flex min-h-12 items-center rounded-md border-2 border-asfalto bg-white px-5 font-semibold">
                  Abrir a viagem
                </Link>
              )}
              <FormMotivo titulo="Aceitar divergência" botao="Aceitar divergência" compacto campo="justificativa"
                ajuda="Ex.: painel do caminhão trocado. O KM não muda." url={`/gestor/registros-km/${l.id}/aceitar`}
                aoConcluir={() => setVersao((x) => x + 1)} />
            </div>
          </li>
        ))}
      </ul>
    </>
  )
}
