import { useMemo, useState, type ReactNode } from 'react'
import { Link, useParams } from 'react-router'
import { DetalhesNaFicha } from '../componentes/DetalhesDaViagem.tsx'
import { useAnexosDaViagem, type AnexosDaViagem } from '../componentes/useAnexosDaViagem.ts'
import { Aviso, Botao } from '../componentes/ui.tsx'
import { useLocal, useSincronizacao } from '../dados-locais/contexto.ts'
import { useFrota } from '../dados-locais/useFrota.ts'
import { despesasComFila, historicoComFila, viagemComFila, type DespesaLocal } from '../dados-locais/visao.ts'
import { recebimentosComFila, viagensDoGestor, type RecebimentoLocal } from '../dados-locais/visaoGestor.ts'
import { ApiErro, baixarArquivo } from '../servicos/api.ts'
import { consumoDaViagem, indicadores, somar } from '../servicos/financas.ts'
import { formatarData, formatarDataHora, formatarDecimal, formatarMoeda } from '../servicos/formato.ts'
import { NOME_CATEGORIA, NOME_EVENTO, NOME_FORMA, NOME_STATUS, type ViagemMotorista } from '../servicos/operacao.ts'
import type { DetalhesNaViagem, ValoresNaViagem } from '../servicos/detalhesViagem.ts'
import { useSessao } from '../sessao/contexto.ts'

/**
 * Comprovante da viagem (etapa 10.6): uma folha pronta para imprimir ou salvar em PDF pelo navegador. É montado
 * com o que já está no aparelho, então funciona sem internet.
 *
 * Separação por papel: a versão do motorista é montada com os dados que o servidor mandou para o motorista, que
 * nunca trazem frete, recebimentos nem lucro. A parte financeira só existe na versão do gestor (prop `financeiro`).
 */

/** O que as duas versões mostram. */
interface DadosDaFolha extends DetalhesNaViagem {
  status: ViagemMotorista['status']
  origem: string
  destino: string
  cliente: string | null
  carga: string | null
  pesoKg: string | null
  placa: string
  modelo: string
  motorista: string
  dataSaida: string | null
  dataChegada: string | null
  kmInicial: number | null
  kmFinal: number | null
  observacoes: string | null
  observacoesFinalizacao?: string | null
  motivoCancelamento?: string | null
}

/** Só na versão do gestor. */
interface Financeiro {
  valores: ValoresNaViagem
  frete: string
  despesas: string
  recebido: string
  recebimentos: RecebimentoLocal[]
  historico: { id: string; evento: string; quem: string; quando: string; pendente: boolean }[]
}

export function ComprovanteDoMotorista() {
  const { id = '' } = useParams()
  const { banco } = useSincronizacao()
  const { usuario } = useSessao()
  const anexos = useAnexosDaViagem(id)
  const dados = useLocal(async () => {
    const [viagem, despesas, fila] = await Promise.all([
      banco.viagens.get(id), banco.despesas.where('viagemId').equals(id).toArray(), banco.fila.orderBy('ordem').toArray(),
    ])
    if (!viagem) return null
    return { v: viagemComFila(viagem, fila), despesas: despesasComFila(id, despesas, fila) }
  }, [banco, id])

  const voltar = `/minhas-viagens/${id}`
  if (dados === undefined) return <p className="text-asfalto-suave">Carregando…</p>
  if (dados === null) return <SemViagem voltar={voltar} />
  const { v, despesas } = dados
  return (
    <FolhaDoComprovante voltar={voltar} despesas={despesas} versao="Via do motorista" anexos={anexos}
      dados={{ ...v, placa: v.caminhao.placa, modelo: v.caminhao.modelo, motorista: usuario?.nome ?? '—' }} />
  )
}

