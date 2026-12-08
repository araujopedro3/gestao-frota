import { useEffect, useId, useMemo, useState } from 'react'
import { sugerirCidades } from '../servicos/cidades.ts'

let municipios: Promise<string[]> | null = null

/** A lista do IBGE (5.571 nomes, ~100 KB) só é baixada quando um campo de cidade aparece pela primeira vez. */
function carregarMunicipios(): Promise<string[]> {
  municipios ??= import('../dados/municipios.json').then((m) => m.default as string[]).catch(() => {
    municipios = null
    return []
  })
  return municipios
}

/**
 * Campo de cidade com sugestões ("Rio Verde/GO"). As cidades que a frota já usou aparecem primeiro. O texto
 * continua livre: um distrito ou um nome fora da lista também é aceito.
 *
 * Acessibilidade: padrão "combobox" do WAI-ARIA. As setas percorrem as sugestões, Enter escolhe e Esc fecha.
 */
export function CampoCidade({ rotulo, value, onChange, daFrota = [], required, ajuda }: {
  rotulo: string; value: string; onChange: (e: { target: { value: string } }) => void
  daFrota?: string[]; required?: boolean; ajuda?: string
}) {
  const id = useId()
  const [lista, setLista] = useState<string[]>([])
  const [aberto, setAberto] = useState(false)
  const [ativo, setAtivo] = useState(-1)

  useEffect(() => {
    let atual = true
    void carregarMunicipios().then((l) => { if (atual) setLista(l) })
    return () => { atual = false }
  }, [])

  const sugestoes = useMemo(() => sugerirCidades(value, daFrota, lista), [value, daFrota, lista])
  const mostrar = aberto && sugestoes.length > 0 && !(sugestoes.length === 1 && sugestoes[0] === value)

  function escolher(cidade: string) {
    onChange({ target: { value: cidade } })
    setAberto(false)
    setAtivo(-1)
  }

  return (
    <div className="relative flex flex-col gap-1">
      <label htmlFor={id} className="font-semibold">{rotulo}</label>
      <input id={id} type="text" role="combobox" autoComplete="off" required={required} value={value}
        aria-autocomplete="list" aria-expanded={mostrar} aria-controls={`${id}-lista`}
        aria-activedescendant={mostrar && ativo >= 0 ? `${id}-op-${ativo}` : undefined}
        aria-describedby={ajuda ? `${id}-ajuda` : undefined}
        onChange={(e) => { onChange(e); setAberto(true); setAtivo(-1) }}
        onFocus={() => setAberto(true)}
        onBlur={() => setAberto(false)}
        onKeyDown={(e) => {
          if (e.key === 'ArrowDown') { e.preventDefault(); setAberto(true); setAtivo((a) => Math.min(a + 1, sugestoes.length - 1)) }
          else if (e.key === 'ArrowUp') { e.preventDefault(); setAtivo((a) => Math.max(a - 1, 0)) }
          else if (e.key === 'Enter' && mostrar && ativo >= 0) { e.preventDefault(); escolher(sugestoes[ativo]) }
          else if (e.key === 'Escape') setAberto(false)
        }}
        className="min-h-12 rounded-md border-2 border-linha bg-white px-3 text-lg placeholder:text-asfalto-suave/60 focus:border-asfalto" />
      {ajuda && <p id={`${id}-ajuda`} className="text-sm text-asfalto-suave">{ajuda}</p>}
      {mostrar && (
        <ul id={`${id}-lista`} role="listbox" aria-label={`Sugestões de ${rotulo.toLowerCase()}`}
          className="absolute inset-x-0 top-full z-20 mt-1 max-h-72 overflow-y-auto rounded-md border-2 border-asfalto bg-white shadow-lg">
          {sugestoes.map((c, i) => (
            <li key={c} id={`${id}-op-${i}`} role="option" aria-selected={i === ativo}
              // mousedown (e não click): escolhe antes de o campo perder o foco e a lista fechar.
              onMouseDown={(e) => { e.preventDefault(); escolher(c) }}
              className={`flex min-h-12 cursor-pointer items-center justify-between gap-2 px-3 text-lg ${i === ativo ? 'bg-faixa-clara' : ''}`}>
              <span>{c}</span>
              {daFrota.includes(c) && <span className="text-sm text-asfalto-suave">já usada</span>}
            </li>
          ))}
        </ul>
      )}
    </div>
  )
}
