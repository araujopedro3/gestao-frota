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
    // "contents": a navegação e o botão viram filhos diretos da barra do topo. No celular o botão fica na linha da
    // marca e a pílula ocupa a linha de baixo inteira; do tablet para cima, tudo numa linha só.
    <div ref={raiz} className="contents">
      {/* Pílula de vidro com a tela atual em branco, como a navegação do Lavacar. */}
      <nav aria-label="Principal" className={`order-last w-full min-w-0 md:order-none md:ml-auto md:w-auto ${recolherNoCelular ? 'hidden md:block' : ''}`}>
        <ul className="flex gap-1 rounded-full border border-white/10 bg-white/[0.06] p-1 md:w-max">
          {principais.map((a) => (
            <li key={a.para} className="flex-1 md:flex-none">
              <NavLink to={a.para} end={a.para === '/'}
                className={({ isActive }) => `flex min-h-11 items-center justify-center whitespace-nowrap rounded-full px-3 font-semibold transition md:px-4 ${
                  isActive ? 'bg-white text-[#0a0f1d] shadow-sm' : 'text-white/75 hover:bg-white/10 hover:text-white'}`}>
                {rotulo(a)}
              </NavLink>
            </li>
          ))}
        </ul>
      </nav>
      <button ref={botao} type="button" aria-expanded={aberto} aria-controls={idPainel}
        onClick={() => setAberto(!aberto)}
        className="ml-auto inline-flex min-h-12 shrink-0 items-center gap-2 rounded-full border border-white/15 bg-white/[0.06] px-4 font-semibold hover:bg-white/[0.12] md:ml-0">
        <svg aria-hidden="true" viewBox="0 0 24 24" className="size-6" fill="none" stroke="currentColor" strokeWidth="2.5">
          {aberto ? <path d="M6 6l12 12M18 6L6 18" /> : <path d="M4 7h16M4 12h16M4 17h16" />}
        </svg>
        Menu
        {avisos > 0 && !aberto && (
          <span className="rounded-full bg-faixa px-2 text-sm text-tinta">
            {avisos}<span className="sr-only"> {avisos === 1 ? 'item precisa' : 'itens precisam'} de atenção</span>
          </span>
        )}
      </button>
      <div id={idPainel} hidden={!aberto}
        className="absolute right-4 top-full z-20 mt-1 w-64 lg:right-5 overflow-hidden rounded-2xl border border-linha bg-superficie text-asfalto shadow-[0_18px_40px_rgba(2,6,22,0.45)]">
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
        isActive ? 'border-placa bg-azul-suave' : 'border-transparent'}`}>
      {rotulo}
    </NavLink>
  )
}