export function ComprovanteDoGestor() {
  const { id = '' } = useParams()
  const { banco } = useSincronizacao()
  const frota = useFrota()
  const anexos = useAnexosDaViagem(id)
  const eventos = useLocal(() => banco.historico.where('viagemId').equals(id).toArray(), [banco, id])
  const v = useMemo(() => (frota ? viagensDoGestor(frota).find((x) => x.id === id) : undefined), [frota, id])

  const voltar = `/viagens/${id}`
  if (!frota) return <p className="text-asfalto-suave">Carregando…</p>
  if (!v) return <SemViagem voltar={voltar} />
  const despesas = despesasComFila(v.id, frota.despesas, frota.fila)
  const historico = historicoComFila(v.id, eventos ?? [], frota.fila)
  return (
    <FolhaDoComprovante voltar={voltar} despesas={despesas} versao="Via do gestor" viagemId={v.id} anexos={anexos}
      dados={{ ...v, placa: v.caminhao.placa, modelo: v.caminhao.modelo, motorista: v.motorista.nome }}
      financeiro={{
        valores: v, frete: v.valorFrete, despesas: v.totalDespesas, recebido: v.totalRecebido,
        recebimentos: recebimentosComFila(v.id, frota.recebimentos, frota.fila),
        historico: historico.map((h) => ({
          id: h.id, evento: NOME_EVENTO[h.evento] ?? h.evento, quem: h.pendente ? 'neste aparelho' : h.usuario?.nome ?? '—',
          quando: h.ocorridoEm, pendente: h.pendente,
        })),
      }} />
  )
}

function SemViagem({ voltar }: { voltar: string }) {
  return (
    <>
      <Link to={voltar} className="font-semibold underline underline-offset-4">Voltar à viagem</Link>
      <Aviso tipo="atencao">Esta viagem não está neste aparelho.</Aviso>
    </>
  )
}

