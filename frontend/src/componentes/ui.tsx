import type { ButtonHTMLAttributes, InputHTMLAttributes, ReactNode, SelectHTMLAttributes, TextareaHTMLAttributes } from 'react'
import { useId, useLayoutEffect, useRef } from 'react'
import { formatarDigitado, posicaoDepois, significativosAntes } from '../servicos/formato.ts'

/** Botões com 48 px de altura: dá para acertar com o dedo grosso, de luva, com o caminhão parado no acostamento. */
type Variante = 'principal' | 'secundario' | 'perigo'

const VARIANTES: Record<Variante, string> = {
  principal: 'bg-placa text-white hover:bg-placa-escura disabled:bg-asfalto-suave',
  secundario: 'bg-white text-asfalto border-2 border-asfalto hover:bg-concreto',
  perigo: 'bg-white text-sinal border-2 border-sinal hover:bg-sinal-claro',
}

export function Botao({ variante = 'principal', className = '', ...props }:
  ButtonHTMLAttributes<HTMLButtonElement> & { variante?: Variante }) {
  return (
    <button
      type="button"
      {...props}
      className={`min-h-12 rounded-md px-5 text-base font-semibold disabled:cursor-not-allowed ${VARIANTES[variante]} ${className}`}
    />
  )
}

/** {@code opcional}: escreve "Opcional" em cinza dentro do campo vazio (some quando a pessoa digita). */
export function Campo({ rotulo, erro, ajuda, opcional = false, placeholder, ...props }:
  InputHTMLAttributes<HTMLInputElement> & { rotulo: string; erro?: string; ajuda?: string; opcional?: boolean }) {
  const id = useId()
  const descricao = erro ? `${id}-erro` : ajuda ? `${id}-ajuda` : undefined
  return (
    <div className="flex flex-col gap-1">
      <label htmlFor={id} className="font-semibold">{rotulo}</label>
      <input
        id={id}
        {...props}
        placeholder={placeholder ?? (opcional ? 'Opcional' : undefined)}
        aria-invalid={erro ? true : undefined}
        aria-describedby={descricao}
        className={`min-h-12 rounded-md border-2 bg-white px-3 text-lg placeholder:text-asfalto-suave/60 ${erro ? 'border-sinal' : 'border-linha focus:border-asfalto'}`}
      />
      {erro && <p id={`${id}-erro`} className="text-sm text-sinal">{erro}</p>}
      {!erro && ajuda && <p id={`${id}-ajuda`} className="text-sm text-asfalto-suave">{ajuda}</p>}
    </div>
  )
}

/**
 * Campo de número no jeito brasileiro: põe os pontos de milhar e a vírgula ENQUANTO a pessoa digita
 * ("100050" vira "100.050"; "1250,4" vira "1.250,4"). Com {@code casas} > 0, o ponto digitado no lugar da
 * vírgula (teclados que só mostram ".") vira vírgula. O valor entregue é o texto formatado; quem converte para
 * a API é paraDecimalDaApi.
 */
export function CampoNumero({ casas, value, onChange, ...props }:
  Omit<InputHTMLAttributes<HTMLInputElement>, 'onChange' | 'value' | 'inputMode'> & {
    rotulo: string; erro?: string; ajuda?: string; opcional?: boolean; casas: number; value: string
    onChange: (e: { target: { value: string } }) => void
  }) {
  const cursor = useRef<{ el: HTMLInputElement; n: number } | null>(null)
  useLayoutEffect(() => {
    const c = cursor.current
    if (c && document.activeElement === c.el) {
      const p = posicaoDepois(c.el.value, c.n)
      c.el.setSelectionRange(p, p)
    }
    cursor.current = null
  }, [value])
  return (
    <Campo {...props} value={value} inputMode={casas > 0 ? 'decimal' : 'numeric'} autoComplete="off"
      onChange={(e) => {
        const el = e.target
        let bruto = el.value
        const pos = el.selectionStart ?? bruto.length
        if (casas > 0 && !bruto.includes(',') && bruto.length === value.length + 1 && bruto[pos - 1] === '.') {
          bruto = `${bruto.slice(0, pos - 1)},${bruto.slice(pos)}`
        }
        cursor.current = { el, n: significativosAntes(bruto, pos) }
        onChange({ target: { value: formatarDigitado(bruto, casas) } })
      }} />
  )
}

export function Selecao({ rotulo, children, ...props }:
  SelectHTMLAttributes<HTMLSelectElement> & { rotulo: string }) {
  const id = useId()
  return (
    <div className="flex flex-col gap-1">
      <label htmlFor={id} className="font-semibold">{rotulo}</label>
      <select id={id} {...props}
        className="min-h-12 rounded-md border-2 border-linha bg-white px-3 text-lg focus:border-asfalto">
        {children}
      </select>
    </div>
  )
}

export function Texto({ rotulo, ajuda, opcional = false, placeholder, ...props }:
  TextareaHTMLAttributes<HTMLTextAreaElement> & { rotulo: string; ajuda?: string; opcional?: boolean }) {
  const id = useId()
  return (
    <div className="flex flex-col gap-1">
      <label htmlFor={id} className="font-semibold">{rotulo}</label>
      <textarea id={id} rows={2} {...props} placeholder={placeholder ?? (opcional ? 'Opcional' : undefined)}
        aria-describedby={ajuda ? `${id}-ajuda` : undefined}
        className="rounded-md border-2 border-linha bg-white px-3 py-2 text-lg placeholder:text-asfalto-suave/60 focus:border-asfalto" />
      {ajuda && <p id={`${id}-ajuda`} className="text-sm text-asfalto-suave">{ajuda}</p>}
    </div>
  )
}

/** Lista dos avisos que vieram com a resposta de uma ação. */
export function Avisos({ avisos, textos }: { avisos: string[]; textos: Record<string, string> }) {
  if (avisos.length === 0) return null
  return (
    <Aviso tipo="atencao">
      <ul className="flex flex-col gap-1">{avisos.map((a) => <li key={a}>{textos[a] ?? a}</li>)}</ul>
    </Aviso>
  )
}

/** Par rótulo/valor das fichas. */
export function Dado({ rotulo, children }: { rotulo: string; children: ReactNode }) {
  return (
    <div>
      <dt className="text-sm text-asfalto-suave">{rotulo}</dt>
      <dd className="text-lg font-semibold tabular-nums">{children}</dd>
    </div>
  )
}

export function Aviso({ tipo, children }: { tipo: 'erro' | 'atencao' | 'sucesso'; children: ReactNode }) {
  const estilo = {
    erro: 'border-sinal bg-sinal-claro',
    atencao: 'border-faixa bg-faixa-clara',
    sucesso: 'border-placa bg-white',
  }[tipo]
  return (
    <div role={tipo === 'erro' ? 'alert' : 'status'} className={`border-l-8 px-4 py-3 ${estilo}`}>
      {children}
    </div>
  )
}

/**
 * Códigos de recuperação mostrados como placa de rodovia: verde, borda branca, letras grandes e espaçadas.
 * É o texto que mais precisa ser copiado sem erro, e só aparece uma vez.
 */
export function PlacaDeCodigos({ codigos }: { codigos: string[] }) {
  return (
    <div className="rounded-lg bg-placa p-1.5">
      <ul className="grid gap-x-6 gap-y-2 rounded-md border-[3px] border-white px-4 py-4 text-white sm:grid-cols-2">
        {codigos.map((c) => (
          <li key={c} className="text-xl font-semibold tracking-wider tabular-nums">{c}</li>
        ))}
      </ul>
    </div>
  )
}
