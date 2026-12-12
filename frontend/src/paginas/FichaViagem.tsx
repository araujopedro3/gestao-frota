import { useCallback, useMemo, useState, type FormEvent } from 'react'
import { Link, useLocation, useParams } from 'react-router'
import {
  FormDespesa, FormMotivo, LinhaFinanceira, ListaDespesas, SeloPendente, type Concluir,
} from '../componentes/Lancamentos.tsx'
import { AnexosDoLancamento, AvisoDosAnexos } from '../componentes/Anexos.tsx'
import { useAnexosDaViagem } from '../componentes/useAnexosDaViagem.ts'
import { LembreteDeFinalizacao } from '../componentes/LembreteDeFinalizacao.tsx'
import { CamposDeDetalhes, DetalhesNaFicha } from '../componentes/DetalhesDaViagem.tsx'
import { detalhesIniciais, detalhesParaApi, type FormDetalhes } from '../servicos/detalhesViagem.ts'
import { Placa } from '../componentes/Placa.tsx'
import { CampoCidade } from '../componentes/CampoCidade.tsx'
import { Aviso, Avisos, Botao, CLASSE_BOTAO_LINK, Campo, CampoKm, CampoNumero, Dado, Selecao, Texto } from '../componentes/ui.tsx'
import { useExecucao } from '../componentes/useExecucao.ts'
import { useLocal, useSincronizacao } from '../dados-locais/contexto.ts'
import { useEnviar, useFrota } from '../dados-locais/useFrota.ts'
import { despesasComFila, historicoComFila } from '../dados-locais/visao.ts'
import {
  camposAlterados, camposDaViagem, caminhoesComFila, recebimentosComFila, viagensDoGestor, type ViagemGestorLocal,
} from '../dados-locais/visaoGestor.ts'
import { consumoDaViagem, indicadores, somar } from '../servicos/financas.ts'
import {
  formatarData, formatarDataHora, formatarDecimal, formatarDigitado, formatarMoeda, lerKm, referenciaKm,
} from '../servicos/formato.ts'
import {
  COR_STATUS, NOME_EVENTO, NOME_FORMA, NOME_STATUS, TEXTO_AVISO, hojeIso, paraDecimalDaApi,
  type Despesa, type Forma, type ViagemGestor,
} from '../servicos/operacao.ts'

/** Nome curto dos avisos no histórico do gestor (o motorista não recebe os detalhes). */
const NOME_AVISO: Record<string, string> = {
  KM_DIVERGENTE: 'KM diferente do esperado', PESO_ACIMA_DA_CAPACIDADE: 'peso acima da capacidade',
}

type Painel = null | 'iniciar' | 'finalizar' | 'editar' | 'cancelar' | 'corrigirKm' | 'despesa' | 'recebimento'

/**
 * Ficha completa da viagem para o gestor (§6: só o gestor vê frete, recebimentos e resultado). Desde a Fase 6 lê
 * do aparelho e grava pela fila: funciona sem internet, e o que ainda não foi enviado aparece marcado.
 */
