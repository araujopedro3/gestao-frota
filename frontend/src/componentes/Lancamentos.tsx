import { useState, type FormEvent, type ReactNode } from 'react'
import { api } from '../servicos/api.ts'
import { formatarData, formatarDecimal, formatarDigitado, formatarMoeda } from '../servicos/formato.ts'
import { NOME_CATEGORIA, hojeIso, paraDecimalDaApi, type Categoria, type Despesa } from '../servicos/operacao.ts'
import { Aviso, Botao, Campo, CampoNumero, Selecao, Texto } from './ui.tsx'
import { useExecucao } from './useExecucao.ts'

/** Peças de lançamento (despesas, motivos) usadas tanto na ficha do gestor quanto na tela do motorista. */
export type Concluir = (avisos?: string[]) => void

/** Quem pode responder por uma multa (Fase 10): os usuários cadastrados, inclusive os desativados. */
export interface Pessoa { id: string; nome: string; ativo: boolean }

function OpcoesDePessoas({ pessoas }: { pessoas: Pessoa[] }) {
  const ordem = [...pessoas].sort((a, b) => Number(b.ativo) - Number(a.ativo) || a.nome.localeCompare(b.nome, 'pt-BR'))
  return (
    <>
      <option value="">A definir</option>
      {ordem.map((p) => <option key={p.id} value={p.id}>{p.ativo ? p.nome : `${p.nome} (desativado)`}</option>)}
    </>
  )
}

/** Gestor: define ou troca quem responde pela multa. Em viagem encerrada, pede justificativa (DS8). */
function FormResponsavel({ atual, pessoas, pedirJustificativa, aoDefinir, aoConcluir }: {
  atual: string | null; pessoas: Pessoa[]; pedirJustificativa: boolean
  aoDefinir: (responsavelId: string | null, justificativa: string | null) => Promise<string[]>
  aoConcluir: (avisos: string[]) => void
}) {
  const [aberto, setAberto] = useState(false)
  const [escolhido, setEscolhido] = useState(atual ?? '')
  const [justificativa, setJustificativa] = useState('')
  const { erro, ocupado, executar } = useExecucao()
  if (!aberto) {
    return (
      <Botao variante="secundario" onClick={() => setAberto(true)}>
        {atual ? 'Trocar responsável' : 'Definir responsável'}
      </Botao>
    )
  }
  return (
    <form className="mt-2 flex flex-col gap-3" onSubmit={(e) => {
      e.preventDefault()
      void executar(async () => {
        aoConcluir(await aoDefinir(escolhido || null, pedirJustificativa ? justificativa : null))
        setAberto(false)
      })
    }}>
      <Selecao rotulo="Responsável pela multa" value={escolhido} onChange={(e) => setEscolhido(e.target.value)}>
        <OpcoesDePessoas pessoas={pessoas} />
      </Selecao>
      {pedirJustificativa && (
        <Texto rotulo="Justificativa" value={justificativa} required minLength={5}
          onChange={(e) => setJustificativa(e.target.value)} ajuda="A viagem já foi encerrada. Fica registrado." />
      )}
      {erro && <Aviso tipo="erro">{erro}</Aviso>}
      <div className="flex flex-wrap gap-2">
        <Botao type="submit" disabled={ocupado || escolhido === (atual ?? '')}>Salvar responsável</Botao>
        <Botao variante="secundario" onClick={() => setAberto(false)}>Voltar</Botao>
      </div>
    </form>
  )
}

