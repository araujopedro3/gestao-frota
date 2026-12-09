import { useContext, useEffect, useState } from 'react'
import { NavLink, Outlet, useLocation } from 'react-router'
import { AvisoDeBackup, AvisoDeEspaco } from '../componentes/AvisoDeBackup.tsx'
import { ConviteDeInstalacao } from '../componentes/Instalacao.tsx'
import { Botao } from '../componentes/ui.tsx'
import { ContextoSincronizacao, type EstadoSincronizacao } from '../dados-locais/contexto.ts'
import { ProvedorDeSincronizacao } from '../dados-locais/ProvedorDeSincronizacao.tsx'
import { api } from '../servicos/api.ts'
import { formatarDataHora } from '../servicos/formato.ts'
import { EVENTO_DECISAO } from './Decisoes.tsx'
import { useSessao } from '../sessao/contexto.ts'

/** Estrutura das telas logadas: barra verde com o nome e a navegação do papel. */
export default function Casca() {
  const { usuario } = useSessao()
  // Motorista e gestor trabalham a partir do aparelho (offline). Usuários, Decisões e auditoria seguem online.
  if (!usuario) return <Moldura />
  return (
    <ProvedorDeSincronizacao usuario={usuario}>
      <Moldura />
    </ProvedorDeSincronizacao>
  )
}

function Moldura() {
  const { usuario, sair } = useSessao()
  const sync = useContext(ContextoSincronizacao)
  const [confirmandoSaida, setConfirmandoSaida] = useState(false)
  const recusadas = sync?.estado.recusadas ?? 0
  const decisoes = useDecisoesAbertas(usuario?.papel === 'GESTOR')
  // Decisões e Usuários são telas online: depois de uma ação nelas, o aparelho baixa o resultado na hora.
  const sincronizarAgora = sync?.sincronizarAgora
  useEffect(() => {
    if (!sincronizarAgora) return
    const aoDecidir = () => sincronizarAgora()
    window.addEventListener(EVENTO_DECISAO, aoDecidir)
    return () => window.removeEventListener(EVENTO_DECISAO, aoDecidir)
  }, [sincronizarAgora])
  const abas = usuario?.papel === 'GESTOR'
    ? [{ para: '/painel', rotulo: 'Painel' }, { para: '/viagens', rotulo: 'Viagens' }, { para: '/caminhoes', rotulo: 'Caminhões' },
        { para: '/alertas-km', rotulo: 'Alertas de KM' },
        { para: '/decisoes', rotulo: decisoes > 0 ? `Decisões (${decisoes})` : 'Decisões' },
        { para: '/usuarios', rotulo: 'Usuários' },
        ...(recusadas > 0 ? [{ para: '/pendencias', rotulo: `Pendências (${recusadas})` }] : []),
        { para: '/conta', rotulo: 'Minha conta' }]
    : [{ para: '/', rotulo: 'Minhas viagens' },
        { para: '/pendencias', rotulo: recusadas > 0 ? `Pendências (${recusadas})` : 'Pendências' },
        { para: '/conta', rotulo: 'Minha conta' }]

  function pedirSaida() {
    if ((sync?.estado.pendentes ?? 0) > 0) setConfirmandoSaida(true)
    else void sair()
  }

  return (
    <div className="min-h-dvh">
      <header className="bg-placa text-white print:hidden">
        <div className="mx-auto flex max-w-3xl items-center justify-between gap-4 px-5 pt-4">
          <p className="text-lg font-semibold">Gestão de Frota</p>
          <button type="button" onClick={pedirSaida}
            className="min-h-12 px-2 font-semibold underline underline-offset-4">
            Sair
          </button>
        </div>
        <nav aria-label="Principal" className="mx-auto max-w-3xl overflow-x-auto px-3">
          <ul className="flex gap-1">
            {abas.map((a) => (
              <li key={a.para}>
                <NavLink to={a.para} end={a.para === '/'}
                  className={({ isActive }) => `inline-flex min-h-12 items-center whitespace-nowrap border-b-[6px] px-3 font-semibold ${
                    isActive ? 'border-faixa text-white' : 'border-transparent text-white/80 hover:text-white'}`}>
                  {a.rotulo}
                </NavLink>
              </li>
            ))}
          </ul>
        </nav>
      </header>
      {sync && <div className="print:hidden"><Indicador estado={sync.estado} sincronizarAgora={sync.sincronizarAgora} /></div>}
      {usuario?.papel === 'GESTOR' && <><AvisoDeBackup /><AvisoDeEspaco /></>}
      <main className="mx-auto flex max-w-3xl flex-col gap-6 px-5 py-8 print:max-w-none print:px-0 print:py-0">
        {confirmandoSaida && (
          <div role="alertdialog" aria-labelledby="t-saida" className="flex flex-col gap-3 border-l-8 border-sinal bg-white p-4">
            <p id="t-saida" className="font-semibold">
              {sync?.estado.pendentes === 1 ? '1 registro ainda não foi enviado.' : `${sync?.estado.pendentes} registros ainda não foram enviados.`}
            </p>
            <p className="max-w-prose">
              Eles continuam guardados neste aparelho e serão enviados quando você entrar de novo. Sem entrar, ficam
              parados aqui.
            </p>
            <div className="flex flex-wrap gap-2">
              <Botao variante="perigo" onClick={() => void sair()}>Sair mesmo assim</Botao>
              <Botao variante="secundario" onClick={() => setConfirmandoSaida(false)}>Continuar conectado</Botao>
            </div>
          </div>
        )}
        <ConviteDeInstalacao />
        <Outlet />
      </main>
    </div>
  )
}

