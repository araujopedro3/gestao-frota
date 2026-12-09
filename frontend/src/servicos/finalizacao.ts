/**
 * Lembrete antes de finalizar a viagem (Fase 10, etapa 10.1): o que já foi lançado, para a pessoa perceber o que
 * esqueceu enquanto ainda está com o recibo na mão. Regra pura, testada.
 */
import { formatarDecimal } from './formato.ts'
import type { Despesa } from './operacao.ts'

export interface Lembrete {
  /** Frase principal: quantas despesas e quantos abastecimentos. */
  resumo: string
  /** Avisos sobre o consumo (sem abastecimento, ou abastecimento sem litros). */
  alertas: string[]
}

type Lancamento = Pick<Despesa, 'categoria' | 'litros' | 'cancelada'>

const plural = (n: number, um: string, varios: string) => `${n} ${n === 1 ? um : varios}`

/** Litros em milésimos (inteiros), para somar sem erro de arredondamento. */
const milesimos = (l: string) => Math.round(Number(l) * 1000)

export function lembreteDeFinalizacao(despesas: Lancamento[], quem: 'motorista' | 'gestor'): Lembrete {
  const validas = despesas.filter((d) => !d.cancelada)
  const abastecimentos = validas.filter((d) => d.categoria === 'COMBUSTIVEL')
  const comLitros = abastecimentos.filter((d) => d.litros !== null && d.litros !== '')

  if (validas.length === 0) {
    return {
      resumo: 'Nenhuma despesa lançada nesta viagem. Teve abastecimento, pedágio ou alimentação? Lance antes de finalizar.',
      alertas: ['Sem abastecimento lançado, o consumo da viagem não pode ser calculado.'],
    }
  }
  // Desde a 10.4 (D-051) o motorista vê todas as despesas da viagem, inclusive as do gestor.
  const sujeito = quem === 'motorista' ? 'A viagem tem' : validas.length === 1 ? 'Foi lançada' : 'Foram lançadas'
  let resumo = `${sujeito} ${plural(validas.length, 'despesa', 'despesas')}`
  if (abastecimentos.length > 0) {
    const total = comLitros.reduce((t, d) => t + milesimos(d.litros!), 0)
    // Até 1 casa, como na lista de despesas: 310,5 L precisa bater com o cupom do posto (não virar 311 L).
    const litros = comLitros.length ? ` (${formatarDecimal(String(total / 1000), 1).replace(/,0$/, '')} L)` : ''
    resumo += abastecimentos.length === validas.length
      ? `, ${validas.length === 1 ? 'de abastecimento' : 'todas de abastecimento'}${litros}`
      : `, ${abastecimentos.length === 1 ? '1 delas abastecimento' : `${abastecimentos.length} delas abastecimentos`}${litros}`
  }
  resumo += '. Faltou alguma?'

  const alertas: string[] = []
  if (abastecimentos.length === 0) {
    alertas.push('Nenhum abastecimento lançado: sem os litros, o consumo da viagem não pode ser calculado.')
  } else if (comLitros.length < abastecimentos.length) {
    const sem = abastecimentos.length - comLitros.length
    alertas.push(`${plural(sem, 'abastecimento está', 'abastecimentos estão')} sem os litros: o consumo não será calculado.`)
  }
  return { resumo, alertas }
}