export default function FichaViagem() {
  const { id = '' } = useParams()
  const local = useLocation()
  const { banco } = useSincronizacao()
  const enviar = useEnviar()
  const frota = useFrota()
  const eventos = useLocal(() => banco.historico.where('viagemId').equals(id).toArray(), [banco, id])
  const [avisos, setAvisos] = useState<string[]>((local.state as { avisos?: string[] } | null)?.avisos ?? [])
  const [painel, setPainel] = useState<Painel>(null)
  const anexos = useAnexosDaViagem(id)

  const v = useMemo(() => (frota ? viagensDoGestor(frota).find((x) => x.id === id) : undefined), [frota, id])

  /** Depois de cada ação: fecha o painel e mostra os avisos. A tela se atualiza sozinha pelo banco local. */
  const concluir = useCallback((novosAvisos: string[] = []) => {
    setPainel(null)
    setAvisos(novosAvisos)
  }, [])

  if (!frota) return <p className="text-asfalto-suave">Carregando…</p>
  if (!v) {
    return (
      <>
        <Link to="/viagens" className="font-semibold underline underline-offset-4">Voltar às viagens</Link>
        <Aviso tipo="atencao">
          Esta viagem não está neste aparelho. Se foi criada agora em outro aparelho, toque em Sincronizar agora.
        </Aviso>
      </>
    )
  }
  const despesas = despesasComFila(v.id, frota.despesas, frota.fila)
  const recebimentos = recebimentosComFila(v.id, frota.recebimentos, frota.fila)
  const historico = historicoComFila(v.id, eventos ?? [], frota.fila)

  const encerrada = v.status === 'CONCLUIDA' || v.status === 'CANCELADA'
  const pessoas = frota.usuarios.map((u) => ({ id: u.id, nome: u.nome, ativo: u.situacao === 'ATIVO' }))
  const nomes = new Map(pessoas.map((p) => [p.id, p.nome]))
  const km = v.kmInicial !== null && v.kmFinal !== null ? v.kmFinal - v.kmInicial : null
  const litros = despesas.filter((d) => !d.cancelada && d.litros).map((d) => d.litros as string)
  const ind = indicadores(v.valorFrete, v.totalDespesas, km, v.pesoKg, litros.length ? somar(litros, 3) : null)
  const aReceber = indicadores(v.valorFrete, v.totalRecebido, null, null, null).lucro
  const abrir = (p: Painel) => setPainel(painel === p ? null : p)

  return (
    <>
      <Link to="/viagens" className="font-semibold underline underline-offset-4">Voltar às viagens</Link>
      <header className="flex flex-col gap-2">
        <div className="flex flex-wrap items-start justify-between gap-2">
          <h1 className="text-3xl font-bold">{v.origem} → {v.destino}</h1>
          <span className={`rounded-full px-3 py-1 font-semibold ${COR_STATUS[v.status]}`}>{NOME_STATUS[v.status]}</span>
        </div>
        <div className="flex flex-wrap items-center gap-3">
          <Placa placa={v.caminhao.placa} />
          <span className="text-lg">{v.motorista.nome}</span>
          {v.pendente && <SeloPendente />}
        </div>
      </header>
      <Avisos avisos={avisos} textos={TEXTO_AVISO} />
      {v.motivoCancelamento && <Aviso tipo="atencao">Cancelada: {v.motivoCancelamento}</Aviso>}

      {/* Cartão de resultado como o "faturamento" do Lavacar: destaque azul no topo, lucro em verde e prejuízo em vermelho. */}
      <section aria-labelledby="t-resultado" className="border-t-4 border-placa bg-superficie p-5">
        <h2 id="t-resultado" className="sr-only">Resultado financeiro</h2>
        <dl className="grid grid-cols-2 gap-4 sm:grid-cols-3">
          <Dado rotulo="Frete">{formatarMoeda(v.valorFrete)}</Dado>
          <Dado rotulo="Despesas">{formatarMoeda(v.totalDespesas)}</Dado>
          <Dado rotulo={ind.lucro.startsWith('-') ? 'Prejuízo' : 'Lucro'}>
            <span className={`whitespace-nowrap text-xl sm:text-2xl ${ind.lucro.startsWith('-') ? 'text-sinal' : 'text-verde'}`}>{formatarMoeda(ind.lucro)}</span>
          </Dado>
          <Dado rotulo="Margem">{ind.margemPercentual ? `${formatarDecimal(ind.margemPercentual, 2)}%` : '—'}</Dado>
          <Dado rotulo="Recebido">{formatarMoeda(v.totalRecebido)}</Dado>
          <Dado rotulo="A receber">{formatarMoeda(aReceber)}</Dado>
          <Dado rotulo="Frete por km">{ind.fretePorKm ? formatarMoeda(ind.fretePorKm) : '—'}</Dado>
          <Dado rotulo="Custo por km">{ind.custoPorKm ? formatarMoeda(ind.custoPorKm) : '—'}</Dado>
          <Dado rotulo="Frete por tonelada">{ind.fretePorTonelada ? formatarMoeda(ind.fretePorTonelada) : '—'}</Dado>
          <Dado rotulo="Consumo">{consumoDaViagem(v, despesas)}</Dado>
        </dl>
      </section>

      <section aria-labelledby="t-dados" className="bg-superficie p-4">
        <h2 id="t-dados" className="mb-3 text-xl font-semibold">Dados da viagem</h2>
        <dl className="grid grid-cols-2 gap-4 sm:grid-cols-3">
          <Dado rotulo="Cliente">{v.cliente ?? '—'}</Dado>
          <Dado rotulo="Carga">{v.carga ?? '—'}</Dado>
          <Dado rotulo="Peso">{v.pesoKg ? `${formatarDecimal(v.pesoKg, 0)} kg` : '—'}</Dado>
          <Dado rotulo="Saída">{v.dataSaida ? formatarData(v.dataSaida) : '—'}</Dado>
          <Dado rotulo="Chegada">{v.dataChegada ? formatarData(v.dataChegada) : '—'}</Dado>
          <Dado rotulo="Km rodados">{km !== null ? formatarDecimal(String(km), 0) : '—'}</Dado>
          <Dado rotulo="KM inicial">{v.kmInicial !== null ? formatarDecimal(String(v.kmInicial), 0) : '—'}</Dado>
          <Dado rotulo="KM final">{v.kmFinal !== null ? formatarDecimal(String(v.kmFinal), 0) : '—'}</Dado>
        </dl>
        <DetalhesNaFicha d={v} valores={v} />
        {v.observacoes && <p className="mt-3 max-w-prose">{v.observacoes}</p>}
        {v.observacoesFinalizacao && (
          <p className="mt-3 max-w-prose"><span className="font-semibold">Na chegada: </span>{v.observacoesFinalizacao}</p>
        )}
      </section>

      {v.alertas.map((a) => (
        <Aviso key={a.id} tipo="atencao">
          <p>
            KM informado {formatarDecimal(String(a.kmInformado), 0)}, esperado{' '}
            {a.kmEsperado !== null ? formatarDecimal(String(a.kmEsperado), 0) : 'sem referência'}.
          </p>
          <FormMotivo titulo="Aceitar divergência" botao="Aceitar divergência" compacto campo="justificativa"
            ajuda="Ex.: painel do caminhão trocado. O KM não muda." aoConcluir={concluir}
            aoEnviar={(justificativa) => enviar({ tipo: 'ACEITAR_DIVERGENCIA_KM', viagemId: v.id, registroId: a.id,
              justificativa })} />
        </Aviso>
      ))}

      <div className="flex flex-wrap gap-2">
        {v.status === 'PLANEJADA' && <Botao onClick={() => abrir('iniciar')}>Iniciar pelo motorista</Botao>}
        {v.status === 'EM_ANDAMENTO' && <Botao onClick={() => abrir('finalizar')}>Finalizar pelo motorista</Botao>}
        {v.status !== 'CANCELADA' && <Botao variante="secundario" onClick={() => abrir('editar')}>Editar</Botao>}
        {v.kmInicial !== null && <Botao variante="secundario" onClick={() => abrir('corrigirKm')}>Corrigir KM</Botao>}
        {v.status === 'CONCLUIDA' && (
          <Link to={`/viagens/${v.id}/comprovante`} className={CLASSE_BOTAO_LINK}>Comprovante (PDF e Excel)</Link>
        )}
        {!encerrada && <Botao variante="perigo" onClick={() => abrir('cancelar')}>Cancelar viagem</Botao>}
      </div>

      {(painel === 'iniciar' || painel === 'finalizar') && (
        <FormTransicao viagem={v} tipo={painel} despesas={despesas} aoConcluir={concluir} aoFechar={() => setPainel(null)} />
      )}
      {painel === 'editar' && <FormEditar viagem={v} aoConcluir={concluir} aoFechar={() => setPainel(null)} />}
      {painel === 'corrigirKm' && <FormCorrigirKm viagem={v} aoConcluir={concluir} aoFechar={() => setPainel(null)} />}
      {painel === 'cancelar' && (
        <FormMotivo titulo="Cancelar viagem" ajuda="As despesas e recebimentos já lançados continuam registrados."
          botao="Cancelar viagem" perigo aoEnviar={(motivo) => enviar({ tipo: 'CANCELAR_VIAGEM', viagemId: v.id, motivo })}
          aoConcluir={concluir} aoFechar={() => setPainel(null)} />
      )}

      <section aria-labelledby="t-despesas" className="flex flex-col gap-3">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <h2 id="t-despesas" className="text-2xl font-semibold">Despesas</h2>
          {v.status !== 'PLANEJADA' && <Botao variante="secundario" onClick={() => abrir('despesa')}>Lançar despesa</Botao>}
        </div>
        {painel === 'despesa' && (
          <FormDespesa pedirJustificativa={encerrada} aoConcluir={concluir} aoFechar={() => setPainel(null)}
            pessoas={pessoas} aoSalvar={(d) => enviar({ tipo: 'REGISTRAR_DESPESA', viagemId: v.id, ...d })} />
        )}
        <ListaDespesas despesas={despesas} aoMudar={concluir}
          responsavel={(d) => `Responsável: ${d.responsavelId ? nomes.get(d.responsavelId) ?? 'usuário não encontrado' : 'a definir'}`}
          definirResponsavel={{ pessoas, pedirJustificativa: encerrada,
            aoDefinir: (d, novo, justificativa) => enviar({ tipo: 'CORRIGIR_DESPESA', viagemId: v.id, despesaId: d.id,
              campos: { responsavelId: { base: d.responsavelId ?? null, novo } },
              ...(justificativa ? { justificativa } : {}) }) }}
          cancelar={(d, motivo) => enviar({ tipo: 'CANCELAR_DESPESA', viagemId: v.id, despesaId: d.id, motivo })}
          extra={(d) => (
            <AnexosDoLancamento anexos={anexos} alvo="DESPESA" alvoId={d.id} pendente={d.pendente}
              podeAnexar={!d.cancelada} podeRemover={() => true} />
          )} />
        <AvisoDosAnexos anexos={anexos} />
      </section>

      <section aria-labelledby="t-recebimentos" className="flex flex-col gap-3">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <h2 id="t-recebimentos" className="text-2xl font-semibold">Recebimentos</h2>
          {v.status !== 'CANCELADA' && (
            <Botao variante="secundario" onClick={() => abrir('recebimento')}>Registrar recebimento</Botao>
          )}
        </div>
        {painel === 'recebimento' && (
          <FormRecebimento viagemId={v.id} aoConcluir={concluir} aoFechar={() => setPainel(null)} />
        )}
        {recebimentos.length === 0 && <p className="text-asfalto-suave">Nada recebido ainda.</p>}
        <ul className="flex flex-col gap-2">
          {recebimentos.map((r) => (
            <LinhaFinanceira key={r.id} anulada={r.estornado} valor={r.valor} pendente={r.pendente}
              titulo={`${NOME_FORMA[r.forma]}, ${formatarData(r.data)}`} descricao={r.descricao}
              motivo={r.motivoEstorno ? `Estornado: ${r.motivoEstorno}` : null}>
              {!r.estornado && (
                <FormMotivo titulo="Estornar" botao="Estornar" perigo compacto aoConcluir={concluir}
                  aoEnviar={(motivo) => enviar({ tipo: 'ESTORNAR_RECEBIMENTO', viagemId: v.id, recebimentoId: r.id, motivo })} />
              )}
              <AnexosDoLancamento anexos={anexos} alvo="RECEBIMENTO" alvoId={r.id} pendente={r.pendente}
                podeAnexar={!r.estornado} podeRemover={() => true} />
            </LinhaFinanceira>
          ))}
        </ul>
      </section>

      <section aria-labelledby="t-historico" className="flex flex-col gap-3">
        <h2 id="t-historico" className="text-2xl font-semibold">Histórico</h2>
        <ol className="flex flex-col gap-2 border-l-4 border-linha pl-4">
          {historico.map((h) => (
            <li key={h.id}>
              <p className="font-semibold">
                {NOME_EVENTO[h.evento] ?? h.evento}
                {h.evento === 'AVISO' && typeof h.detalhes?.aviso === 'string' && `: ${NOME_AVISO[h.detalhes.aviso] ?? h.detalhes.aviso}`}
              </p>
              <p className="text-sm text-asfalto-suave">
                {h.pendente ? 'Neste aparelho, aguardando envio' : h.usuario?.nome}, {formatarDataHora(h.ocorridoEm)}
                {typeof h.detalhes?.justificativa === 'string' && `. ${h.detalhes.justificativa}`}
                {typeof h.detalhes?.motivo === 'string' && `. ${h.detalhes.motivo}`}
              </p>
            </li>
          ))}
        </ol>
      </section>
    </>
  )
}