/**
 * Faixa de situação logo abaixo da barra: o motorista precisa saber, de relance, se o que registrou já chegou
 * ao escritório. Amarela quando há algo esperando; cinza quando está tudo enviado.
 */
function Indicador({ estado: e, sincronizarAgora }: { estado: EstadoSincronizacao; sincronizarAgora: () => void }) {
  const frase = !e.online
    ? 'Sem conexão. Você pode continuar registrando normalmente.'
    : e.sincronizando
      ? (e.lento ? 'O servidor está acordando. Isso pode levar até um minuto.' : 'Enviando e atualizando…')
      : e.erro
        ? `A última tentativa falhou: ${e.erro}`
        : e.pendentes > 0 ? 'Há registros esperando envio.' : 'Tudo enviado.'
  const esperando = e.pendentes > 0 || !e.online || Boolean(e.erro)
  return (
    <div role="status" aria-live="polite"
      className={`border-b-2 ${esperando ? 'border-faixa bg-faixa-clara' : 'border-linha bg-concreto'}`}>
      <div className="mx-auto flex max-w-3xl flex-wrap items-center justify-between gap-x-4 gap-y-1 px-5 py-2">
        <div className="flex flex-col">
          <p className="font-semibold">{frase}</p>
          <p className="text-sm text-asfalto-suave">
            {e.pendentes > 0 && <>{e.pendentes === 1 ? '1 registro aguardando envio. ' : `${e.pendentes} registros aguardando envio. `}</>}
            {e.ultimaSincronizacao ? `Atualizado em ${formatarDataHora(e.ultimaSincronizacao)}.` : 'Ainda não sincronizado neste aparelho.'}
          </p>
          {e.pendenteAntiga && (
            <p className="text-sm font-semibold text-sinal">
              Há registros esperando há mais de um dia. Conecte-se à internet para enviá-los.
            </p>
          )}
        </div>
        {!e.sincronizando && (
          <button type="button" onClick={sincronizarAgora}
            className="min-h-12 px-2 font-semibold underline underline-offset-4">
            Sincronizar agora
          </button>
        )}
      </div>
    </div>
  )
}

/**
 * Quantos conflitos e pendências da frota esperam o gestor. Atualiza ao trocar de tela, ao tomar uma decisão e a
 * cada 2 minutos. Sem conexão, mantém o último número.
 */
function useDecisoesAbertas(gestor: boolean): number {
  const [total, setTotal] = useState(0)
  const { pathname } = useLocation()
  const [pedido, setPedido] = useState(0)
  useEffect(() => {
    if (!gestor) return
    const pedir = () => setPedido((x) => x + 1)
    window.addEventListener(EVENTO_DECISAO, pedir)
    const relogio = window.setInterval(pedir, 120_000)
    return () => { window.removeEventListener(EVENTO_DECISAO, pedir); window.clearInterval(relogio) }
  }, [gestor])
  useEffect(() => {
    if (!gestor) return
    let atual = true
    api<{ conflitos: number; pendencias: number }>('GET', '/gestor/atencao')
      .then((c) => { if (atual) setTotal(c.conflitos + c.pendencias) })
      .catch(() => { /* sem conexão: fica o último número */ })
    return () => { atual = false }
  }, [gestor, pathname, pedido])
  return total
}
