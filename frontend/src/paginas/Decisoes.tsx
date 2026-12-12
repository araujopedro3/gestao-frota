import { useEffect, useState, type ReactNode } from 'react'
import { Link } from 'react-router'
import { FormMotivo } from '../componentes/Lancamentos.tsx'
import { Aviso, Botao, Campo, CampoKm, CampoNumero, Texto } from '../componentes/ui.tsx'
import { useExecucao } from '../componentes/useExecucao.ts'
import { api } from '../servicos/api.ts'
import {
  NOME_CAMPO, NOME_OPERACAO, exibirValor, tipoDoCampo, valorParaApi, type Conflito, type PendenciaDaFrota,
} from '../servicos/decisoes.ts'
import { formatarDataHora, formatarMoeda } from '../servicos/formato.ts'
import { NOME_CATEGORIA, type Categoria } from '../servicos/operacao.ts'

/** Avisa a Casca para atualizar o número no menu depois de cada decisão. */
export const EVENTO_DECISAO = 'frota:decisao'

/**
 * O que espera uma decisão do gestor (SINCRONIZACAO.md §6.3 e §7): conflitos de edição offline e operações de
 * motoristas que o servidor recusou. Exige conexão: a decisão é tomada vendo o valor atual do servidor.
 */
export default function Decisoes() {
  const [conflitos, setConflitos] = useState<Conflito[] | null>(null)
  const [pendencias, setPendencias] = useState<PendenciaDaFrota[] | null>(null)
  const [erro, setErro] = useState<string | null>(null)
  const [versao, setVersao] = useState(0)

  useEffect(() => {
    let atual = true
    Promise.all([api<Conflito[]>('GET', '/gestor/conflitos'), api<PendenciaDaFrota[]>('GET', '/gestor/pendencias-da-frota')])
      .then(([c, p]) => { if (atual) { setConflitos(c); setPendencias(p); setErro(null) } })
      .catch((e: unknown) => { if (atual) setErro(e instanceof Error ? e.message : 'Não foi possível carregar.') })
    return () => { atual = false }
  }, [versao])

  const recarregar = () => {
    setVersao((x) => x + 1)
    window.dispatchEvent(new Event(EVENTO_DECISAO))
  }

  return (
    <>
      <h1 className="text-3xl font-bold">Decisões</h1>
      {erro && <Aviso tipo="erro">{erro}</Aviso>}
      {conflitos === null && !erro && <p className="text-asfalto-suave">Carregando…</p>}

      <section aria-labelledby="titulo-conflitos" className="flex flex-col gap-3">
        <h2 id="titulo-conflitos" className="text-2xl font-semibold">Conflitos</h2>
        <p className="text-asfalto-suave">
          Duas pessoas mudaram o mesmo dado sem conexão. Até você decidir, fica o valor atual.
        </p>
        {conflitos?.length === 0 && <p>Nenhum conflito para decidir.</p>}
        <ul className="flex flex-col gap-3">
          {conflitos?.map((c) => <CartaoConflito key={c.id} conflito={c} aoResolver={recarregar} />)}
        </ul>
      </section>

      <section aria-labelledby="titulo-pendencias" className="flex flex-col gap-3">
        <h2 id="titulo-pendencias" className="text-2xl font-semibold">Pendências da frota</h2>
        <p className="text-asfalto-suave">
          Registros feitos sem conexão que o servidor recusou. Nada é apagado: lance como despesa administrativa ou
          arquive com o motivo.
        </p>
        {pendencias?.length === 0 && <p>Nenhuma pendência da frota.</p>}
        <ul className="flex flex-col gap-3">
          {pendencias?.map((p) => <CartaoPendencia key={p.id} pendencia={p} aoTratar={recarregar} />)}
        </ul>
      </section>
    </>
  )
}