/** Formulário curto com um único texto obrigatório (motivo ou justificativa) que faz um POST. */
export function FormMotivo({ titulo, ajuda, botao, url, aoEnviar, campo = 'motivo', perigo = false, compacto = false,
  aoConcluir, aoFechar }: {
  titulo: string; ajuda?: string; botao: string; campo?: string; perigo?: boolean; compacto?: boolean
  aoConcluir: (avisos: string[]) => void; aoFechar?: () => void
  /** aoEnviar: ação local (fila); pode devolver avisos (ex.: "guardado no aparelho"). */
} & ({ url: string; aoEnviar?: never } | { url?: never; aoEnviar: (texto: string) => Promise<void | string[]> })) {
  const [aberto, setAberto] = useState(!compacto)
  const [texto, setTexto] = useState('')
  const { erro, ocupado, executar } = useExecucao()
  if (!aberto) {
    return <Botao variante={perigo ? 'perigo' : 'secundario'} onClick={() => setAberto(true)}>{botao}</Botao>
  }
  return (
    <form className={`flex flex-col gap-3 ${compacto ? 'mt-2' : 'bg-superficie p-4'}`}
      onSubmit={(e) => {
        e.preventDefault()
        void executar(async () => {
          let avisos: string[] = []
          if (aoEnviar) avisos = (await aoEnviar(texto)) ?? []
          else await api('POST', url!, { [campo]: texto })
          aoConcluir(avisos)
        })
      }}>
      {!compacto && <h3 className="text-xl font-semibold">{titulo}</h3>}
      <Texto rotulo={campo === 'motivo' ? 'Motivo' : 'Justificativa'} value={texto} required minLength={5}
        onChange={(e) => setTexto(e.target.value)} ajuda={ajuda ?? 'Pelo menos 5 caracteres. Fica registrado.'} />
      {erro && <Aviso tipo="erro">{erro}</Aviso>}
      <div className="flex flex-wrap gap-2">
        <Botao type="submit" variante={perigo ? 'perigo' : 'principal'} disabled={ocupado}>{botao}</Botao>
        <Botao variante="secundario" onClick={() => (aoFechar ? aoFechar() : setAberto(false))}>Voltar</Botao>
      </div>
    </form>
  )
}

export function LinhaFinanceira({ titulo, valor, descricao, anulada, motivo, pendente = false, children }: {
  titulo: string; valor: string; descricao: string | null; anulada: boolean; motivo: string | null; pendente?: boolean
  children?: ReactNode
}) {
  return (
    <li className={`border-l-8 bg-superficie px-4 py-3 ${anulada ? 'border-linha text-asfalto-suave' : 'border-placa'}`}>
      <div className="flex flex-wrap items-baseline justify-between gap-2">
        <p className="font-semibold">{titulo}</p>
        <p className={`text-lg font-semibold tabular-nums ${anulada ? 'line-through' : ''}`}>{formatarMoeda(valor)}</p>
      </div>
      {pendente && <SeloPendente />}
      {descricao && <p>{descricao}</p>}
      {motivo && <p className="text-sm">{motivo}</p>}
      {children}
    </li>
  )
}

