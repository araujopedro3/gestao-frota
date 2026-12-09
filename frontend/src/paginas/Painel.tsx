import { useEffect, useMemo, useState } from 'react'
import { Link, useSearchParams } from 'react-router'
import { BarrasOrdenadas, COR_DESPESAS, ColunasMensais } from '../componentes/Graficos.tsx'
import { Placa } from '../componentes/Placa.tsx'
import { Aviso, Botao, Campo, Selecao } from '../componentes/ui.tsx'
import { useFrota } from '../dados-locais/useFrota.ts'
import { api, ApiErro, baixarArquivo } from '../servicos/api.ts'
import { formatarData, formatarDecimal, formatarMoeda } from '../servicos/formato.ts'
import { hojeIso, NOME_CATEGORIA, type Categoria } from '../servicos/operacao.ts'
import { type Atalho, type Grupo, NOME_ATALHO, type Painel as DadosPainel, periodoDoAtalho, type Resultado } from '../servicos/painel.ts'

const ATALHOS: Atalho[] = ['este-mes', 'mes-passado', 'seis-meses', 'este-ano', 'personalizado']
const VIAGENS_NA_LISTA = 30

/**
 * Painel do gestor (Fase 7). Só online (D-038): os números vêm calculados do servidor, com os mesmos critérios da
 * planilha do Excel. Os filtros ficam no endereço da página, para recarregar ou voltar sem perdê-los.
 */
