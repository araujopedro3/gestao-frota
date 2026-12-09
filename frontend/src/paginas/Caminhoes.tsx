import { useMemo, useState, type FormEvent } from 'react'
import { SeloPendente } from '../componentes/Lancamentos.tsx'
import { Placa } from '../componentes/Placa.tsx'
import { Aviso, Avisos, Botao, Campo, CampoNumero } from '../componentes/ui.tsx'
import { useEnviar, useFrota } from '../dados-locais/useFrota.ts'
import { caminhoesComFila, camposAlterados, type CaminhaoLocal } from '../dados-locais/visaoGestor.ts'
import { api } from '../servicos/api.ts'
import { formatarDataHora, formatarDecimal } from '../servicos/formato.ts'
import { TEXTO_AVISO, paraDecimalDaApi, type LeituraKm } from '../servicos/operacao.ts'

/**
 * Cadastro de caminhões (C1–C5). A placa aparece como numa placa de verdade: é por ela que todo mundo fala.
 * Desde a Fase 6 lê do aparelho e grava pela fila; só as leituras de KM continuam pedindo internet.
 */
export default function Caminhoes() {
  const frota = useFrota()
  const lista = useMemo(() => (frota ? caminhoesComFila(frota.caminhoes, frota.fila) : null), [frota])
  const [novo, setNovo] = useState(false)
  const [avisos, setAvisos] = useState<string[]>([])
  const recarregar = (a: string[] = []) => setAvisos(a)

  return (
    <>
      <div className="flex flex-wrap items-center justify-between gap-3">
        <h1 className="text-3xl font-bold">Caminhões</h1>
        {!novo && <Botao onClick={() => setNovo(true)}>Cadastrar caminhão</Botao>}
      </div>
      {novo && (
        <FormCaminhao aoTerminar={(salvou, a) => { setNovo(false); if (salvou) recarregar(a) }} />
      )}
      <Avisos avisos={avisos} textos={TEXTO_AVISO} />
      {lista === null && <p className="text-asfalto-suave">Carregando…</p>}
      {lista?.length === 0 && <p className="text-asfalto-suave">Nenhum caminhão cadastrado. Comece pelo primeiro.</p>}
      <ul className="flex flex-col gap-3">
        {lista?.map((c) => <LinhaCaminhao key={c.id} caminhao={c} aoMudar={recarregar} />)}
      </ul>
    </>
  )
}

function LinhaCaminhao({ caminhao: c, aoMudar }: { caminhao: CaminhaoLocal; aoMudar: (avisos?: string[]) => void }) {
  const enviar = useEnviar()
  const [painel, setPainel] = useState<null | 'editar' | 'km'>(null)
  const [leituras, setLeituras] = useState<LeituraKm[] | null>(null)
  const [erro, setErro] = useState<string | null>(null)
  const [ocupado, setOcupado] = useState(false)

  async function executar(acao: () => Promise<unknown>) {
    setErro(null)
    setOcupado(true)
    try {
      await acao()
    } catch (e) {
      setErro(e instanceof Error ? e.message : 'A ação falhou.')
    } finally {
      setOcupado(false)
    }
  }

  function abrirKm() {
    if (painel === 'km') { setPainel(null); return }
    setPainel('km')
    // Consulta só online: as leituras de KM não são guardadas no aparelho.
    void executar(async () => {
      try {
        setLeituras(await api<LeituraKm[]>('GET', `/gestor/caminhoes/${c.id}/registros-km`))
      } catch (e) {
        throw new Error(e instanceof Error && 'status' in e && e.status === 0
          ? 'As leituras de KM precisam de internet. Tente de novo com conexão.' : (e as Error).message)
      }
    })
  }

  return (
    <li className={`border-l-8 bg-superficie px-4 py-4 ${c.ativo ? 'border-placa' : 'border-linha'}`}>
      <div className="flex flex-wrap items-start justify-between gap-3">
        <div className="flex flex-col gap-1">
          <Placa placa={c.placa} apagada={!c.ativo} />
          <p className="text-lg font-semibold">{c.modelo}, {c.ano}</p>
          <p className="text-asfalto-suave">
            Capacidade {formatarDecimal(c.capacidadeKg, 0)} kg
            {c.ultimaKmConhecida !== null && `, último KM ${formatarDecimal(String(c.ultimaKmConhecida), 0)}`}
          </p>
        </div>
        <div className="flex flex-wrap gap-2">
          {c.pendente && <SeloPendente />}
          {!c.ativo && <span className="rounded bg-linha px-2 py-1 text-sm font-semibold">Inativo</span>}
        </div>
      </div>
      <div className="mt-4 flex flex-wrap gap-2">
        <Botao variante="secundario" onClick={() => setPainel(painel === 'editar' ? null : 'editar')}>Editar</Botao>
        <Botao variante="secundario" onClick={abrirKm}>Leituras de KM</Botao>
        {c.ativo
          ? <Botao variante="perigo" disabled={ocupado}
              onClick={() => void executar(async () => aoMudar(await enviar({ tipo: 'DESATIVAR_CAMINHAO', caminhaoId: c.id })))}>
              Desativar
            </Botao>
          : <Botao disabled={ocupado}
              onClick={() => void executar(async () => aoMudar(await enviar({ tipo: 'REATIVAR_CAMINHAO', caminhaoId: c.id })))}>
              Reativar
            </Botao>}
      </div>
      {erro && <div className="mt-4"><Aviso tipo="erro">{erro}</Aviso></div>}
      {painel === 'editar' && (
        <div className="mt-4 border-t-2 border-linha pt-4">
          <FormCaminhao caminhao={c} aoTerminar={(salvou, a) => { setPainel(null); if (salvou) aoMudar(a) }} />
        </div>
      )}
      {painel === 'km' && (
        <div className="mt-4 border-t-2 border-linha pt-4">
          {leituras === null && !erro && <p className="text-asfalto-suave">Carregando…</p>}
          {leituras?.length === 0 && <p className="text-asfalto-suave">Nenhuma leitura registrada ainda.</p>}
          <ul className="flex flex-col gap-2">
            {leituras?.map((l) => (
              <li key={l.id} className="flex flex-wrap justify-between gap-2 border-b border-linha pb-2">
                <span className="tabular-nums">
                  <strong>{formatarDecimal(String(l.km), 0)}</strong>{' '}
                  {l.tipo === 'INICIAL' ? 'na saída' : l.tipo === 'FINAL' ? 'na chegada' : 'corrigido'}
                  {l.diferenca ? `, diferença de ${formatarDecimal(String(Math.abs(l.diferenca)), 0)} km` : ''}
                </span>
                <span className="text-sm text-asfalto-suave">{l.registradoPor}, {formatarDataHora(l.registradoEm)}</span>
              </li>
            ))}
          </ul>
        </div>
      )}
    </li>
  )
}