// ---------------------------------------------------------------- formulários só do gestor

function FormTransicao({ viagem, tipo, despesas, aoConcluir, aoFechar }: {
  viagem: ViagemGestor; tipo: 'iniciar' | 'finalizar'; despesas: Despesa[]; aoConcluir: Concluir; aoFechar: () => void
}) {
  const [km, setKm] = useState('')
  const [data, setData] = useState(hojeIso())
  const [justificativa, setJustificativa] = useState('')
  const [observacao, setObservacao] = useState('')
  const { erro, ocupado, executar } = useExecucao()
  const enviar = useEnviar()
  return (
    <form className="flex flex-col gap-4 bg-superficie p-4" onSubmit={(e) => {
      e.preventDefault()
      void executar(async () => {
        const numero = lerKm(km)
        if (numero === null) throw new Error('Informe o KM do painel.')
        if (data > hojeIso()) throw new Error('A data não pode ser depois de hoje.')
        aoConcluir(await enviar(tipo === 'iniciar'
          ? { tipo: 'INICIAR_VIAGEM', viagemId: viagem.id, km: numero, data, justificativa }
          : { tipo: 'FINALIZAR_VIAGEM', viagemId: viagem.id, km: numero, data, justificativa, observacao }))
      })
    }}>
      <h3 className="text-xl font-semibold">{tipo === 'iniciar' ? 'Iniciar' : 'Finalizar'} em nome de {viagem.motorista.nome}</h3>
      <div className="grid gap-4 sm:grid-cols-2">
        <CampoKm rotulo={tipo === 'iniciar' ? 'KM na saída' : 'KM na chegada'} value={km}
          onChange={(e) => setKm(e.target.value)} required
          placeholder={referenciaKm(tipo === 'iniciar' ? viagem.caminhao.ultimaKm : viagem.kmInicial)}
          ajuda={tipo === 'iniciar' && viagem.caminhao.ultimaKm != null ? 'Em cinza, o último KM registrado deste caminhão.' : undefined} />
        <Campo rotulo={tipo === 'iniciar' ? 'Data de saída' : 'Data de chegada'} type="date" value={data}
          max={hojeIso()} onChange={(e) => setData(e.target.value)} required />
      </div>
      <Texto rotulo="Justificativa" value={justificativa} required minLength={5}
        onChange={(e) => setJustificativa(e.target.value)} ajuda="Ex.: motorista ligou da estrada, sem internet." />
      {tipo === 'finalizar' && (
        <>
          <Texto rotulo="Observações da chegada" opcional maxLength={1000} value={observacao}
            onChange={(e) => setObservacao(e.target.value)} ajuda="O que o motorista contou sobre a chegada." />
          <LembreteDeFinalizacao despesas={despesas} quem="gestor" />
        </>
      )}
      {erro && <Aviso tipo="erro">{erro}</Aviso>}
      <div className="flex flex-wrap gap-2">
        <Botao type="submit" variante="destaque" disabled={ocupado}>{tipo === 'iniciar' ? 'Iniciar viagem' : 'Finalizar viagem'}</Botao>
        <Botao variante="secundario" onClick={aoFechar}>Voltar</Botao>
      </div>
    </form>
  )
}