export function ListaDespesas({ despesas, urlCancelar, cancelar, podeCancelar = () => true, aoMudar, responsavel,
  definirResponsavel, etiqueta, extra }: {
  despesas: (Despesa & { pendente?: boolean })[]; podeCancelar?: (d: Despesa) => boolean; aoMudar: (avisos: string[]) => void
  /** Online (gestor): URL do cancelamento. Offline (motorista): ação que grava na fila. */
  urlCancelar?: (d: Despesa) => string; cancelar?: (d: Despesa, motivo: string) => Promise<void | string[]>
  /** Marca extra na linha (ex.: "Lançada pelo gestor" na tela do motorista), ou null. */
  etiqueta?: (d: Despesa) => string | null
  /** Conteúdo a mais no fim da linha (ex.: os anexos da despesa, etapa 10.8). */
  extra?: (d: Despesa & { pendente?: boolean }) => ReactNode
  /** Texto do responsável pela multa ("Responsável: Zé"), ou null para não mostrar. */
  responsavel?: (d: Despesa) => string | null
  /** Só o gestor: escolher quem responde pela multa. */
  definirResponsavel?: {
    pessoas: Pessoa[]; pedirJustificativa: boolean
    aoDefinir: (d: Despesa, responsavelId: string | null, justificativa: string | null) => Promise<string[]>
  }
}) {
  if (despesas.length === 0) return <p className="text-asfalto-suave">Nenhuma despesa lançada.</p>
  return (
    <ul className="flex flex-col gap-2">
      {despesas.map((d) => (
        <LinhaFinanceira key={d.id} anulada={d.cancelada} valor={d.valor} pendente={d.pendente}
          titulo={`${NOME_CATEGORIA[d.categoria]}, ${formatarData(d.data)}${d.litros ? `, ${formatarDecimal(d.litros, 3).replace(/,?0+$/, '')} L` : ''}`}
          descricao={d.descricao} motivo={d.motivoCancelamento ? `Cancelada: ${d.motivoCancelamento}` : null}>
          {etiqueta?.(d) && <p className="text-sm font-semibold text-asfalto-suave">{etiqueta(d)}</p>}
          {d.categoria === 'MULTA' && responsavel?.(d) && <p className="font-semibold">{responsavel(d)}</p>}
          {!d.cancelada && d.categoria === 'MULTA' && definirResponsavel && (
            <FormResponsavel atual={d.responsavelId ?? null} pessoas={definirResponsavel.pessoas}
              pedirJustificativa={definirResponsavel.pedirJustificativa} aoConcluir={aoMudar}
              aoDefinir={(id, j) => definirResponsavel.aoDefinir(d, id, j)} />
          )}
          {!d.cancelada && podeCancelar(d) && (
            cancelar
              ? <FormMotivo titulo="Cancelar despesa" botao="Cancelar despesa" perigo compacto
                  aoEnviar={(motivo) => cancelar(d, motivo)} aoConcluir={aoMudar} />
              : <FormMotivo titulo="Cancelar despesa" botao="Cancelar despesa" perigo compacto url={urlCancelar!(d)}
                  aoConcluir={aoMudar} />
          )}
          {extra?.(d)}
        </LinhaFinanceira>
      ))}
    </ul>
  )
}

/** Campos de uma despesa nova, já no formato da API (valor "85.40", litros "480.500"). */
export interface NovaDespesa {
  categoria: Categoria
  valor: string
  litros: string | null
  data: string
  descricao: string | null
  /** Só o gestor, em viagem já encerrada. */
  justificativa?: string | null
  /** Só o gestor, só em multa (Fase 10). */
  responsavelId?: string | null
}

