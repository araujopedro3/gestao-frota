import { lembreteDeFinalizacao } from '../servicos/finalizacao.ts'
import type { Despesa } from '../servicos/operacao.ts'
import { Botao } from './ui.tsx'

/** Caixa "o que já foi lançado" no formulário de finalização (Fase 10, etapa 10.1). */
export function LembreteDeFinalizacao({ despesas, quem, aoLancarDespesa }: {
  despesas: Pick<Despesa, 'categoria' | 'litros' | 'cancelada'>[]
  quem: 'motorista' | 'gestor'
  /** Sem esta função, a caixa só informa (o gestor lança pela seção Despesas). */
  aoLancarDespesa?: () => void
}) {
  const l = lembreteDeFinalizacao(despesas, quem)
  return (
    <div role="note" aria-label="Antes de finalizar" className="flex flex-col gap-2 bg-faixa-clara p-3">
      <p className="font-semibold">{l.resumo}</p>
      {l.alertas.map((a) => <p key={a} className="text-sm">{a}</p>)}
      {aoLancarDespesa && (
        <Botao type="button" variante="secundario" className="self-start" onClick={aoLancarDespesa}>
          Lançar o que faltou
        </Botao>
      )}
    </div>
  )
}
