import { useState, type FormEvent, type ReactNode } from 'react'
import { api } from '../servicos/api.ts'
import { formatarData, formatarDecimal, formatarDigitado, formatarMoeda } from '../servicos/formato.ts'
import { NOME_CATEGORIA, hojeIso, paraDecimalDaApi, type Categoria, type Despesa } from '../servicos/operacao.ts'
import { Aviso, Botao, Campo, CampoNumero, Selecao, Texto } from './ui.tsx'
import { useExecucao } from './useExecucao.ts'

/** Peças de lançamento (despesas, motivos) usadas tanto na ficha do gestor quanto na tela do motorista. */
export type Concluir = (avisos?: string[]) => void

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
    <form className={`flex flex-col gap-3 ${compacto ? 'mt-2' : 'bg-white p-4'}`}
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
    <li className={`border-l-8 bg-white px-4 py-3 ${anulada ? 'border-linha text-asfalto-suave' : 'border-placa'}`}>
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

export function ListaDespesas({ despesas, urlCancelar, cancelar, podeCancelar = () => true, aoMudar }: {
  despesas: (Despesa & { pendente?: boolean })[]; podeCancelar?: (d: Despesa) => boolean; aoMudar: (avisos: string[]) => void
  /** Online (gestor): URL do cancelamento. Offline (motorista): ação que grava na fila. */
  urlCancelar?: (d: Despesa) => string; cancelar?: (d: Despesa, motivo: string) => Promise<void | string[]>
}) {
  if (despesas.length === 0) return <p className="text-asfalto-suave">Nenhuma despesa lançada.</p>
  return (
    <ul className="flex flex-col gap-2">
      {despesas.map((d) => (
        <LinhaFinanceira key={d.id} anulada={d.cancelada} valor={d.valor} pendente={d.pendente}
          titulo={`${NOME_CATEGORIA[d.categoria]}, ${formatarData(d.data)}${d.litros ? `, ${formatarDecimal(d.litros, 3).replace(/,?0+$/, '')} L` : ''}`}
          descricao={d.descricao} motivo={d.motivoCancelamento ? `Cancelada: ${d.motivoCancelamento}` : null}>
          {!d.cancelada && podeCancelar(d) && (
            cancelar
              ? <FormMotivo titulo="Cancelar despesa" botao="Cancelar despesa" perigo compacto
                  aoEnviar={(motivo) => cancelar(d, motivo)} aoConcluir={aoMudar} />
              : <FormMotivo titulo="Cancelar despesa" botao="Cancelar despesa" perigo compacto url={urlCancelar!(d)}
                  aoConcluir={aoMudar} />
          )}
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
}

export function FormDespesa({ url, aoSalvar, pedirJustificativa = false, inicial, aoConcluir, aoFechar }: {
  pedirJustificativa?: boolean; aoConcluir: Concluir; aoFechar: () => void
  /** Para corrigir uma despesa recusada: o formulário já vem preenchido. */
  inicial?: Partial<NovaDespesa>
} & ({ url: string; aoSalvar?: never } | { url?: never; aoSalvar: (d: NovaDespesa) => Promise<string[]> })) {
  const [categoria, setCategoria] = useState<Categoria>(inicial?.categoria ?? 'COMBUSTIVEL')
  const [valor, setValor] = useState(inicial?.valor ? formatarDigitado(inicial.valor.replace('.', ','), 2) : '')
  const [litros, setLitros] = useState(inicial?.litros ? formatarDigitado(inicial.litros.replace('.', ','), 3) : '')
  const [data, setData] = useState(inicial?.data ?? hojeIso())
  const [descricao, setDescricao] = useState(inicial?.descricao ?? '')
  const [justificativa, setJustificativa] = useState('')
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
          ...(pedirJustificativa ? { justificativa } : {}) }))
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
    <form onSubmit={salvar} className="flex flex-col gap-4 bg-white p-4">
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
    <span className="inline-flex w-fit items-center gap-1 rounded border-2 border-dashed border-asfalto px-2 text-sm font-semibold">
      Aguardando envio
    </span>
  )
}
