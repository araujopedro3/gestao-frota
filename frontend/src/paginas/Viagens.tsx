import { CamposDeDetalhes } from '../componentes/DetalhesDaViagem.tsx'
import { detalhesIniciais, detalhesParaApi, type FormDetalhes } from '../servicos/detalhesViagem.ts'
import { useMemo, useState, type FormEvent } from 'react'
import { Link, useNavigate } from 'react-router'
import { SeloPendente } from '../componentes/Lancamentos.tsx'
import { Placa } from '../componentes/Placa.tsx'
import { CampoCidade } from '../componentes/CampoCidade.tsx'
import { Aviso, Botao, Campo, CampoNumero, Selecao, Texto } from '../componentes/ui.tsx'
import { buscarViagens } from '../dados-locais/busca.ts'
import { useEnviar, useFrota } from '../dados-locais/useFrota.ts'
import { caminhoesComFila, viagensDoGestor } from '../dados-locais/visaoGestor.ts'
import { cidadesUsadas } from '../servicos/cidades.ts'
import { formatarData, formatarMoeda } from '../servicos/formato.ts'
import { COR_STATUS, NOME_STATUS, paraDecimalDaApi, type StatusViagem } from '../servicos/operacao.ts'

const FILTROS: { valor: StatusViagem | null; rotulo: string }[] = [
  { valor: 'EM_ANDAMENTO', rotulo: 'Em andamento' },
  { valor: 'PLANEJADA', rotulo: 'Planejadas' },
  { valor: 'CONCLUIDA', rotulo: 'Concluídas' },
  { valor: 'CANCELADA', rotulo: 'Canceladas' },
  { valor: null, rotulo: 'Todas' },
]

export default function Viagens() {
  const [filtro, setFiltro] = useState<StatusViagem | null>(null)
  const [nova, setNova] = useState(false)
  const [busca, setBusca] = useState('')
  // Do aparelho (Fase 6): a lista abre sem internet e já mostra o que foi feito offline.
  const frota = useFrota()
  const todas = useMemo(() => (frota ? viagensDoGestor(frota) : null), [frota])
  const lista = todas ? buscarViagens(todas.filter((v) => !filtro || v.status === filtro), busca) : null

  return (
    <>
      <div className="flex flex-wrap items-center justify-between gap-3">
        <h1 className="text-3xl font-bold">Viagens</h1>
        {!nova && <Botao variante="destaque" onClick={() => setNova(true)}>Nova viagem</Botao>}
      </div>
      {nova && <FormNovaViagem aoCancelar={() => setNova(false)} cidadesDaFrota={cidadesUsadas(todas ?? [])} />}
      <div role="group" aria-label="Filtrar por situação" className="flex flex-wrap gap-2">
        {FILTROS.map((f) => (
          <button key={f.rotulo} type="button" aria-pressed={filtro === f.valor} onClick={() => setFiltro(f.valor)}
            className={`min-h-11 rounded-full border-2 px-4 font-semibold ${
              filtro === f.valor ? 'border-asfalto bg-asfalto text-fundo' : 'border-linha bg-superficie'}`}>
            {f.rotulo}
          </button>
        ))}
      </div>
      <Campo rotulo="Buscar viagem" type="search" value={busca} onChange={(e) => setBusca(e.target.value)}
        placeholder="Cidade, cliente, carga, placa, motorista ou data" autoComplete="off" />
      {lista === null && <p className="text-asfalto-suave">Carregando…</p>}
      {lista?.length === 0 && (
        <p className="text-asfalto-suave">
          {busca.trim() ? `Nenhuma viagem encontrada para "${busca.trim()}".` : 'Nenhuma viagem nesta lista.'}
        </p>
      )}
      <ul className="flex flex-col gap-3">
        {lista?.map((v) => (
          <li key={v.id}>
            <Link to={`/viagens/${v.id}`} className="block border-l-8 border-placa bg-superficie px-4 py-4 transition hover:-translate-y-px hover:ring-2 hover:ring-placa/40">
              <div className="flex flex-wrap items-start justify-between gap-2">
                <p className="text-xl font-semibold">{v.origem} → {v.destino}</p>
                <span className={`rounded-full px-3 py-1 text-sm font-semibold ${COR_STATUS[v.status]}`}>
                  {NOME_STATUS[v.status]}
                </span>
              </div>
              <div className="mt-2 flex flex-wrap items-center gap-x-4 gap-y-2 text-asfalto-suave">
                <Placa placa={v.caminhao.placa} />
                <span>{v.motorista.nome}</span>
                {v.dataSaida && <span>Saída {formatarData(v.dataSaida)}</span>}
                <span className="font-semibold text-asfalto tabular-nums">Frete {formatarMoeda(v.valorFrete)}</span>
                {v.alertas.length > 0 && <span className="rounded-full bg-faixa px-3 text-tinta">Alerta de KM</span>}
                {v.pendente && <SeloPendente />}
              </div>
            </Link>
          </li>
        ))}
      </ul>
    </>
  )
}

