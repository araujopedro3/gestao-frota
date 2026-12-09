import { useEffect, useId, useRef, useState } from 'react'
import { NavLink, useLocation } from 'react-router'

export interface Item { para: string; rotulo: string; aviso?: number }

/**
 * Navegação das telas logadas (Fase 10, etapa 10.1).
 *
 * - {@code principais}: abas. Com muitas (gestor), no celular elas vão para dentro do menu, em vez de ficarem
 *   cortadas numa faixa que rola de lado; {@code recolherNoCelular} liga isso.
 * - {@code secundarios}: sempre dentro do menu sanduíche (Alertas de KM, Minha conta e, no futuro, outros).
 * - O menu fecha ao trocar de tela, com Esc e ao tocar fora; o foco volta ao botão.
 * - Um número pendente (decisões, recusas) escondido no menu aparece como contador no próprio botão.
 */
export function MenuPrincipal({ principais, secundarios, recolherNoCelular, aoSair }: {
  principais: Item[]
  secundarios: Item[]
  recolherNoCelular: boolean
  aoSair: () => void
}) {
  const { pathname } = useLocation()
  // Guarda a tela em que o menu foi aberto: trocar de tela fecha sozinho, sem efeito nem render extra.
  const [abertoEm, setAbertoEm] = useState<string | null>(null)
  const aberto = abertoEm === pathname
  const setAberto = (sim: boolean) => setAbertoEm(sim ? pathname : null)
  const idPainel = useId()
  const botao = useRef<HTMLButtonElement>(null)
  const raiz = useRef<HTMLDivElement>(null)

  useEffect(() => {
    if (!aberto) return
    const tecla = (e: KeyboardEvent) => {
      if (e.key === 'Escape') { setAbertoEm(null); botao.current?.focus() }
    }
    const fora = (e: PointerEvent) => {
      if (raiz.current && !raiz.current.contains(e.target as Node)) setAbertoEm(null)
    }
    document.addEventListener('keydown', tecla)
    document.addEventListener('pointerdown', fora)
    return () => { document.removeEventListener('keydown', tecla); document.removeEventListener('pointerdown', fora) }
  }, [aberto])

  const escondidos = [...(recolherNoCelular ? principais : []), ...secundarios]
  const avisos = escondidos.reduce((t, i) => t + (i.aviso ?? 0), 0)
  const rotulo = (i: Item) => (i.aviso ? `${i.rotulo} (${i.aviso})` : i.rotulo)

  return (
    <div ref={raiz} className="relative mx-auto flex max-w-3xl items-end gap-1 px-3">
      <nav aria-label="Principal" className={`min-w-0 flex-1 overflow-x-auto ${recolherNoCelular ? 'hidden md:block' : ''}`}>
        <ul className="flex gap-1">
          {principais.map((a) => (
            <li key={a.para}>
              <NavLink to={a.para} end={a.para === '/'}
                className={({ isActive }) => `inline-flex min-h-12 items-center whitespace-nowrap border-b-[6px] px-3 font-semibold ${
                  isActive ? 'border-faixa text-white' : 'border-transparent text-white/80 hover:text-white'}`}>
                {rotulo(a)}
              </NavLink>
            </li>
          ))}
        </ul>
      </nav>
      {recolherNoCelular && <div className="flex-1 md:hidden" />}
      <button ref={botao} type="button" aria-expanded={aberto} aria-controls={idPainel}
        onClick={() => setAberto(!aberto)}
        className="mb-1.5 inline-flex min-h-12 shrink-0 items-center gap-2 rounded px-3 font-semibold hover:bg-white/10">
        <svg aria-hidden="true" viewBox="0 0 24 24" className="size-6" fill="none" stroke="currentColor" strokeWidth="2.5">
          {aberto ? <path d="M6 6l12 12M18 6L6 18" /> : <path d="M4 7h16M4 12h16M4 17h16" />}
        </svg>
        Menu
        {avisos > 0 && !aberto && (
          <span className="rounded-full bg-faixa px-2 text-sm text-asfalto">
            {avisos}<span className="sr-only"> {avisos === 1 ? 'item precisa' : 'itens precisam'} de atenção</span>
          </span>
        )}
      </button>
      <div id={idPainel} hidden={!aberto}
        className="absolute right-3 top-full z-20 w-64 border-2 border-asfalto bg-white text-asfalto shadow-lg">
        <nav aria-label="Menu">
          <ul className="flex flex-col py-1">
            {recolherNoCelular && principais.map((a) => (
              <li key={a.para} className="md:hidden"><ItemDoMenu item={a} rotulo={rotulo(a)} /></li>
            ))}
            {recolherNoCelular && <li aria-hidden="true" className="my-1 border-t border-concreto md:hidden" />}
            {secundarios.map((a) => <li key={a.para}><ItemDoMenu item={a} rotulo={rotulo(a)} /></li>)}
            <li className="mt-1 border-t border-concreto">
              <button type="button" onClick={() => { setAberto(false); aoSair() }}
                className="flex min-h-12 w-full items-center px-4 text-left font-semibold text-sinal hover:bg-sinal-claro">
                Sair
              </button>
            </li>
          </ul>
        </nav>
      </div>
    </div>
  )
}

function ItemDoMenu({ item, rotulo }: { item: Item; rotulo: string }) {
  return (
    <NavLink to={item.para} end={item.para === '/'}
      className={({ isActive }) => `flex min-h-12 items-center border-l-[6px] px-3 font-semibold hover:bg-concreto ${
        isActive ? 'border-faixa bg-faixa-clara' : 'border-transparent'}`}>
      {rotulo}
    </NavLink>
  )
}
