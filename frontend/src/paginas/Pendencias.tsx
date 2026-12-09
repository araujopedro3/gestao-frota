import { useState } from 'react'
import { Link } from 'react-router'
import { FormDespesa, type NovaDespesa } from '../componentes/Lancamentos.tsx'
import { Aviso, Botao } from '../componentes/ui.tsx'
import type { Pendencia } from '../dados-locais/banco.ts'
import { useLocal, useSincronizacao } from '../dados-locais/contexto.ts'
import { NOME_OPERACAO } from '../dados-locais/operacoes.ts'
import { formatarData, formatarDataHora, formatarDecimal, formatarMoeda } from '../servicos/formato.ts'
import { NOME_CATEGORIA, NOME_FORMA, type Categoria, type Forma } from '../servicos/operacao.ts'
import { useSessao } from '../sessao/contexto.ts'

/**
 * O que o servidor recusou (docs/SINCRONIZACAO.md §7). Nada some sozinho: o motorista lê o motivo e decide.
 * Corrigir cria uma operação NOVA (a recusada fica registrada no servidor como estava); descartar pede confirmação.
 */
export default function Pendencias() {
  const { banco } = useSincronizacao()
  const lista = useLocal(() => banco.pendencias.orderBy('recebidaEm').reverse().toArray(), [banco])

  return (
    <>
      <h1 className="text-3xl font-bold">Pendências</h1>
      <p className="max-w-prose text-asfalto-suave">
        Registros feitos neste aparelho que o servidor não aceitou. Leia o motivo e corrija ou descarte.
      </p>
      {lista === undefined && <p className="text-asfalto-suave">Carregando…</p>}
      {lista?.length === 0 && <p className="text-asfalto-suave">Nenhuma pendência. Tudo o que você registrou foi aceito.</p>}
      <ul className="flex flex-col gap-4">
        {lista?.map((p) => <ItemPendencia key={p.id} p={p} />)}
      </ul>
    </>
  )
}

function ItemPendencia({ p }: { p: Pendencia }) {
  const { banco, registrar } = useSincronizacao()
  const gestor = useSessao().usuario?.papel === 'GESTOR'
  const [corrigindo, setCorrigindo] = useState(false)
  const [descartando, setDescartando] = useState(false)
  const op = p.operacao
  const d = op.dados
  // Reenviar não adianta quando a viagem não aceita mais nada (cancelada, ou passada a outro motorista).
  const podeCorrigir = op.tipo === 'REGISTRAR_DESPESA'
    && !['VIAGEM_CANCELADA', 'NAO_ENCONTRADO', 'VIAGEM_NAO_EM_ANDAMENTO'].includes(p.resultado.codigo ?? '')

  return (
    <li className="flex flex-col gap-3 border-l-8 border-sinal bg-superficie p-4">
      <div className="flex flex-wrap items-baseline justify-between gap-2">
        <p className="text-xl font-semibold">{NOME_OPERACAO[op.tipo]}</p>
        <p className="text-sm text-asfalto-suave">Feito em {formatarDataHora(op.criadoEmDispositivo)}</p>
      </div>
      <p>{resumo(p)}</p>
      <Aviso tipo="erro">
        <p>{p.resultado.mensagem ?? 'O servidor recusou este registro.'}</p>
        {p.resultado.sugestao && <p>{p.resultado.sugestao}</p>}
      </Aviso>
      {op.viagemId && (
        <Link to={gestor ? `/viagens/${op.viagemId}` : `/minhas-viagens/${op.viagemId}`} className="w-fit font-semibold underline underline-offset-4">
          Ver a viagem
        </Link>
      )}

      {corrigindo && (
        <FormDespesa aoFechar={() => setCorrigindo(false)} aoConcluir={() => undefined}
          inicial={{ categoria: d.categoria as Categoria, valor: String(d.valor), litros: (d.litros as string | null) ?? null,
            data: String(d.data), descricao: (d.descricao as string | null) ?? null }}
          aoSalvar={async (nova: NovaDespesa) => {
            // Despesa nova, com ID novo: a recusada continua no servidor como estava (para o gestor ver).
            const r = await registrar({ tipo: 'REGISTRAR_DESPESA', viagemId: op.viagemId, ...nova })
            if (r.recusa) throw new Error(`${r.recusa.mensagem} ${r.recusa.sugestao ?? ''}`.trim())
            await banco.pendencias.delete(p.id)
            return r.avisos
          }} />
      )}

      {descartando ? (
        <div className="flex flex-col gap-3 border-2 border-sinal p-3">
          <p className="font-semibold">Descartar este registro? Ele será apagado deste aparelho e não será enviado de novo.</p>
          <div className="flex flex-wrap gap-2">
            <Botao variante="perigo" onClick={() => void banco.pendencias.delete(p.id)}>Descartar</Botao>
            <Botao variante="secundario" onClick={() => setDescartando(false)}>Manter</Botao>
          </div>
        </div>
      ) : !corrigindo && (
        <div className="flex flex-wrap gap-2">
          {podeCorrigir && <Botao onClick={() => setCorrigindo(true)}>Corrigir e enviar de novo</Botao>}
          <Botao variante="secundario" onClick={() => setDescartando(true)}>Descartar</Botao>
        </div>
      )}
    </li>
  )
}

function resumo(p: Pendencia): string {
  const d = p.operacao.dados
  switch (p.operacao.tipo) {
    case 'INICIAR_VIAGEM':
      return `KM ${formatarDecimal(String(d.kmInicial), 0)} em ${formatarData(String(d.dataSaida))}`
    case 'FINALIZAR_VIAGEM':
      return `KM ${formatarDecimal(String(d.kmFinal), 0)} em ${formatarData(String(d.dataChegada))}`
    case 'REGISTRAR_DESPESA':
      return `${NOME_CATEGORIA[d.categoria as Categoria] ?? d.categoria}, ${formatarMoeda(String(d.valor))}, ${formatarData(String(d.data))}`
    case 'CANCELAR_DESPESA':
      return `Motivo: ${String(d.motivo)}`
    case 'CORRIGIR_DESPESA':
      return 'Alteração de valores de uma despesa'
    case 'CRIAR_VIAGEM':
      return `${String(d.origem)} → ${String(d.destino)}, frete ${formatarMoeda(String(d.valorFrete))}`
    case 'ALTERAR_VIAGEM':
    case 'ALTERAR_CAMINHAO':
      return `Campos alterados: ${Object.keys(d.campos as object).join(', ')}`
    case 'REGISTRAR_RECEBIMENTO':
      return `${NOME_FORMA[d.forma as Forma] ?? d.forma}, ${formatarMoeda(String(d.valor))}, ${formatarData(String(d.data))}`
    case 'CANCELAR_VIAGEM':
    case 'ESTORNAR_RECEBIMENTO':
      return `Motivo: ${String(d.motivo)}`
    case 'ACEITAR_DIVERGENCIA_KM':
      return `Justificativa: ${String(d.justificativa)}`
    case 'CRIAR_CAMINHAO':
      return `Placa ${String(d.placa)}, ${String(d.modelo)}`
    case 'DESATIVAR_CAMINHAO':
    case 'REATIVAR_CAMINHAO':
      return 'Mudança de situação do caminhão'
  }
}
