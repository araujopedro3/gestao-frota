import { useContext, useEffect, useLayoutEffect, useState } from 'react'
import { Outlet, useLocation } from 'react-router'
import { AvisoDeBackup, AvisoDeEspaco } from '../componentes/AvisoDeBackup.tsx'
import { ConviteDeInstalacao } from '../componentes/Instalacao.tsx'
import { Marca } from '../componentes/Marca.tsx'
import { MenuPrincipal, type Item } from '../componentes/MenuPrincipal.tsx'
import { Botao } from '../componentes/ui.tsx'
import { ContextoSincronizacao, type EstadoSincronizacao } from '../dados-locais/contexto.ts'
import { ProvedorDeSincronizacao } from '../dados-locais/ProvedorDeSincronizacao.tsx'
import { api } from '../servicos/api.ts'
import { formatarDataHora } from '../servicos/formato.ts'
import { EVENTO_DECISAO } from './Decisoes.tsx'
import { useSessao } from '../sessao/contexto.ts'
import { aplicarTema, temaDoPapel } from '../servicos/tema.ts'

/** Estrutura das telas logadas: barra azul-marinho com a marca e a navegação do papel (tema por papel, 10.5). */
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
  const papel = usuario?.papel
  useLayoutEffect(() => { if (papel) aplicarTema(temaDoPapel(papel)) }, [papel])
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
  // Abas principais à vista; o resto no menu sanduíche (Fase 10, etapa 10.1). O gestor tem 6 abas: no celular
  // elas também vão para o menu, em vez de ficarem cortadas.
  const gestor = usuario?.papel === 'GESTOR'
  const principais: Item[] = gestor
    ? [{ para: '/painel', rotulo: 'Painel' }, { para: '/viagens', rotulo: 'Viagens' }, { para: '/caminhoes', rotulo: 'Caminhões' },
        { para: '/decisoes', rotulo: 'Decisões', aviso: decisoes },
        { para: '/usuarios', rotulo: 'Usuários' },
        ...(recusadas > 0 ? [{ para: '/pendencias', rotulo: 'Pendências', aviso: recusadas }] : [])]
    : [{ para: '/', rotulo: 'Minhas viagens' }, { para: '/pendencias', rotulo: 'Pendências', aviso: recusadas }]
  const secundarios: Item[] = [...(gestor ? [{ para: '/alertas-km', rotulo: 'Alertas de KM' }] : []),
    { para: '/conta', rotulo: 'Minha conta' }]

  function pedirSaida() {
    if ((sync?.estado.pendentes ?? 0) + (sync?.estado.anexosPendentes ?? 0) > 0) setConfirmandoSaida(true)
    else void sair()
  }

  return (
    <div className="min-h-dvh">
      {/* Barra do topo como a do Lavacar: marca com brilho turquesa, nome e subtítulo, navegação em pílula.
          Azul-marinho nos dois temas; no computador ela flutua, com cantos arredondados. */}
      <header className="bg-marinho text-white shadow-[0_10px_30px_rgba(2,6,22,0.35)] print:hidden lg:mx-auto lg:mt-4 lg:max-w-5xl lg:rounded-[1.75rem] lg:border lg:border-white/10">
        <div className="relative mx-auto flex max-w-5xl flex-wrap items-center gap-x-3 gap-y-3 px-4 py-3 lg:px-5">
          <div className="flex min-w-0 flex-1 items-center gap-3 md:flex-none">
            <Marca className="size-11" />
            <div className="min-w-0 leading-tight">
              <p className="font-titulo text-lg font-semibold">Gestão de Frota</p>
              <p className="text-sm text-white/65">{gestor ? 'Painel do gestor' : 'Área do motorista'}</p>
            </div>
          </div>
          <MenuPrincipal principais={principais} secundarios={secundarios} recolherNoCelular={gestor}
            aoSair={pedirSaida} />
        </div>
      </header>
      {sync && <div className="print:hidden"><Indicador estado={sync.estado} sincronizarAgora={sync.sincronizarAgora} /></div>}
      {usuario?.papel === 'GESTOR' && <><AvisoDeBackup /><AvisoDeEspaco /></>}
      <main className="mx-auto flex max-w-4xl flex-col gap-6 px-5 py-8 print:max-w-none print:px-0 print:py-0">
        {confirmandoSaida && (
          <div role="alertdialog" aria-labelledby="t-saida" className="flex flex-col gap-3 border-l-8 border-sinal bg-superficie p-5">
            <p id="t-saida" className="font-semibold">
              {(sync?.estado.pendentes ?? 0) > 0 && (sync?.estado.pendentes === 1 ? '1 registro ainda não foi enviado. '
                : `${sync?.estado.pendentes} registros ainda não foram enviados. `)}
              {(sync?.estado.anexosPendentes ?? 0) > 0 && (sync?.estado.anexosPendentes === 1 ? '1 anexo ainda não foi enviado.'
                : `${sync?.estado.anexosPendentes} anexos ainda não foram enviados.`)}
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
 * ao escritório. Só aparece quando há algo a saber: registro ou anexo esperando, anexo recusado, sem conexão, erro,
 * servidor acordando ou aparelho ainda não sincronizado. Com tudo enviado, some (a sincronização segue automática).
 */
export function Indicador({ estado: e, sincronizarAgora }: { estado: EstadoSincronizacao; sincronizarAgora: () => void }) {
  const frase = !e.online
    ? 'Sem conexão. Você pode continuar registrando normalmente.'
    : e.sincronizando
      ? (e.lento ? 'O servidor está acordando. Isso pode levar até um minuto.' : 'Enviando e atualizando…')
      : e.erro
        ? `A última tentativa falhou: ${e.erro}`
        : e.pendentes > 0 || e.anexosPendentes > 0 ? 'Há registros esperando envio.' : 'Tudo enviado.'
  const esperando = e.pendentes > 0 || e.anexosPendentes > 0 || e.anexosRecusados > 0 || !e.online || Boolean(e.erro)
    || e.pendenteAntiga
  if (!esperando && !(e.sincronizando && e.lento) && e.ultimaSincronizacao) return null
  return (
    <div role="status" aria-live="polite"
      className={`mx-auto lg:mt-3 lg:max-w-5xl lg:rounded-2xl lg:border-2 border-b-2 ${esperando ? 'border-placa/40 bg-azul-suave' : 'border-linha bg-concreto'}`}>
      <div className="mx-auto flex max-w-5xl flex-wrap items-center justify-between gap-x-4 gap-y-1 px-5 py-2">
        <div className="flex flex-col">
          <p className="font-semibold">{frase}</p>
          <p className="text-sm text-asfalto-suave">
            {e.pendentes > 0 && <>{e.pendentes === 1 ? '1 registro aguardando envio. ' : `${e.pendentes} registros aguardando envio. `}</>}
            {e.anexosPendentes > 0 && <>{e.anexosPendentes === 1 ? '1 anexo aguardando envio. ' : `${e.anexosPendentes} anexos aguardando envio. `}</>}
            {e.ultimaSincronizacao ? `Atualizado em ${formatarDataHora(e.ultimaSincronizacao)}.` : 'Ainda não sincronizado neste aparelho.'}
          </p>
          {e.anexosRecusados > 0 && (
            <p className="text-sm font-semibold text-sinal">
              {e.anexosRecusados === 1 ? '1 anexo não foi aceito pelo servidor.' : `${e.anexosRecusados} anexos não foram aceitos pelo servidor.`}
              {' '}Veja o motivo na viagem, embaixo do lançamento.
            </p>
          )}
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
