import { useLayoutEffect, useRef, useState } from 'react'
import { formatarMoeda } from '../servicos/formato.ts'
import { escala, moedaCompacta, nomeDoMes } from '../servicos/painel.ts'

/*
 * Gráficos do painel, em SVG feito à mão (sem biblioteca). Regras da skill de visualização:
 * colunas finas (até 24 px) com 4 px arredondados só na ponta, 2 px de vão entre frete e despesas, grade em linha
 * fina e clara, legenda sempre presente e uma tabela equivalente para cada gráfico (o valor nunca fica só na cor
 * nem só no balão). Cores conferidas no validador da skill para daltonismo: verde de placa × laranja (ΔE 14,0 no
 * pior caso, protanopia); o laranja tem 2,88:1 sobre o branco, por isso os valores também aparecem escritos.
 */
// Cores do tema (10.5): verde para o que entra e vermelho para o que sai, como no Lavacar. Variáveis CSS: mudam com o tema.
export const COR_FRETE = 'var(--verde)'
export const COR_DESPESAS = 'var(--vermelho)'

/** Largura real do contêiner, para desenhar em pixels (texto com tamanho certo no celular e no computador). */
function useLargura<T extends HTMLElement>(): [React.RefObject<T | null>, number] {
  const ref = useRef<T>(null)
  const [largura, setLargura] = useState(0)
  useLayoutEffect(() => {
    const el = ref.current
    if (!el) return
    const medir = () => setLargura(el.clientWidth)
    medir()
    const obs = new ResizeObserver(medir)
    obs.observe(el)
    return () => obs.disconnect()
  }, [])
  return [ref, largura]
}

/** Retângulo com só os cantos de cima arredondados (a base fica reta, presa ao eixo). */
function coluna(x: number, y: number, w: number, h: number): string {
  const r = Math.min(4, w / 2, h)
  return `M${x},${y + h}V${y + r}Q${x},${y} ${x + r},${y}H${x + w - r}Q${x + w},${y} ${x + w},${y + r}V${y + h}Z`
}

function Legenda() {
  return (
    <ul className="flex flex-wrap gap-x-5 gap-y-1 text-sm text-asfalto-suave">
      <li className="flex items-center gap-2"><span aria-hidden className="size-3 rounded-sm" style={{ background: COR_FRETE }} />Frete</li>
      <li className="flex items-center gap-2"><span aria-hidden className="size-3 rounded-sm" style={{ background: COR_DESPESAS }} />Despesas</li>
    </ul>
  )
}

type Mes = { mes: string; frete: string; despesas: string; lucro: string }

const ALTURA = 200
const EIXO_X = 28
const ESQUERDA = 64

/** Frete e despesas por mês (colunas agrupadas, um só eixo em R$). O lucro aparece no balão e na tabela. */
export function ColunasMensais({ meses }: { meses: Mes[] }) {
  const [ref, largura] = useLargura<HTMLDivElement>()
  const [ativo, setAtivo] = useState<number | null>(null)
  const maior = Math.max(0, ...meses.flatMap((m) => [Number(m.frete), Number(m.despesas)]))
  const marcas = escala(maior)
  const topo = marcas[marcas.length - 1] || 1
  const plotW = Math.max(0, largura - ESQUERDA - 8)
  const faixa = meses.length ? plotW / meses.length : 0
  const barra = Math.max(1, Math.min(24, (faixa - 2) * 0.35))
  const y = (v: number) => ALTURA - (v / topo) * ALTURA
  // Rótulos do eixo X sem encavalar: um a cada `pulo` meses (~44 px por rótulo).
  const pulo = Math.max(1, Math.ceil(44 / Math.max(faixa, 1)))
  const m = ativo === null ? null : meses[ativo]

  return (
    <figure className="flex flex-col gap-3">
      <Legenda />
      <div ref={ref} className="relative" onPointerLeave={() => setAtivo(null)}>
        {largura > 0 && (
          <svg width={largura} height={ALTURA + EIXO_X + 8} role="img"
            aria-label="Frete e despesas por mês. Os valores estão na tabela abaixo do gráfico.">
            <g transform="translate(0,8)">
              {marcas.map((v) => (
                <g key={v}>
                  <line x1={ESQUERDA} x2={largura - 8} y1={y(v)} y2={y(v)} style={{ stroke: v === 0 ? 'var(--texto-2)' : 'var(--grade)' }} strokeWidth={1} />
                  <text x={ESQUERDA - 8} y={y(v)} dy="0.32em" textAnchor="end" fontSize={12} 
                    style={{ fill: 'var(--texto-2)', fontVariantNumeric: 'tabular-nums' }}>{moedaCompacta(v)}</text>
                </g>
              ))}
              {meses.map((mes, i) => {
                const cx = ESQUERDA + faixa * i + faixa / 2
                const f = Number(mes.frete)
                const d = Number(mes.despesas)
                return (
                  <g key={mes.mes} tabIndex={0} role="img" className="outline-none"
                    aria-label={`${nomeDoMes(mes.mes)}: frete ${formatarMoeda(mes.frete)}, despesas ${formatarMoeda(mes.despesas)}, lucro ${formatarMoeda(mes.lucro)}`}
                    onPointerEnter={() => setAtivo(i)} onFocus={() => setAtivo(i)} onBlur={() => setAtivo(null)}>
                    {/* área de toque: a faixa inteira do mês, não só a coluna */}
                    <rect x={ESQUERDA + faixa * i} y={0} width={faixa} height={ALTURA} style={{ fill: ativo === i ? 'var(--poco)' : 'transparent' }} />
                    {f > 0 && <path d={coluna(cx - barra - 1, y(f), barra, ALTURA - y(f))} style={{ fill: COR_FRETE }} />}
                    {d > 0 && <path d={coluna(cx + 1, y(d), barra, ALTURA - y(d))} style={{ fill: COR_DESPESAS }} />}
                    {i % pulo === 0 && (
                      <text x={cx} y={ALTURA + 18} textAnchor="middle" fontSize={12} style={{ fill: 'var(--texto-2)' }}>{nomeDoMes(mes.mes)}</text>
                    )}
                  </g>
                )
              })}
            </g>
          </svg>
        )}
        {m && ativo !== null && (
          <div role="status" className="pointer-events-none absolute top-0 z-10 min-w-44 whitespace-nowrap rounded-xl border border-linha bg-superficie px-3 py-2 text-sm shadow-md"
            // Ao lado da faixa do mês (nunca em cima das colunas que a pessoa está lendo).
            style={ESQUERDA + faixa * (ativo + 0.5) < largura / 2
              ? { left: ESQUERDA + faixa * (ativo + 1) + 4 }
              : { right: largura - (ESQUERDA + faixa * ativo) + 4 }}>
            <p className="font-semibold">{nomeDoMes(m.mes)}</p>
            <Linha cor={COR_FRETE} rotulo="Frete" valor={m.frete} />
            <Linha cor={COR_DESPESAS} rotulo="Despesas" valor={m.despesas} />
            <Linha rotulo="Lucro" valor={m.lucro} />
          </div>
        )}
      </div>
      <details className="print:hidden">
        <summary className="min-h-12 cursor-pointer content-center font-semibold underline underline-offset-4">Ver em tabela</summary>
        <TabelaMensal meses={meses} />
      </details>
    </figure>
  )
}