function FormCaminhao({ caminhao, aoTerminar }: {
  caminhao?: CaminhaoLocal; aoTerminar: (salvou: boolean, avisos?: string[]) => void
}) {
  const enviar = useEnviar()
  const [placa, setPlaca] = useState(caminhao?.placa ?? '')
  const [modelo, setModelo] = useState(caminhao?.modelo ?? '')
  const [ano, setAno] = useState(caminhao ? String(caminhao.ano) : '')
  const [capacidade, setCapacidade] = useState(caminhao ? formatarDecimal(caminhao.capacidadeKg, 0) : '')
  const [km, setKm] = useState('')
  const [erro, setErro] = useState<string | null>(null)
  const [ocupado, setOcupado] = useState(false)

  async function salvar(e: FormEvent) {
    e.preventDefault()
    const capacidadeKg = paraDecimalDaApi(capacidade.replace(/\./g, ''))
    if (!capacidadeKg) { setErro('Capacidade: informe os quilos, por exemplo 25000.'); return }
    setErro(null)
    setOcupado(true)
    try {
      if (caminhao) {
        // Por campo, com o valor que estava na tela (base): mudança no mesmo campo vinda de outro aparelho é recusada.
        const campos = camposAlterados(
          { placa: caminhao.placa, modelo: caminhao.modelo, ano: String(caminhao.ano), capacidadeKg: caminhao.capacidadeKg },
          { placa: placa.trim().toUpperCase(), modelo: modelo.trim(), ano: ano.trim(), capacidadeKg })
        aoTerminar(true, Object.keys(campos).length ? await enviar({ tipo: 'ALTERAR_CAMINHAO', caminhaoId: caminhao.id, campos }) : [])
      } else {
        aoTerminar(true, await enviar({ tipo: 'CRIAR_CAMINHAO', caminhaoId: crypto.randomUUID(), placa, modelo,
          ano: ano.trim(), capacidadeKg, kmAtual: km ? Number(km.replace(/\D/g, '')) : null }))
      }
    } catch (e) {
      setErro(e instanceof Error ? e.message : 'Não foi possível salvar.')
    } finally {
      setOcupado(false)
    }
  }

  return (
    <form onSubmit={(e) => void salvar(e)} className="flex flex-col gap-4 bg-superficie p-4">
      {!caminhao && <h2 className="text-xl font-semibold">Novo caminhão</h2>}
      <div className="grid gap-4 sm:grid-cols-2">
        <Campo rotulo="Placa" value={placa} onChange={(e) => setPlaca(e.target.value)} required autoCapitalize="characters"
          ajuda="ABC1234 ou ABC1D23" />
        <Campo rotulo="Modelo" value={modelo} onChange={(e) => setModelo(e.target.value)} required />
        <Campo rotulo="Ano" inputMode="numeric" value={ano} onChange={(e) => setAno(e.target.value)} required />
        <CampoNumero rotulo="Capacidade (kg)" casas={0} value={capacidade}
          onChange={(e) => setCapacidade(e.target.value)} required />
        {!caminhao && (
          <CampoNumero rotulo="KM atual do painel" casas={0} opcional value={km} onChange={(e) => setKm(e.target.value)}
            ajuda="Serve de referência para conferir o KM da primeira viagem." />
        )}
      </div>
      {erro && <Aviso tipo="erro">{erro}</Aviso>}
      <div className="flex flex-wrap gap-2">
        <Botao type="submit" disabled={ocupado}>{caminhao ? 'Salvar alterações' : 'Cadastrar'}</Botao>
        <Botao variante="secundario" onClick={() => aoTerminar(false)}>Cancelar</Botao>
      </div>
    </form>
  )
}