export default function Painel() {
  const [busca, setBusca] = useSearchParams()
  const frota = useFrota()
  const atalho = (busca.get('periodo') as Atalho | null) ?? 'seis-meses'
  const hoje = hojeIso()
  const { de, ate } = atalho === 'personalizado'
    ? { de: busca.get('de') ?? hoje, ate: busca.get('ate') ?? hoje }
    : periodoDoAtalho(atalho, hoje)
  const caminhaoId = busca.get('caminhao') ?? ''
  const motoristaId = busca.get('motorista') ?? ''
  const consulta = `de=${de}&ate=${ate}${caminhaoId ? `&caminhaoId=${caminhaoId}` : ''}${motoristaId ? `&motoristaId=${motoristaId}` : ''}`

  const [painel, setPainel] = useState<DadosPainel | null>(null)
  // Consulta da última resposta recebida (painel ou erro). Enquanto for outra, a tela está carregando.
  const [respondida, setRespondida] = useState<string | null>(null)
  const carregando = respondida !== consulta
  const [erro, setErro] = useState<string | null>(null)
  const [baixando, setBaixando] = useState(false)
  const [todas, setTodas] = useState(false)

  useEffect(() => {
    let atual = true
    api<DadosPainel>('GET', `/gestor/painel?${consulta}`)
      .then((p) => { if (atual) { setPainel(p); setErro(null) } })
      .catch((e: unknown) => {
        if (!atual) return
        setErro(e instanceof ApiErro && e.codigo === 'SEM_CONEXAO'
          ? 'O painel precisa de internet: os totais são somados no servidor. Viagens, caminhões e lançamentos continuam funcionando sem conexão.'
          : e instanceof Error ? e.message : 'Não foi possível carregar o painel.')
      })
      .finally(() => { if (atual) setRespondida(consulta) })
    return () => { atual = false }
  }, [consulta])

  function mudar(chave: string, valor: string) {
    const nova = new URLSearchParams(busca)
    if (valor) nova.set(chave, valor)
    else nova.delete(chave)
    if (chave === 'periodo' && valor === 'personalizado') {
      nova.set('de', de)
      nova.set('ate', ate)
    }
    setBusca(nova, { replace: true })
  }

  async function baixar() {
    setBaixando(true)
    try {
      await baixarArquivo(`/gestor/painel/planilha?${consulta}`)
    } catch (e) {
      setErro(e instanceof Error ? e.message : 'Não foi possível baixar a planilha.')
    } finally {
      setBaixando(false)
    }
  }

  const caminhoes = useMemo(() => [...(frota?.caminhoes ?? [])].sort((a, b) => a.placa.localeCompare(b.placa)), [frota])
  const motoristas = useMemo(() => (frota?.usuarios ?? []).filter((u) => u.papel === 'MOTORISTA')
    .sort((a, b) => a.nome.localeCompare(b.nome, 'pt-BR')), [frota])
  const filtroTexto = [
    caminhaoId && `caminhão ${caminhoes.find((c) => c.id === caminhaoId)?.placa ?? ''}`,
    motoristaId && `motorista ${motoristas.find((u) => u.id === motoristaId)?.nome ?? ''}`,
  ].filter(Boolean).join(', ')

  return (
    <>
      <div>
        <h1 className="text-3xl font-bold">Painel</h1>
        <p className="mt-1 text-asfalto-suave">
          De {formatarData(de)} a {formatarData(ate)}{filtroTexto && `, ${filtroTexto}`}
        </p>
      </div>

      <section aria-label="Filtros" className="flex flex-col gap-4 print:hidden">
        <div role="group" aria-label="Período" className="flex flex-wrap gap-2">
          {ATALHOS.map((a) => (
            <button key={a} type="button" aria-pressed={atalho === a} onClick={() => mudar('periodo', a === 'seis-meses' ? '' : a)}
              className={`min-h-11 rounded-full border-2 px-4 font-semibold ${
                atalho === a ? 'border-asfalto bg-asfalto text-fundo' : 'border-linha bg-superficie'}`}>
              {NOME_ATALHO[a]}
            </button>
          ))}
        </div>
        {atalho === 'personalizado' && (
          <div className="grid grid-cols-2 gap-3">
            <Campo rotulo="De" type="date" value={de} max={ate} onChange={(e) => e.target.value && mudar('de', e.target.value)} />
            <Campo rotulo="Até" type="date" value={ate} min={de} onChange={(e) => e.target.value && mudar('ate', e.target.value)} />
          </div>
        )}
        <div className="grid gap-3 sm:grid-cols-2">
          <Selecao rotulo="Caminhão" value={caminhaoId} onChange={(e) => mudar('caminhao', e.target.value)}>
            <option value="">Todos</option>
            {caminhoes.map((c) => <option key={c.id} value={c.id}>{c.placa} · {c.modelo}{c.ativo ? '' : ' (desativado)'}</option>)}
          </Selecao>
          <Selecao rotulo="Motorista" value={motoristaId} onChange={(e) => mudar('motorista', e.target.value)}>
            <option value="">Todos</option>
            {motoristas.map((u) => <option key={u.id} value={u.id}>{u.nome}</option>)}
          </Selecao>
        </div>
        <div className="flex flex-wrap gap-2">
          <Botao variante="secundario" disabled={!painel || baixando} onClick={() => void baixar()}>
            {baixando ? 'Gerando a planilha…' : 'Baixar planilha (Excel)'}
          </Botao>
          <Botao variante="secundario" disabled={!painel} onClick={() => window.print()}>Imprimir ou salvar em PDF</Botao>
        </div>
      </section>

      {erro && <Aviso tipo="erro">{erro}</Aviso>}
      {!painel && carregando && !erro && <p className="text-asfalto-suave">Carregando o painel…</p>}

      {painel && (
        <div className={`flex flex-col gap-8 transition-opacity ${carregando ? 'opacity-50' : ''}`} aria-busy={carregando}>
          <ResultadoDoPeriodo r={painel.resultado} />
          <Caixa p={painel} />

          <Quadro titulo="Frete e despesas por mês" nota="Viagens concluídas, pelo mês da chegada.">
            {painel.resultado.viagens === 0
              ? <Vazio />
              : <ColunasMensais meses={painel.mensal} />}
          </Quadro>

          <Quadro titulo="Despesas por categoria" nota="Das viagens concluídas no período.">
            {painel.porCategoria.length === 0
              ? <Vazio />
              : <BarrasOrdenadas cor={COR_DESPESAS} itens={painel.porCategoria.map((c) => ({
                  nome: NOME_CATEGORIA[c.categoria as Categoria] ?? c.categoria, valor: c.total }))} />}
          </Quadro>

          {painel.porCaminhao.length > 0 && (
            <Quadro titulo="Por caminhão" nota="Maior lucro primeiro.">
              <TabelaGrupos grupos={painel.porCaminhao} caminhao />
            </Quadro>
          )}
          {painel.porMotorista.length > 0 && (
            <Quadro titulo="Por motorista" nota="Maior lucro primeiro.">
              <TabelaGrupos grupos={painel.porMotorista} />
            </Quadro>
          )}

          {painel.viagens.length > 0 && (
            <Quadro titulo="Viagens concluídas" nota="Mais recentes primeiro.">
              <ul className="flex flex-col">
                {(todas ? painel.viagens : painel.viagens.slice(0, VIAGENS_NA_LISTA)).map((v) => (
                  <li key={v.id} className="border-t border-linha first:border-t-0">
                    <Link to={`/viagens/${v.id}`} className="flex flex-wrap items-baseline justify-between gap-x-4 gap-y-1 py-3 hover:bg-concreto">
                      <span>
                        <span className="font-semibold">{v.origem} → {v.destino}</span>
                        <span className="block text-sm text-asfalto-suave">
                          {formatarData(v.dataChegada)}, {v.placa}, {v.motorista}
                        </span>
                      </span>
                      <span className={`font-semibold tabular-nums ${v.lucro.startsWith('-') ? 'text-sinal' : ''}`}>
                        {formatarMoeda(v.lucro)}
                      </span>
                    </Link>
                  </li>
                ))}
              </ul>
              {!todas && painel.viagens.length > VIAGENS_NA_LISTA && (
                <Botao variante="secundario" className="mt-3 print:hidden" onClick={() => setTodas(true)}>
                  Mostrar as {painel.viagens.length} viagens
                </Botao>
              )}
            </Quadro>
          )}
        </div>
      )}
    </>
  )
}