function Linha({ cor, rotulo, valor }: { cor?: string; rotulo: string; valor: string }) {
  return (
    <p className="flex items-center gap-2">
      <span aria-hidden className="h-0.5 w-3" style={{ background: cor ?? 'transparent' }} />
      <strong className="tabular-nums">{formatarMoeda(valor)}</strong>
      <span className="text-asfalto-suave">{rotulo}</span>
    </p>
  )
}

export function TabelaMensal({ meses }: { meses: Mes[] }) {
  return (
    <div className="overflow-x-auto">
      <table className="w-full text-left tabular-nums">
        <thead className="text-sm text-asfalto-suave">
          <tr><th className="py-2 pr-4 font-semibold">Mês</th><th className="py-2 pr-4 text-right font-semibold">Frete</th>
            <th className="py-2 pr-4 text-right font-semibold">Despesas</th><th className="py-2 text-right font-semibold">Lucro</th></tr>
        </thead>
        <tbody>
          {meses.map((m) => (
            <tr key={m.mes} className="border-t border-linha">
              <td className="py-2 pr-4">{nomeDoMes(m.mes)}</td>
              <td className="py-2 pr-4 text-right">{formatarMoeda(m.frete)}</td>
              <td className="py-2 pr-4 text-right">{formatarMoeda(m.despesas)}</td>
              <td className={`py-2 text-right ${m.lucro.startsWith('-') ? 'text-sinal' : ''}`}>{formatarMoeda(m.lucro)}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  )
}

/**
 * Barras horizontais ordenadas (maior primeiro), uma só cor, valor escrito na ponta. É o próprio quadro e a
 * própria tabela: cada linha tem nome, barra e valor.
 */
export function BarrasOrdenadas({ itens, cor }: { itens: { nome: string; valor: string }[]; cor: string }) {
  const maior = Math.max(0, ...itens.map((i) => Number(i.valor)))
  return (
    <ul className="flex flex-col gap-2">
      {itens.map((i) => (
        // No celular o nome fica em cima da barra; lado a lado, a barra sumiria em 300 px de largura.
        <li key={i.nome} className="grid gap-x-3 sm:grid-cols-[11rem_1fr] sm:items-center">
          <span className="sm:truncate">{i.nome}</span>
          <span className="flex items-center gap-2">
            <span aria-hidden className="h-4 rounded-r-[4px]"
              style={{ background: cor, width: maior > 0 ? `calc((100% - 7.5rem) * ${Number(i.valor) / maior})` : 0, minWidth: Number(i.valor) > 0 ? 2 : 0 }} />
            <span className="whitespace-nowrap font-semibold tabular-nums">{formatarMoeda(i.valor)}</span>
          </span>
        </li>
      ))}
    </ul>
  )
}