function FormNovaViagem({ aoCancelar, cidadesDaFrota }: { aoCancelar: () => void; cidadesDaFrota: string[] }) {
  const navegar = useNavigate()
  const frota = useFrota()
  const enviar = useEnviar()
  const motoristas = (frota?.usuarios ?? []).filter((x) => x.papel === 'MOTORISTA' && x.situacao === 'ATIVO')
  const caminhoes = caminhoesComFila(frota?.caminhoes ?? [], frota?.fila ?? []).filter((x) => x.ativo)
  const [f, setF] = useState({ motoristaId: '', caminhaoId: '', cliente: '', origem: '', destino: '', carga: '',
    pesoKg: '', valorFrete: '', observacoes: '' })
  const [detalhes, setDetalhes] = useState<FormDetalhes>(detalhesIniciais())
  const [erro, setErro] = useState<string | null>(null)
  const [ocupado, setOcupado] = useState(false)

  const campo = (nome: keyof typeof f) => ({
    value: f[nome],
    onChange: (e: { target: { value: string } }) => setF((x) => ({ ...x, [nome]: e.target.value })),
  })

  async function salvar(e: FormEvent) {
    e.preventDefault()
    const valorFrete = paraDecimalDaApi(f.valorFrete)
    if (!valorFrete) { setErro('Frete: informe o valor em reais, por exemplo 10.000,00.'); return }
    const pesoKg = f.pesoKg ? paraDecimalDaApi(f.pesoKg) : null
    if (f.pesoKg && !pesoKg) { setErro('Peso: informe os quilos, por exemplo 24.000.'); return }
    const extras = detalhesParaApi(detalhes)
    if ('erro' in extras) { setErro(extras.erro); return }
    setErro(null)
    setOcupado(true)
    try {
      // O ID nasce no aparelho: despesas e recebimentos lançados offline já apontam para esta viagem.
      const id = crypto.randomUUID()
      const avisos = await enviar({ tipo: 'CRIAR_VIAGEM', viagemId: id, dados: {
        motoristaId: f.motoristaId, caminhaoId: f.caminhaoId, cliente: f.cliente.trim(), origem: f.origem.trim(),
        destino: f.destino.trim(), carga: f.carga.trim() || null, pesoKg, observacoes: f.observacoes.trim() || null,
        valorFrete, ...extras.campos } })
      navegar(`/viagens/${id}`, { state: { avisos } })
    } catch (e) {
      setErro(e instanceof Error ? e.message : 'Não foi possível criar a viagem.')
      setOcupado(false)
    }
  }

  return (
    <form onSubmit={(e) => void salvar(e)} className="flex flex-col gap-4 bg-superficie p-4">
      <h2 className="text-xl font-semibold">Nova viagem</h2>
      {frota && motoristas.length === 0 && (
        <Aviso tipo="atencao">Nenhum motorista ativo. Aprove os motoristas na aba Usuários.</Aviso>
      )}
      <div className="grid gap-4 sm:grid-cols-2">
        <Selecao rotulo="Motorista" required {...campo('motoristaId')}>
          <option value="">Escolha</option>
          {motoristas.map((m) => <option key={m.id} value={m.id}>{m.nome}</option>)}
        </Selecao>
        <Selecao rotulo="Caminhão" required {...campo('caminhaoId')}>
          <option value="">Escolha</option>
          {caminhoes.map((c) => <option key={c.id} value={c.id}>{c.placa}, {c.modelo}</option>)}
        </Selecao>
        <CampoCidade rotulo="Origem" required {...campo('origem')} daFrota={cidadesDaFrota} ajuda="Ex.: Rio Verde/GO" />
        <CampoCidade rotulo="Destino" required {...campo('destino')} daFrota={cidadesDaFrota} ajuda="Ex.: Santos/SP" />
        <Campo rotulo="Cliente" required {...campo('cliente')} />
        <Campo rotulo="Carga" opcional {...campo('carga')} />
        <CampoNumero rotulo="Peso (kg)" casas={2} opcional {...campo('pesoKg')} />
        <CampoNumero rotulo="Frete (R$)" casas={2} required {...campo('valorFrete')} />
      </div>
      <CamposDeDetalhes f={detalhes} mudar={(nome, valor) => setDetalhes((x) => ({ ...x, [nome]: valor }))} />
      <Texto rotulo="Observações" opcional {...campo('observacoes')} />
      {erro && <Aviso tipo="erro">{erro}</Aviso>}
      <div className="flex flex-wrap gap-2">
        <Botao type="submit" disabled={ocupado}>Criar viagem</Botao>
        <Botao variante="secundario" onClick={aoCancelar}>Cancelar</Botao>
      </div>
    </form>
  )
}