function Quadro({ titulo, nota, children }: { titulo: string; nota?: string; children: React.ReactNode }) {
  return (
    <section className="flex flex-col gap-4 bg-superficie p-5 print:break-inside-avoid print:p-0">
      <div>
        <h2 className="text-xl font-bold">{titulo}</h2>
        {nota && <p className="text-sm text-asfalto-suave">{nota}</p>}
      </div>
      {children}
    </section>
  )
}

function Vazio() {
  return <p className="text-asfalto-suave">Nenhuma viagem concluída neste período e filtro.</p>
}

const vazio = (v: string | null, f: (t: string) => string) => (v === null ? '—' : f(v))

/** O número que abre o painel: o lucro. Prejuízo é dito com a palavra, não só com a cor. */
function ResultadoDoPeriodo({ r }: { r: Resultado }) {
  const prejuizo = r.lucro.startsWith('-')
  return (
    // Cartão-herói, como o de faturamento do Lavacar: valor grande em Sora, prejuízo em vermelho.
    <section className="flex flex-col gap-5 border-t-4 border-placa bg-superficie p-6 print:break-inside-avoid">
      <div>
        <h2 className="text-lg font-semibold text-asfalto-suave">{prejuizo ? 'Prejuízo operacional' : 'Lucro operacional'}</h2>
        <p className={`valor text-5xl font-semibold ${prejuizo ? 'text-sinal' : ''}`}>{formatarMoeda(r.lucro)}</p>
        <p className="mt-2 max-w-prose text-asfalto-suave">
          {r.viagens === 1 ? '1 viagem concluída' : `${r.viagens} viagens concluídas`}: frete de {formatarMoeda(r.frete)} menos
          {' '}{formatarMoeda(r.despesas)} em despesas.
        </p>
      </div>
      <dl className="grid grid-cols-2 gap-x-6 gap-y-4 sm:grid-cols-3">
        <Numero rotulo="Margem" valor={vazio(r.margemPercentual, (t) => `${formatarDecimal(t, 2)}%`)} />
        <Numero rotulo="KM rodados" valor={formatarDecimal(String(r.km), 0)} />
        <Numero rotulo="Frete por km" valor={vazio(r.fretePorKm, formatarMoeda)} />
        <Numero rotulo="Custo por km" valor={vazio(r.custoPorKm, formatarMoeda)} />
        <Numero rotulo="Consumo" valor={vazio(r.consumoKmPorLitro, (t) => `${formatarDecimal(t, 2)} km/L`)}
          ajuda="Só viagens com litros informados." />
      </dl>
    </section>
  )
}

function Numero({ rotulo, valor, ajuda }: { rotulo: string; valor: string; ajuda?: string }) {
  return (
    <div>
      <dt className="text-sm text-asfalto-suave">{rotulo}</dt>
      <dd className="valor text-2xl font-semibold">{valor}</dd>
      {ajuda && <dd className="text-xs text-asfalto-suave">{ajuda}</dd>}
    </div>
  )
}

