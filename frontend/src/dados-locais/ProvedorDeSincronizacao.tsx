import { useCallback, useEffect, useMemo, useRef, useState, type ReactNode } from 'react'
import { ApiErro } from '../servicos/api.ts'
import { dadosDoAparelho } from '../servicos/aparelho.ts'
import type { Papel } from '../sessao/tipos.ts'
import { enviarAnexosDaFila } from './anexosNaFila.ts'
import { bancoDo, lembrarPerfil } from './banco.ts'
import { ContextoSincronizacao, useLocal, type EstadoSincronizacao, type ResultadoRegistro } from './contexto.ts'
import { enfileirar, type Pedido } from './operacoes.ts'
import { sincronizar, type Chamada, type Relatorio } from './sincronizacao.ts'

const A_CADA_MS = 5 * 60_000
const ESPERA_MAXIMA_MS = 5 * 60_000
const AVISO_DE_LENTIDAO_MS = 5_000
/** Quanto a tela espera a confirmação do servidor antes de dizer "guardado no aparelho". */
const ESPERA_DA_TELA_MS = 4_000
const UM_DIA_MS = 86_400_000

/**
 * Sincronização do aparelho (motorista desde a Fase 5; gestor desde a Fase 6). Só uma rodada por vez, inclusive entre abas (trava do navegador por usuário).
 * Depois de uma falha, espera 2 s, 4 s, 8 s… até 5 min, com um pouco de sorteio para que vários aparelhos
 * voltando juntos não batam no servidor no mesmo instante.
 */
