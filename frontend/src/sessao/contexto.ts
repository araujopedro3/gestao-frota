import { createContext, useContext } from 'react'
import type { UsuarioLogado } from './tipos.ts'

export interface Sessao {
  /** true enquanto confere, na abertura do aplicativo, se ainda existe uma sessão válida (cookie). */
  verificando: boolean
  usuario: UsuarioLogado | null
  /** Recado para a tela de entrada (ex.: sessão expirada com dados ainda guardados no aparelho). */
  aviso: string | null
  entrar: (email: string, senha: string) => Promise<void>
  sair: () => Promise<void>
}

export const Contexto = createContext<Sessao | null>(null)

export function useSessao(): Sessao {
  const s = useContext(Contexto)
  if (!s) throw new Error('useSessao fora do ProvedorDeSessao')
  return s
}