function CartaoConflito({ conflito: c, aoResolver }: { conflito: Conflito; aoResolver: () => void }) {
  const [escolha, setEscolha] = useState<'MANTER_SERVIDOR' | 'APLICAR_PROPOSTO' | 'VALOR_MANUAL' | null>(null)
  const [manual, setManual] = useState('')
  const [justificativa, setJustificativa] = useState('')
  const { erro, ocupado, executar } = useExecucao()
  const tipo = tipoDoCampo(c.campo)
  const campo = NOME_CAMPO[c.campo] ?? c.campo
  const categoria = c.contexto?.startsWith('Despesa: ') ? c.contexto.slice('Despesa: '.length) : null
  const mudouDepois = c.atual !== c.servidor

  function enviar() {
    void executar(async () => {
      let valor: string | null = null
      if (escolha === 'VALOR_MANUAL') {
        valor = valorParaApi(c.campo, manual)
        if (valor === null) throw new Error(`Valor inválido para ${campo.toLowerCase()}.`)
      }
      await api('POST', `/gestor/conflitos/${c.id}/resolver`,
        { resolucao: escolha, valor, atualVisto: c.atual, justificativa })
      aoResolver()
    })
  }

  return (
    <li className="border-l-8 border-faixa bg-superficie px-4 py-4">
      <p className="text-lg font-semibold">
        {campo}{categoria ? ` da despesa de ${NOME_CATEGORIA[categoria as Categoria] ?? categoria}` : ''}
      </p>
      <p className="text-asfalto-suave">
        <Link to={`/viagens/${c.viagemId}`} className="underline">{c.viagem}</Link>
      </p>
      <dl className="mt-3 grid gap-2 sm:grid-cols-3">
        <Versao titulo="Antes das duas mudanças" valor={exibirValor(c.campo, c.base)} />
        <Versao titulo="Fica agora" destaque valor={exibirValor(c.campo, c.atual)}
          nota={c.servidorAlteradoPor ? `${c.servidorAlteradoPor}${c.servidorAlteradoEm
            ? `, ${formatarDataHora(c.servidorAlteradoEm)}` : ''}` : undefined} />
        <Versao titulo="Proposta" valor={exibirValor(c.campo, c.proposto)}
          nota={`${c.propostoPor ?? '—'}, ${formatarDataHora(c.criadoEm)}`} />
      </dl>
      {mudouDepois && (
        <p className="mt-2 text-sm text-asfalto-suave">
          Quando o conflito surgiu, o valor era {exibirValor(c.campo, c.servidor)}. Ele mudou de novo depois.
        </p>
      )}

      <fieldset className="mt-4 flex flex-col gap-2">
        <legend className="mb-1 font-semibold">O que fica?</legend>
        <Opcao nome={`conflito-${c.id}`} marcada={escolha === 'MANTER_SERVIDOR'} aoMarcar={() => setEscolha('MANTER_SERVIDOR')}>
          Manter {exibirValor(c.campo, c.atual)}
        </Opcao>
        <Opcao nome={`conflito-${c.id}`} marcada={escolha === 'APLICAR_PROPOSTO'} aoMarcar={() => setEscolha('APLICAR_PROPOSTO')}>
          Usar a proposta: {exibirValor(c.campo, c.proposto)}
        </Opcao>
        <Opcao nome={`conflito-${c.id}`} marcada={escolha === 'VALOR_MANUAL'} aoMarcar={() => setEscolha('VALOR_MANUAL')}>
          Digitar outro valor
        </Opcao>
      </fieldset>

      {escolha && (
        <form className="mt-3 flex flex-col gap-3" onSubmit={(e) => { e.preventDefault(); enviar() }}>
          {escolha === 'VALOR_MANUAL' && (c.campo === 'kmInicial' || c.campo === 'kmFinal'
            ? <CampoKm rotulo={campo} value={manual} onChange={(e) => setManual(e.target.value)} required />
            : tipo.tipo === 'numero'
            ? <CampoNumero rotulo={tipo.moeda ? `${campo} (R$)` : campo} casas={tipo.casas} value={manual}
                onChange={(e) => setManual(e.target.value)} required />
            : tipo.tipo === 'data'
              ? <Campo rotulo={campo} type="date" value={manual} onChange={(e) => setManual(e.target.value)} required />
              : <Campo rotulo={campo} value={manual} onChange={(e) => setManual(e.target.value)} />)}
          <Texto rotulo="Justificativa" value={justificativa} required minLength={5}
            onChange={(e) => setJustificativa(e.target.value)}
            ajuda="Pelo menos 5 caracteres. Fica registrado na auditoria." />
          {erro && <Aviso tipo="erro">{erro}</Aviso>}
          <div className="flex flex-wrap gap-2">
            <Botao type="submit" disabled={ocupado}>Confirmar decisão</Botao>
            <Botao variante="secundario" onClick={() => setEscolha(null)}>Voltar</Botao>
          </div>
        </form>
      )}
    </li>
  )
}