export function FormDespesa({ url, aoSalvar, pedirJustificativa = false, inicial, aoConcluir, aoFechar, pessoas }: {
  pedirJustificativa?: boolean; aoConcluir: Concluir; aoFechar: () => void
  /** Gestor: quem pode responder por uma multa. Sem esta lista (motorista), o campo não aparece. */
  pessoas?: Pessoa[]
  /** Para corrigir uma despesa recusada: o formulário já vem preenchido. */
  inicial?: Partial<NovaDespesa>
} & ({ url: string; aoSalvar?: never } | { url?: never; aoSalvar: (d: NovaDespesa) => Promise<string[]> })) {
  const [categoria, setCategoria] = useState<Categoria>(inicial?.categoria ?? 'COMBUSTIVEL')
  const [valor, setValor] = useState(inicial?.valor ? formatarDigitado(inicial.valor.replace('.', ','), 2) : '')
  const [litros, setLitros] = useState(inicial?.litros ? formatarDigitado(inicial.litros.replace('.', ','), 3) : '')
  const [data, setData] = useState(inicial?.data ?? hojeIso())
  const [descricao, setDescricao] = useState(inicial?.descricao ?? '')
  const [justificativa, setJustificativa] = useState('')
  const [responsavelId, setResponsavelId] = useState(inicial?.responsavelId ?? '')
  const { erro, ocupado, executar } = useExecucao()
  const [erroLocal, setErroLocal] = useState<string | null>(null)

  function salvar(e: FormEvent) {
    e.preventDefault()
    const v = paraDecimalDaApi(valor)
    const l = categoria === 'COMBUSTIVEL' && litros ? paraDecimalDaApi(litros, 3) : null
    if (!v) { setErroLocal('Valor: informe em reais, por exemplo 85,40.'); return }
    if (categoria === 'COMBUSTIVEL' && litros && !l) { setErroLocal('Litros: use até 3 casas, por exemplo 480,5.'); return }
    setErroLocal(null)
    void executar(async () => {
      if (aoSalvar) {
        aoConcluir(await aoSalvar({ categoria, valor: v, litros: l, data, descricao: descricao || null,
          ...(pedirJustificativa ? { justificativa } : {}),
          ...(pessoas && categoria === 'MULTA' && responsavelId ? { responsavelId } : {}) }))
        return
      }
      const r = await api<{ avisos: string[] }>('POST', url!, {
        id: crypto.randomUUID(), categoria, valor: v, litros: l, data, descricao: descricao || null,
        ocorridoEm: new Date().toISOString(), justificativa: pedirJustificativa ? justificativa : null,
      })
      aoConcluir(r.avisos)
    })
  }

  return (
    <form onSubmit={salvar} className="flex flex-col gap-4 bg-superficie p-4">
      <div className="grid gap-4 sm:grid-cols-2">
        <Selecao rotulo="Tipo" value={categoria} onChange={(e) => setCategoria(e.target.value as Categoria)}>
          {(Object.keys(NOME_CATEGORIA) as Categoria[]).map((c) => <option key={c} value={c}>{NOME_CATEGORIA[c]}</option>)}
        </Selecao>
        <CampoNumero rotulo="Valor (R$)" casas={2} value={valor} onChange={(e) => setValor(e.target.value)} required />
        {categoria === 'COMBUSTIVEL' && (
          <CampoNumero rotulo="Litros" casas={3} opcional value={litros} onChange={(e) => setLitros(e.target.value)}
            ajuda="Com os litros, a ficha calcula o consumo." />
        )}
        <Campo rotulo="Data" type="date" value={data} onChange={(e) => setData(e.target.value)} required />
        {pessoas && categoria === 'MULTA' && (
          <Selecao rotulo="Responsável pela multa" value={responsavelId} onChange={(e) => setResponsavelId(e.target.value)}>
            <OpcoesDePessoas pessoas={pessoas} />
          </Selecao>
        )}
      </div>
      <Campo rotulo="Descrição" value={descricao} onChange={(e) => setDescricao(e.target.value)} opcional />
      {pedirJustificativa && (
        <Texto rotulo="Justificativa" value={justificativa} required minLength={5}
          onChange={(e) => setJustificativa(e.target.value)} ajuda="A viagem já foi encerrada. Explique o lançamento." />
      )}
      {(erroLocal ?? erro) && <Aviso tipo="erro">{erroLocal ?? erro}</Aviso>}
      <div className="flex flex-wrap gap-2">
        <Botao type="submit" disabled={ocupado}>Lançar despesa</Botao>
        <Botao variante="secundario" onClick={aoFechar}>Voltar</Botao>
      </div>
    </form>
  )
}

/** Marca o que foi feito neste aparelho e ainda não chegou ao servidor. */
export function SeloPendente() {
  return (
    <span className="my-2 inline-flex w-fit items-center gap-1.5 rounded-full bg-azul-suave px-3 py-1 text-sm font-semibold text-placa">
      <svg aria-hidden="true" viewBox="0 0 24 24" className="size-4" fill="none" stroke="currentColor" strokeWidth="2.5"
        strokeLinecap="round" strokeLinejoin="round">
        <circle cx="12" cy="12" r="9" />
        <path d="M12 7v5l3 2" />
      </svg>
      Aguardando envio
    </span>
  )
}