export function FolhaDoComprovante({ dados: v, despesas, versao, voltar, financeiro, viagemId, anexos }: {
  dados: DadosDaFolha
  despesas: DespesaLocal[]
  versao: string
  voltar: string
  financeiro?: Financeiro
  viagemId?: string
  /**
   * Anexos da viagem (10.8): o nome de cada arquivo aparece embaixo do lançamento. Os enviados só com internet; os
   * guardados neste aparelho (10.8b) aparecem sempre, marcados.
   */
  anexos?: AnexosDaViagem
}) {
  const anexosDe = (id: string) => {
    const enviados = (anexos?.lista?.anexos ?? []).filter((a) => a.alvoId === id)
    const ids = new Set(enviados.map((a) => a.id))
    return [...enviados.map((a) => a.nomeOriginal),
      ...(anexos?.naFila ?? []).filter((a) => a.alvoId === id && a.situacao === 'ESPERANDO' && !ids.has(a.id))
        .map((a) => `${a.nome} (aguardando envio)`)]
  }
  const [baixando, setBaixando] = useState(false)
  const [erro, setErro] = useState<string | null>(null)
  const [emitidoEm] = useState(() => new Date().toISOString())
  const validas = despesas.filter((d) => !d.cancelada)
  const total = somar(validas.map((d) => d.valor), 2)
  const km = v.kmInicial !== null && v.kmFinal !== null ? v.kmFinal - v.kmInicial : null
  const temPendente = despesas.some((d) => d.pendente) || (financeiro?.recebimentos.some((r) => r.pendente) ?? false)

  const baixar = async () => {
    if (!viagemId) return
    setBaixando(true)
    setErro(null)
    try {
      await baixarArquivo(`/gestor/viagens/${viagemId}/planilha`)
    } catch (e) {
      setErro(e instanceof ApiErro && e.codigo === 'SEM_CONEXAO'
        ? 'A planilha é gerada no servidor: precisa de internet. O comprovante em PDF funciona sem.'
        : e instanceof Error ? e.message : 'Não foi possível gerar a planilha.')
    } finally {
      setBaixando(false)
    }
  }

  return (
    <>
      <div className="flex flex-col gap-3 print:hidden">
        <Link to={voltar} className="font-semibold underline underline-offset-4">Voltar à viagem</Link>
        <div className="flex flex-wrap gap-2">
          <Botao onClick={() => window.print()}>Imprimir ou salvar em PDF</Botao>
          {viagemId && (
            <Botao variante="secundario" disabled={baixando} onClick={() => void baixar()}>
              {baixando ? 'Gerando a planilha…' : 'Planilha da viagem (Excel)'}
            </Botao>
          )}
        </div>
        <p className="text-sm text-asfalto-suave">
          No iPhone: toque em Imprimir ou salvar em PDF e, na tela de impressão, use Compartilhar → Salvar em Arquivos.
        </p>
        {erro && <Aviso tipo="erro">{erro}</Aviso>}
      </div>

      <article aria-label="Comprovante da viagem" className="flex flex-col gap-5 bg-superficie p-6 print:p-0">
        <header className="flex flex-wrap items-start justify-between gap-3 border-b-2 border-linha pb-4">
          <div>
            <p className="text-sm font-semibold uppercase tracking-wide text-asfalto-suave">Comprovante de viagem · {versao}</p>
            <h1 className="text-2xl font-bold">{v.origem} → {v.destino}</h1>
            <p>{v.placa} · {v.modelo} · {v.motorista}</p>
          </div>
          <div className="text-sm sm:text-right">
            <p className="font-semibold">{NOME_STATUS[v.status]}</p>
            <p className="text-asfalto-suave">Emitido em {formatarDataHora(emitidoEm)}</p>
          </div>
        </header>

        <Bloco titulo="Dados da viagem">
          <dl className="grid grid-cols-2 gap-x-6 gap-y-2 sm:grid-cols-3">
            <Item rotulo="Cliente">{v.cliente ?? '—'}</Item>
            <Item rotulo="Carga">{v.carga ?? '—'}</Item>
            <Item rotulo="Peso">{v.pesoKg ? `${formatarDecimal(v.pesoKg, 0)} kg` : '—'}</Item>
            <Item rotulo="Saída">{v.dataSaida ? formatarData(v.dataSaida) : '—'}</Item>
            <Item rotulo="Chegada">{v.dataChegada ? formatarData(v.dataChegada) : '—'}</Item>
            <Item rotulo="KM rodados">{km !== null ? formatarDecimal(String(km), 0) : '—'}</Item>
            <Item rotulo="KM na saída">{v.kmInicial !== null ? formatarDecimal(String(v.kmInicial), 0) : '—'}</Item>
            <Item rotulo="KM na chegada">{v.kmFinal !== null ? formatarDecimal(String(v.kmFinal), 0) : '—'}</Item>
            <Item rotulo="Consumo médio">{consumoDaViagem(v, despesas)}</Item>
          </dl>
          <DetalhesNaFicha d={v} valores={financeiro?.valores} />
          {v.observacoes && <p className="mt-3"><span className="font-semibold">Observações: </span>{v.observacoes}</p>}
          {v.observacoesFinalizacao && (
            <p className="mt-2"><span className="font-semibold">Na chegada: </span>{v.observacoesFinalizacao}</p>
          )}
          {v.motivoCancelamento && (
            <p className="mt-2"><span className="font-semibold">Cancelada: </span>{v.motivoCancelamento}</p>
          )}
        </Bloco>

        {financeiro && <Resultado f={financeiro} km={km} pesoKg={v.pesoKg} despesas={validas} />}

        <Bloco titulo="Despesas">
          {despesas.length === 0 ? <p className="text-asfalto-suave">Nenhuma despesa lançada.</p> : (
            <Tabela colunas={['Data', 'Despesa', 'Valor']}>
              {despesas.map((d) => (
                <tr key={d.id} className={d.cancelada ? 'text-asfalto-suave' : ''}>
                  <td className="py-1 pr-3 align-top whitespace-nowrap">{formatarData(d.data)}{d.pendente ? ' *' : ''}</td>
                  <td className="py-1 pr-3 align-top">
                    <span className={d.cancelada ? 'line-through' : ''}>
                      {NOME_CATEGORIA[d.categoria]}
                      {d.litros ? `, ${formatarDecimal(d.litros, 3).replace(/,?0+$/, '')} L` : ''}
                    </span>
                    {d.descricao && <span className="block text-asfalto-suave">{d.descricao}</span>}
                    {d.cancelada && (
                      <span className="block">Cancelada{d.motivoCancelamento ? `: ${d.motivoCancelamento}` : ''}</span>
                    )}
                    <ListaDeAnexos nomes={anexosDe(d.id)} />
                  </td>
                  <td className={`py-1 text-right align-top whitespace-nowrap ${d.cancelada ? 'line-through' : ''}`}>
                    {formatarMoeda(d.valor)}
                  </td>
                </tr>
              ))}
            </Tabela>
          )}
          {validas.length > 0 && (
            <p className="mt-2 text-right text-lg"><span className="font-semibold">Total: </span>{formatarMoeda(total)}</p>
          )}
        </Bloco>

        {financeiro && (
          <Bloco titulo="Recebimentos">
            {financeiro.recebimentos.length === 0 ? <p className="text-asfalto-suave">Nada recebido.</p> : (
              <Tabela colunas={['Data', 'Recebimento', 'Valor']}>
                {financeiro.recebimentos.map((r) => (
                  <tr key={r.id} className={r.estornado ? 'text-asfalto-suave' : ''}>
                    <td className="py-1 pr-3 align-top whitespace-nowrap">{formatarData(r.data)}{r.pendente ? ' *' : ''}</td>
                    <td className="py-1 pr-3 align-top">
                      <span className={r.estornado ? 'line-through' : ''}>{NOME_FORMA[r.forma]}</span>
                      {r.descricao && <span className="block text-asfalto-suave">{r.descricao}</span>}
                      {r.estornado && <span className="block">Estornado{r.motivoEstorno ? `: ${r.motivoEstorno}` : ''}</span>}
                      <ListaDeAnexos nomes={anexosDe(r.id)} />
                    </td>
                    <td className={`py-1 text-right align-top whitespace-nowrap ${r.estornado ? 'line-through' : ''}`}>
                      {formatarMoeda(r.valor)}
                    </td>
                  </tr>
                ))}
              </Tabela>
            )}
          </Bloco>
        )}

        {financeiro && financeiro.historico.length > 0 && (
          <Bloco titulo="Histórico">
            <ol className="flex flex-col gap-1 text-sm">
              {financeiro.historico.map((h) => (
                <li key={h.id}>{formatarDataHora(h.quando)}: {h.evento}, {h.quem}{h.pendente ? ' *' : ''}</li>
              ))}
            </ol>
          </Bloco>
        )}

        {anexos && (anexos.situacao === 'SEM_INTERNET' || anexos.situacao === 'ERRO') && (
          <p className="text-sm text-asfalto-suave">Os anexos já enviados não aparecem aqui: o aparelho está sem internet.</p>
        )}

        {temPendente && (
          <p className="text-sm text-asfalto-suave">* Ainda neste aparelho, aguardando envio ao servidor.</p>
        )}
      </article>
    </>
  )
}