function Versao({ titulo, valor, nota, destaque = false }: {
  titulo: string; valor: string; nota?: string; destaque?: boolean
}) {
  return (
    <div className={`px-3 py-2 ${destaque ? 'bg-faixa-clara outline-2 outline-faixa' : 'bg-concreto'}`}>
      <dt className="text-sm text-asfalto-suave">{titulo}</dt>
      <dd className="text-lg font-semibold tabular-nums">{valor}</dd>
      {nota && <dd className="text-sm text-asfalto-suave">{nota}</dd>}
    </div>
  )
}

function Opcao({ nome, marcada, aoMarcar, children }: {
  nome: string; marcada: boolean; aoMarcar: () => void; children: ReactNode
}) {
  return (
    <label className="flex min-h-12 cursor-pointer items-center gap-3 rounded-xl border-2 border-linha px-3">
      <input type="radio" name={nome} checked={marcada} onChange={aoMarcar} className="size-5" />
      <span>{children}</span>
    </label>
  )
}

function CartaoPendencia({ pendencia: p, aoTratar }: { pendencia: PendenciaDaFrota; aoTratar: () => void }) {
  const d = p.dados ?? {}
  const despesa = p.tipo === 'REGISTRAR_DESPESA'
  return (
    <li className="border-l-8 border-sinal bg-superficie px-4 py-4">
      <p className="text-lg font-semibold">
        {NOME_OPERACAO[p.tipo] ?? p.tipo}
        {despesa && typeof d.valor === 'string' && `: ${NOME_CATEGORIA[d.categoria as Categoria] ?? d.categoria}, ${formatarMoeda(d.valor)}`}
      </p>
      <p className="text-asfalto-suave">
        {p.motorista}
        {p.criadoEmDispositivo && `, registrado em ${formatarDataHora(p.criadoEmDispositivo)}`}
        {p.viagem && p.viagemId && <>. <Link to={`/viagens/${p.viagemId}`} className="underline">{p.viagem}</Link></>}
      </p>
      {despesa && typeof d.descricao === 'string' && d.descricao && <p>{d.descricao}</p>}
      <p className="mt-2">Recusada: {p.mensagem ?? p.codigo}</p>
      <div className="mt-3 flex flex-wrap items-start gap-2">
        {p.podeLancar && (
          <FormMotivo titulo="Lançar como despesa administrativa" botao="Lançar como administrativa" compacto
            campo="justificativa" ajuda="Ex.: despesa real, nota entregue no escritório."
            url={`/gestor/pendencias-da-frota/${p.id}/lancar-como-administrativa`} aoConcluir={aoTratar} />
        )}
        <FormMotivo titulo="Arquivar" botao="Arquivar" compacto campo="justificativa"
          ajuda="Ex.: viagem cancelada, o registro não vale." url={`/gestor/pendencias-da-frota/${p.id}/arquivar`}
          aoConcluir={aoTratar} />
      </div>
    </li>
  )
}