export function ProvedorDeSincronizacao({ usuario, chamar, children }: {
  usuario: { id: string; nome: string; papel: Papel }; chamar?: Chamada; children: ReactNode
}) {
  const banco = useMemo(() => bancoDo(usuario.id), [usuario.id])
  const [online, setOnline] = useState(() => (typeof navigator === 'undefined' ? true : navigator.onLine))
  const [sincronizando, setSincronizando] = useState(false)
  const [lento, setLento] = useState(false)
  const [erro, setErro] = useState<string | null>(null)

  const emAndamento = useRef<Promise<Relatorio | null> | null>(null)
  const deNovo = useRef(false)
  const falhas = useRef(0)
  const proxima = useRef<ReturnType<typeof setTimeout> | null>(null)
  /** A rodada agenda a próxima rodada; a referência evita que a função capture a si mesma. */
  const rodadaAtual = useRef<() => Promise<Relatorio | null>>(async () => null)

  const contagem = useLocal(async () => {
    const fila = await banco.fila.toArray()
    return {
      pendentes: fila.length,
      recusadas: await banco.pendencias.count(),
      pendenteAntiga: fila.some((o) => Date.now() - Date.parse(o.criadoEmDispositivo) > UM_DIA_MS),
      ultima: (await banco.meta.get('ultimaSincronizacao'))?.valor ?? null,
      // Pelo índice: contar sem ler os bytes das fotos.
      anexosPendentes: await banco.anexosNaFila.where('situacao').equals('ESPERANDO').count(),
      anexosRecusados: await banco.anexosNaFila.where('situacao').equals('RECUSADO').count(),
    }
  }, [banco])

  // Anexos (10.8b): fora da trava da sincronização, para um envio de foto demorado não segurar os registros.
  // Trava própria entre abas: se outra aba já está enviando, esta não faz nada (a outra lê a mesma fila).
  const enviandoAnexos = useRef(false)
  const anexosDeNovo = useRef(false)
  const enviarAnexosAtual = useRef<() => void>(() => undefined)
  const enviarAnexos = useCallback(() => {
    if (enviandoAnexos.current) {
      anexosDeNovo.current = true
      return
    }
    enviandoAnexos.current = true
    const executar = async () => {
      try {
        await enviarAnexosDaFila(banco)
      } catch {
        // Erro inesperado (ex.: banco fechado ao sair): a próxima sincronização tenta de novo.
      }
    }
    const trava = typeof navigator !== 'undefined' && navigator.locks
      ? navigator.locks.request(`frota-anexos-${usuario.id}`, { ifAvailable: true }, (t) => (t ? executar() : undefined))
      : executar()
    void Promise.resolve(trava).finally(() => {
      enviandoAnexos.current = false
      if (anexosDeNovo.current) {
        anexosDeNovo.current = false
        enviarAnexosAtual.current()
      }
    })
  }, [banco, usuario.id])
  useEffect(() => { enviarAnexosAtual.current = enviarAnexos }, [enviarAnexos])

  const agendar = useCallback((ms: number, rodar: () => void) => {
    if (proxima.current) clearTimeout(proxima.current)
    proxima.current = setTimeout(rodar, ms)
  }, [])

  const rodada = useCallback((): Promise<Relatorio | null> => {
    if (emAndamento.current) {
      // Já tem uma rodada: pede outra logo depois (a operação nova pode ter chegado depois do envio).
      deNovo.current = true
      return emAndamento.current
    }
    const executar = async (): Promise<Relatorio | null> => {
      setSincronizando(true)
      const relogio = setTimeout(() => setLento(true), AVISO_DE_LENTIDAO_MS)
      try {
        const r = await sincronizar(banco, chamar, usuario.papel)
        falhas.current = 0
        setErro(null)
        setOnline(true)
        if (r.perfil) await lembrarPerfil({ id: r.perfil.id, nome: r.perfil.nome, papel: usuario.papel })
        agendar(A_CADA_MS, () => void rodadaAtual.current())
        // Depois dos registros: a despesa lançada sem sinal já chegou, e a foto dela pode subir.
        enviarAnexos()
        return r
      } catch (e) {
        falhas.current++
        const semRede = e instanceof ApiErro && e.status === 0
        if (semRede) setOnline(false)
        setErro(semRede ? null : e instanceof Error ? e.message : 'A sincronização falhou.')
        const espera = Math.min(ESPERA_MAXIMA_MS, 2_000 * 2 ** (falhas.current - 1))
        agendar(espera * (0.8 + Math.random() * 0.4), () => void rodadaAtual.current())
        return null
      } finally {
        clearTimeout(relogio)
        setLento(false)
        setSincronizando(false)
      }
    }
    const trava = typeof navigator !== 'undefined' && navigator.locks
      ? navigator.locks.request(`frota-sync-${usuario.id}`, executar)
      : executar()
    emAndamento.current = trava.finally(() => {
      emAndamento.current = null
      if (deNovo.current) {
        deNovo.current = false
        void rodadaAtual.current()
      }
    })
    return emAndamento.current
  }, [agendar, banco, chamar, enviarAnexos, usuario.id, usuario.papel])

  useEffect(() => { rodadaAtual.current = rodada }, [rodada])

  // Gatilhos: abrir, voltar a internet, voltar para o aplicativo.
  useEffect(() => {
    void rodada()
    const aoVoltarRede = () => { setOnline(true); falhas.current = 0; void rodada() }
    const aoCairRede = () => setOnline(false)
    const aoAparecer = () => { if (document.visibilityState === 'visible') void rodada() }
    window.addEventListener('online', aoVoltarRede)
    window.addEventListener('offline', aoCairRede)
    document.addEventListener('visibilitychange', aoAparecer)
    return () => {
      window.removeEventListener('online', aoVoltarRede)
      window.removeEventListener('offline', aoCairRede)
      document.removeEventListener('visibilitychange', aoAparecer)
      if (proxima.current) clearTimeout(proxima.current)
    }
  }, [rodada])

  const registrar = useCallback(async (pedido: Pedido): Promise<ResultadoRegistro> => {
    const op = await enfileirar(banco, pedido, { usuarioId: usuario.id, dispositivoId: dadosDoAparelho().identificador })
    // Se já havia uma rodada em andamento, ela leu a fila ANTES desta operação: espera e roda outra, para a
    // resposta da tela ser sobre esta operação (e não "guardado no aparelho" com a internet funcionando).
    const enviarEsta = async () => {
      if (emAndamento.current) await emAndamento.current
      return rodada()
    }
    const relatorio = await Promise.race([
      enviarEsta(),
      new Promise<null>((ok) => setTimeout(() => ok(null), ESPERA_DA_TELA_MS)),
    ])
    const recusa = await banco.pendencias.get(op.id)
    if (recusa) {
      return { operacaoId: op.id, enviada: false, avisos: [], recusa: { mensagem: recusa.resultado.mensagem ?? 'O servidor recusou.',
        sugestao: recusa.resultado.sugestao } }
    }
    const confirmada = await banco.confirmadas.get(op.id)
    const doResultado = confirmada ? [...(confirmada.resultado.avisos ?? []),
      ...(confirmada.resultado.situacao === 'CONFLITO' ? ['CONFLITO'] : [])] : []
    return { operacaoId: op.id, enviada: Boolean(confirmada), avisos: relatorio?.avisos[op.id] ?? doResultado, recusa: null }
  }, [banco, rodada, usuario.id])

  const estado: EstadoSincronizacao = {
    online, sincronizando, lento, erro,
    pendentes: contagem?.pendentes ?? 0,
    recusadas: contagem?.recusadas ?? 0,
    pendenteAntiga: contagem?.pendenteAntiga ?? false,
    ultimaSincronizacao: contagem?.ultima ?? null,
    anexosPendentes: contagem?.anexosPendentes ?? 0,
    anexosRecusados: contagem?.anexosRecusados ?? 0,
  }
  const valor = useMemo(() => ({ banco, estado, sincronizarAgora: () => { falhas.current = 0; void rodada() }, registrar,
    enviarAnexos }),
    // O estado entra pelas partes que mudam (online, sincronizando…), não pelo objeto montado a cada render.
    // oxlint-disable-next-line react-hooks/exhaustive-deps
    [banco, registrar, rodada, enviarAnexos, online, sincronizando, lento, erro, contagem])
  return <ContextoSincronizacao.Provider value={valor}>{children}</ContextoSincronizacao.Provider>
}
