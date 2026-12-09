import { liveQuery } from 'dexie'
import { createContext, useContext, useEffect, useState } from 'react'
import type { BancoDoUsuario } from './banco.ts'
import type { Pedido } from './operacoes.ts'

export interface EstadoSincronizacao {
  online: boolean
  sincronizando: boolean
  /** O servidor está demorando (provavelmente acordando, no Render gratuito). */
  lento: boolean
  pendentes: number
  recusadas: number
  /** Há operação esperando envio há mais de 24 h. */
  pendenteAntiga: boolean
  ultimaSincronizacao: string | null
  erro: string | null
  /** Anexos guardados no aparelho esperando envio (10.8b). */
  anexosPendentes: number
  /** Anexos que o servidor recusou de vez: ficam até a pessoa descartar, na linha do lançamento. */
  anexosRecusados: number
}

export interface ResultadoRegistro {
  /** ID da operação gravada na fila. */
  operacaoId: string
  /** true se o servidor já confirmou; false se ficou guardado no aparelho para enviar depois. */
  enviada: boolean
  avisos: string[]
  recusa: { mensagem: string; sugestao?: string } | null
}

export interface Sincronizacao {
  banco: BancoDoUsuario
  estado: EstadoSincronizacao
  sincronizarAgora: () => void
  /** Grava a operação na fila (na hora, mesmo sem internet) e tenta enviar logo em seguida. */
  registrar: (pedido: Pedido) => Promise<ResultadoRegistro>
  /** Envia agora os anexos da fila do aparelho (10.8b), se houver internet. */
  enviarAnexos: () => void
}

export const ContextoSincronizacao = createContext<Sincronizacao | null>(null)

export function useSincronizacao(): Sincronizacao {
  const s = useContext(ContextoSincronizacao)
  if (!s) throw new Error('useSincronizacao fora do ProvedorDeSincronizacao')
  return s
}

/**
 * Consulta ao banco local que se refaz sozinha quando os dados mudam (gravação nesta aba, em outra aba ou pela
 * sincronização). Devolve {@code undefined} enquanto a primeira leitura não termina.
 */
export function useLocal<T>(consulta: () => Promise<T>, dependencias: unknown[]): T | undefined {
  const [valor, setValor] = useState<T | undefined>(undefined)
  // As dependências vêm de quem chama (como no useEffect): a consulta é refeita quando elas mudam. O lint não
  // consegue conferir uma lista que chega por parâmetro, por isso as duas supressões abaixo.
  // oxlint-disable-next-line react-hooks/exhaustive-deps
  useEffect(() => {
    const assinatura = liveQuery(consulta).subscribe({ next: setValor, error: () => setValor(undefined) })
    return () => assinatura.unsubscribe()
    // oxlint-disable-next-line react-hooks/exhaustive-deps
  }, dependencias)
  return valor
}