function FormCorrigirKm({ viagem, aoConcluir, aoFechar }: { viagem: ViagemGestor; aoConcluir: Concluir; aoFechar: () => void }) {
  const [inicial, setInicial] = useState(formatarDigitado(String(viagem.kmInicial ?? ''), 0))
  const [final, setFinal] = useState(formatarDigitado(String(viagem.kmFinal ?? ''), 0))
  const [justificativa, setJustificativa] = useState('')
  const { erro, ocupado, executar } = useExecucao()
  const enviar = useEnviar()
  const numero = (t: string) => { const k = lerKm(t); return k === null ? null : String(k) }
  return (
    <form className="flex flex-col gap-4 bg-superficie p-4" onSubmit={(e) => {
      e.preventDefault()
      const antes = camposDaViagem(viagem)
      const campos = camposAlterados({ kmInicial: antes.kmInicial, kmFinal: antes.kmFinal },
        { kmInicial: numero(inicial), ...(viagem.kmFinal !== null ? { kmFinal: numero(final) } : {}) })
      void executar(async () => {
        if (Object.keys(campos).length === 0) { aoConcluir(); return }
        aoConcluir(await enviar({ tipo: 'ALTERAR_VIAGEM', viagemId: viagem.id, campos, justificativa }))
      })
    }}>
      <h3 className="text-xl font-semibold">Corrigir KM</h3>
      <div className="grid gap-4 sm:grid-cols-2">
        <CampoKm rotulo="KM inicial" value={inicial} onChange={(e) => setInicial(e.target.value)} />
        {viagem.kmFinal !== null && (
          <CampoKm rotulo="KM final" value={final} onChange={(e) => setFinal(e.target.value)} />
        )}
      </div>
      <Texto rotulo="Justificativa" value={justificativa} required minLength={5}
        onChange={(e) => setJustificativa(e.target.value)} ajuda="Fica registrada. Os alertas de KM desta viagem são fechados." />
      {erro && <Aviso tipo="erro">{erro}</Aviso>}
      <div className="flex flex-wrap gap-2">
        <Botao type="submit" disabled={ocupado}>Corrigir KM</Botao>
        <Botao variante="secundario" onClick={aoFechar}>Voltar</Botao>
      </div>
    </form>
  )
}