/** Dinheiro que de fato entrou e saiu no período, e o que está fora do resultado (em aberto). */
function Caixa({ p }: { p: DadosPainel }) {
  const negativo = p.caixa.saldo.startsWith('-')
  return (
    <div className="grid gap-4 sm:grid-cols-2">
      <section className="flex flex-col gap-3 bg-superficie p-5 print:break-inside-avoid">
        <div>
          <h2 className="text-xl font-bold">Caixa do período</h2>
          <p className="text-sm text-asfalto-suave">Cada recebimento e despesa pela própria data, de qualquer viagem.</p>
        </div>
        <dl className="flex flex-col gap-2 tabular-nums">
          <Par rotulo="Recebido" valor={formatarMoeda(p.caixa.recebimentos)} />
          <Par rotulo="Pago em despesas" valor={formatarMoeda(p.caixa.despesasPagas)} />
          <Par rotulo={negativo ? 'Saldo (negativo)' : 'Saldo'} valor={formatarMoeda(p.caixa.saldo)} forte alerta={negativo} />
        </dl>
      </section>
      <section className="flex flex-col gap-3 bg-superficie p-5 print:break-inside-avoid">
        <div>
          <h2 className="text-xl font-bold">Em aberto hoje</h2>
          <p className="text-sm text-asfalto-suave">Fora do resultado: não depende do período.</p>
        </div>
        <dl className="flex flex-col gap-2 tabular-nums">
          <Par rotulo="A receber dos clientes" valor={formatarMoeda(p.aReceberGeral)} forte />
          <Par rotulo={p.emAndamento.viagens === 1 ? '1 viagem em andamento' : `${p.emAndamento.viagens} viagens em andamento`}
            valor={formatarMoeda(p.emAndamento.frete)} />
          <Par rotulo={p.planejadas.viagens === 1 ? '1 viagem planejada' : `${p.planejadas.viagens} viagens planejadas`}
            valor={formatarMoeda(p.planejadas.frete)} />
        </dl>
      </section>
    </div>
  )
}

function Par({ rotulo, valor, forte = false, alerta = false }: { rotulo: string; valor: string; forte?: boolean; alerta?: boolean }) {
  return (
    <div className={`flex items-baseline justify-between gap-4 ${forte ? 'border-t border-linha pt-2' : ''}`}>
      <dt className="text-asfalto-suave">{rotulo}</dt>
      <dd className={`valor whitespace-nowrap ${forte ? 'text-xl font-semibold' : 'font-semibold'} ${alerta ? 'text-sinal' : ''}`}>{valor}</dd>
    </div>
  )
}

/** Vários números por linha: aqui a forma certa é tabela (a primeira coluna fica presa ao rolar no celular). */
function TabelaGrupos({ grupos, caminhao = false }: { grupos: Grupo[]; caminhao?: boolean }) {
  const colunas = ['Viagens', 'KM', 'Frete', 'Despesas', 'Lucro', 'Margem', 'Custo/km', ...(caminhao ? ['Consumo'] : [])]
  return (
    <div className="-mx-5 overflow-x-auto px-5 print:mx-0 print:px-0">
      <table className="w-full min-w-[40rem] whitespace-nowrap text-left tabular-nums">
        <thead className="text-sm text-asfalto-suave">
          <tr>
            <th className="sticky left-0 bg-superficie py-2 pr-4 font-semibold">{caminhao ? 'Caminhão' : 'Motorista'}</th>
            {colunas.map((c) => <th key={c} className="py-2 pl-4 text-right font-semibold">{c}</th>)}
          </tr>
        </thead>
        <tbody>
          {grupos.map((g) => {
            const r = g.resultado
            return (
              <tr key={g.id} className="border-t border-linha">
                <th scope="row" className="sticky left-0 bg-superficie py-2 pr-4 font-normal">
                  {caminhao ? <Placa placa={g.nome} /> : g.nome}
                </th>
                <td className="py-2 pl-4 text-right">{r.viagens}</td>
                <td className="py-2 pl-4 text-right">{formatarDecimal(String(r.km), 0)}</td>
                <td className="py-2 pl-4 text-right">{formatarMoeda(r.frete)}</td>
                <td className="py-2 pl-4 text-right">{formatarMoeda(r.despesas)}</td>
                <td className={`py-2 pl-4 text-right font-semibold ${r.lucro.startsWith('-') ? 'text-sinal' : ''}`}>{formatarMoeda(r.lucro)}</td>
                <td className="py-2 pl-4 text-right">{vazio(r.margemPercentual, (t) => `${formatarDecimal(t, 2)}%`)}</td>
                <td className="py-2 pl-4 text-right">{vazio(r.custoPorKm, formatarMoeda)}</td>
                {caminhao && <td className="py-2 pl-4 text-right">{vazio(r.consumoKmPorLitro, (t) => `${formatarDecimal(t, 2)} km/L`)}</td>}
              </tr>
            )
          })}
        </tbody>
      </table>
    </div>
  )
}
