import { useCallback } from 'react'
import { useLocal, useSincronizacao } from './contexto.ts'
import type { Pedido } from './operacoes.ts'
import { lerFrota, type Frota } from './visaoGestor.ts'

/** A frota guardada no aparelho do gestor; refaz sozinha quando a fila ou a sincronização mudam algo. */
export function useFrota(): Frota | undefined {
  const { banco } = useSincronizacao()
  return useLocal(() => lerFrota(banco), [banco])
}

/** Aviso que a tela mostra quando a ação ficou na fila (sem conexão agora). Texto em TEXTO_AVISO. */
export const GUARDADO = 'GUARDADO_NO_APARELHO'

/**
 * Ação do gestor pela fila, com cara de ação online: recusa do servidor vira erro na tela (a pessoa corrige ali
 * mesmo); sem conexão, devolve o aviso "guardado no aparelho"; aceita, devolve os avisos do servidor.
 */
export function useEnviar(): (pedido: Pedido) => Promise<string[]> {
  const { banco, registrar } = useSincronizacao()
  return useCallback(async (pedido: Pedido) => {
    const r = await registrar(pedido)
    if (r.recusa) {
      // A pessoa está vendo o erro no formulário e corrige ali: não precisa achá-lo de novo em Pendências.
      // (Recusa de algo feito offline chega depois, sem formulário aberto, e essa fica em Pendências.)
      await banco.pendencias.delete(r.operacaoId)
      throw new Error(`${r.recusa.mensagem} ${r.recusa.sugestao ?? ''}`.trim())
    }
    return r.enviada ? r.avisos : [...r.avisos, GUARDADO]
  }, [banco, registrar])
}