function FormEditar({ viagem: v, aoConcluir, aoFechar }: { viagem: ViagemGestorLocal; aoConcluir: Concluir; aoFechar: () => void }) {
  const [f, setF] = useState({
    cliente: v.cliente ?? '', origem: v.origem, destino: v.destino, carga: v.carga ?? '',
    pesoKg: v.pesoKg ? formatarDecimal(v.pesoKg, 2).replace(/,00$/, '') : '', observacoes: v.observacoes ?? '',
    valorFrete: formatarDecimal(v.valorFrete, 2), motoristaId: v.motorista.id, caminhaoId: v.caminhao.id,
    justificativa: '',
  })
  const [detalhes, setDetalhes] = useState<FormDetalhes>(() => detalhesIniciais(v))
  const frota = useFrota()
  const enviar = useEnviar()
  const motoristas = (frota?.usuarios ?? []).filter((x) => x.papel === 'MOTORISTA' && x.situacao === 'ATIVO')
  const caminhoes = caminhoesComFila(frota?.caminhoes ?? [], frota?.fila ?? [])
    .filter((x) => x.ativo || x.id === v.caminhao.id)
  const { erro, ocupado, executar } = useExecucao()
  const [erroLocal, setErroLocal] = useState<string | null>(null)
  const concluida = v.status === 'CONCLUIDA'

  const campo = (nome: keyof typeof f) => ({
    value: f[nome],
    onChange: (e: { target: { value: string } }) => setF((x) => ({ ...x, [nome]: e.target.value })),
  })
  const trocaPessoaOuCaminhao = f.motoristaId !== v.motorista.id || f.caminhaoId !== v.caminhao.id

  function salvar(e: FormEvent) {
    e.preventDefault()
    const valorFrete = paraDecimalDaApi(f.valorFrete)
    const pesoKg = f.pesoKg ? paraDecimalDaApi(f.pesoKg) : null
    if (!valorFrete || (f.pesoKg && !pesoKg)) { setErroLocal('Confira o frete e o peso.'); return }
    const extras = detalhesParaApi(detalhes)
    if ('erro' in extras) { setErroLocal(extras.erro); return }
    setErroLocal(null)
    // Só os campos mudados, cada um com o valor que estava na tela (base): se outro aparelho mudou OUTRO campo
    // enquanto este estava sem conexão, as duas mudanças ficam; no MESMO campo, vira conflito para decidir.
    // Vazio vai como null: "" ≠ null contaria como alteração.
    const campos = camposAlterados(camposDaViagem(v), {
      cliente: f.cliente.trim() || null, origem: f.origem.trim(), destino: f.destino.trim(),
      carga: f.carga.trim() || null, pesoKg, observacoes: f.observacoes.trim() || null, valorFrete,
      motoristaId: f.motoristaId, caminhaoId: f.caminhaoId, ...extras.campos,
    })
    void executar(async () => {
      if (Object.keys(campos).length === 0) { aoConcluir(); return }
      aoConcluir(await enviar({ tipo: 'ALTERAR_VIAGEM', viagemId: v.id, campos, justificativa: f.justificativa || null }))
    })
  }

  return (
    <form onSubmit={salvar} className="flex flex-col gap-4 bg-superficie p-4">
      <h3 className="text-xl font-semibold">Editar viagem</h3>
      <div className="grid gap-4 sm:grid-cols-2">
        <CampoCidade rotulo="Origem" required {...campo('origem')} />
        <CampoCidade rotulo="Destino" required {...campo('destino')} />
        <Campo rotulo="Cliente" required {...campo('cliente')} />
        <Campo rotulo="Carga" opcional {...campo('carga')} />
        <CampoNumero rotulo="Peso (kg)" casas={2} opcional {...campo('pesoKg')} />
        <CampoNumero rotulo="Frete (R$)" casas={2} required {...campo('valorFrete')}
          ajuda="Não pode ficar abaixo do que já foi recebido." />
        {!concluida && (
          <>
            <Selecao rotulo="Motorista" {...campo('motoristaId')}>
              <option value={v.motorista.id}>{v.motorista.nome}</option>
              {motoristas.filter((m) => m.id !== v.motorista.id).map((m) => <option key={m.id} value={m.id}>{m.nome}</option>)}
            </Selecao>
            <Selecao rotulo="Caminhão" {...campo('caminhaoId')}>
              {caminhoes.map((c) => <option key={c.id} value={c.id}>{c.placa}, {c.modelo}</option>)}
            </Selecao>
          </>
        )}
      </div>
      <CamposDeDetalhes f={detalhes} mudar={(nome, valor) => setDetalhes((x) => ({ ...x, [nome]: valor }))} />
      <Texto rotulo="Observações" opcional {...campo('observacoes')} />
      {(trocaPessoaOuCaminhao || concluida) && (
        <Texto rotulo="Justificativa" {...campo('justificativa')} required={v.status === 'EM_ANDAMENTO' && trocaPessoaOuCaminhao}
          opcional={!(v.status === 'EM_ANDAMENTO' && trocaPessoaOuCaminhao)}
          ajuda={v.status === 'EM_ANDAMENTO' ? 'Obrigatória para trocar motorista ou caminhão com a viagem em andamento.' : undefined} />
      )}
      {(erroLocal ?? erro) && <Aviso tipo="erro">{erroLocal ?? erro}</Aviso>}
      <div className="flex flex-wrap gap-2">
        <Botao type="submit" disabled={ocupado}>Salvar alterações</Botao>
        <Botao variante="secundario" onClick={aoFechar}>Voltar</Botao>
      </div>
    </form>
  )
}