function Resultado({ f, km, pesoKg, despesas }: { f: Financeiro; km: number | null; pesoKg: string | null; despesas: DespesaLocal[] }) {
  const litros = despesas.filter((d) => d.litros).map((d) => d.litros as string)
  const ind = indicadores(f.frete, f.despesas, km, pesoKg, litros.length ? somar(litros, 3) : null)
  const aReceber = indicadores(f.frete, f.recebido, null, null, null).lucro
  const prejuizo = ind.lucro.startsWith('-')
  return (
    <Bloco titulo="Resultado">
      <dl className="grid grid-cols-2 gap-x-6 gap-y-2 sm:grid-cols-4">
        <Item rotulo="Frete">{formatarMoeda(f.frete)}</Item>
        <Item rotulo="Despesas">{formatarMoeda(f.despesas)}</Item>
        <Item rotulo={prejuizo ? 'Prejuízo' : 'Lucro'}>
          <span className={`font-bold ${prejuizo ? 'text-sinal' : 'text-verde'}`}>{formatarMoeda(ind.lucro)}</span>
        </Item>
        <Item rotulo="Margem">{ind.margemPercentual ? `${formatarDecimal(ind.margemPercentual, 2)}%` : '—'}</Item>
        <Item rotulo="Recebido">{formatarMoeda(f.recebido)}</Item>
        <Item rotulo="A receber">{formatarMoeda(aReceber)}</Item>
        <Item rotulo="Frete por km">{ind.fretePorKm ? formatarMoeda(ind.fretePorKm) : '—'}</Item>
        <Item rotulo="Custo por km">{ind.custoPorKm ? formatarMoeda(ind.custoPorKm) : '—'}</Item>
      </dl>
    </Bloco>
  )
}

function ListaDeAnexos({ nomes }: { nomes: string[] }) {
  if (nomes.length === 0) return null
  return <span className="block text-sm">Anexo{nomes.length > 1 ? 's' : ''}: {nomes.join(', ')}</span>
}

function Bloco({ titulo, children }: { titulo: string; children: ReactNode }) {
  return (
    <section className="flex flex-col gap-2 print:break-inside-avoid">
      <h2 className="text-lg font-semibold">{titulo}</h2>
      {children}
    </section>
  )
}

function Item({ rotulo, children }: { rotulo: string; children: ReactNode }) {
  return (
    <div>
      <dt className="text-sm text-asfalto-suave">{rotulo}</dt>
      <dd className="font-semibold">{children}</dd>
    </div>
  )
}

function Tabela({ colunas, children }: { colunas: string[]; children: ReactNode }) {
  return (
    <div className="overflow-x-auto">
      <table className="w-full text-left text-sm">
        <thead>
          <tr className="border-b border-linha">
            {colunas.map((c, i) => (
              <th key={c} className={`py-1 pr-3 font-semibold ${i === colunas.length - 1 ? 'text-right' : ''}`}>{c}</th>
            ))}
          </tr>
        </thead>
        <tbody>{children}</tbody>
      </table>
    </div>
  )
}
