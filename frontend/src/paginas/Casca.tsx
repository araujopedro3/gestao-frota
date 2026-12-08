import { NavLink, Outlet } from 'react-router'
import { useSessao } from '../sessao/contexto.ts'

/** Estrutura das telas logadas: barra verde com o nome e a navegação do papel. */
export default function Casca() {
  const { usuario, sair } = useSessao()
  const abas = usuario?.papel === 'GESTOR'
    ? [{ para: '/', rotulo: 'Início' }, { para: '/usuarios', rotulo: 'Usuários' }, { para: '/conta', rotulo: 'Minha conta' }]
    : [{ para: '/', rotulo: 'Início' }, { para: '/conta', rotulo: 'Minha conta' }]

  return (
    <div className="min-h-dvh">
      <header className="bg-placa text-white">
        <div className="mx-auto flex max-w-3xl items-center justify-between gap-4 px-5 pt-4">
          <p className="text-lg font-semibold">Gestão de Frota</p>
          <button type="button" onClick={() => void sair()}
            className="min-h-12 px-2 font-semibold underline underline-offset-4">
            Sair
          </button>
        </div>
        <nav aria-label="Principal" className="mx-auto max-w-3xl overflow-x-auto px-3">
          <ul className="flex gap-1">
            {abas.map((a) => (
              <li key={a.para}>
                <NavLink to={a.para} end
                  className={({ isActive }) => `inline-flex min-h-12 items-center border-b-[6px] px-3 font-semibold ${
                    isActive ? 'border-faixa text-white' : 'border-transparent text-white/80 hover:text-white'}`}>
                  {a.rotulo}
                </NavLink>
              </li>
            ))}
          </ul>
        </nav>
      </header>
      <main className="mx-auto flex max-w-3xl flex-col gap-6 px-5 py-8">
        <Outlet />
      </main>
    </div>
  )
}