function FormRecebimento({ viagemId, aoConcluir, aoFechar }: { viagemId: string; aoConcluir: Concluir; aoFechar: () => void }) {
  const [valor, setValor] = useState('')
  const [forma, setForma] = useState<Forma>('PIX')
  const [data, setData] = useState(hojeIso())
  const [descricao, setDescricao] = useState('')
  const { erro, ocupado, executar } = useExecucao()
  const enviar = useEnviar()
  const [erroLocal, setErroLocal] = useState<string | null>(null)
  return (
    <form className="flex flex-col gap-4 bg-superficie p-4" onSubmit={(e) => {
      e.preventDefault()
      const v = paraDecimalDaApi(valor)
      if (!v) { setErroLocal('Valor: informe em reais, por exemplo 5.000,00.'); return }
      setErroLocal(null)
      void executar(async () => {
        aoConcluir(await enviar({ tipo: 'REGISTRAR_RECEBIMENTO', viagemId, valor: v, forma, data,
          descricao: descricao || null }))
      })
    }}>
      <div className="grid gap-4 sm:grid-cols-3">
        <CampoNumero rotulo="Valor (R$)" casas={2} value={valor} onChange={(e) => setValor(e.target.value)} required />
        <Selecao rotulo="Forma" value={forma} onChange={(e) => setForma(e.target.value as Forma)}>
          {(Object.keys(NOME_FORMA) as Forma[]).map((x) => <option key={x} value={x}>{NOME_FORMA[x]}</option>)}
        </Selecao>
        <Campo rotulo="Data" type="date" value={data} onChange={(e) => setData(e.target.value)} required />
      </div>
      <Campo rotulo="Descrição" value={descricao} onChange={(e) => setDescricao(e.target.value)} opcional ajuda="Ex.: adiantamento." />
      {(erroLocal ?? erro) && <Aviso tipo="erro">{erroLocal ?? erro}</Aviso>}
      <div className="flex flex-wrap gap-2">
        <Botao type="submit" disabled={ocupado}>Registrar recebimento</Botao>
        <Botao variante="secundario" onClick={aoFechar}>Voltar</Botao>
      </div>
    </form>
  )
}
