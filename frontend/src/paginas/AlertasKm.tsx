import { useMemo, useState } from 'react'
import { Link } from 'react-router'
import { FormMotivo } from '../componentes/Lancamentos.tsx'
import { Placa } from '../componentes/Placa.tsx'
import { Avisos } from '../componentes/ui.tsx'
import { useEnviar, useFrota } from '../dados-locais/useFrota.ts'
import { viagensDoGestor } from '../dados-locais/visaoGestor.ts'
import { formatarDecimal } from '../servicos/formato.ts'
import { TEXTO_AVISO } from '../servicos/operacao.ts'

/**
 * KM informado diferente do último conhecido (K1–K4). O alerta nunca impediu o motorista de sair; aqui o gestor
 * decide: aceita (ex.: painel trocado) ou abre a viagem e corrige o KM. Desde a Fase 6 os alertas vêm das viagens
 * guardadas no aparelho, e aceitar funciona sem internet.
 */
export default function AlertasKm() {
  const frota = useFrota()
  const enviar = useEnviar()
  const [avisos, setAvisos] = useState<string[]>([])
  const alertas = useMemo(() => (frota ? viagensDoGestor(frota) : null)
    ?.flatMap((v) => v.alertas.map((a) => ({ ...a, viagem: v }))) ?? null, [frota])

  return (
    <>
      <h1 className="text-3xl font-bold">Alertas de KM</h1>
      <Avisos avisos={avisos} textos={TEXTO_AVISO} />
      {alertas === null && <p className="text-asfalto-suave">Carregando…</p>}
      {alertas?.length === 0 && <p className="text-asfalto-suave">Nenhum alerta aberto. Os KM informados batem.</p>}
      <ul className="flex flex-col gap-3">
        {alertas?.map((a) => (
          <li key={a.id} className="border-l-8 border-faixa bg-superficie px-4 py-4">
            <div className="flex flex-wrap items-center gap-3">
              <Placa placa={a.viagem.caminhao.placa} />
              <span className="text-lg font-semibold tabular-nums">
                Informado {formatarDecimal(String(a.kmInformado), 0)}
                {a.kmEsperado !== null && `, esperado ${formatarDecimal(String(a.kmEsperado), 0)}`}
              </span>
            </div>
            <p className="mt-1 text-asfalto-suave">
              {a.viagem.motorista.nome}, {a.viagem.origem} → {a.viagem.destino}
              {a.diferenca !== null && `. Diferença de ${formatarDecimal(String(Math.abs(a.diferenca)), 0)} km`}
            </p>
            <div className="mt-3 flex flex-wrap items-start gap-2">
              <Link to={`/viagens/${a.viagem.id}`}
                className="inline-flex min-h-12 items-center rounded-full border-2 border-linha bg-superficie px-5 font-semibold hover:border-placa">
                Abrir a viagem
              </Link>
              <FormMotivo titulo="Aceitar divergência" botao="Aceitar divergência" compacto campo="justificativa"
                ajuda="Ex.: painel do caminhão trocado. O KM não muda." aoConcluir={setAvisos}
                aoEnviar={(justificativa) => enviar({ tipo: 'ACEITAR_DIVERGENCIA_KM', viagemId: a.viagem.id,
                  registroId: a.id, justificativa })} />
            </div>
          </li>
        ))}
      </ul>
    </>
  )
}
