import { useCallback, useEffect, useMemo, useState, type ReactNode } from 'react'
import { aoExpirarSessao, api, definirToken, renovarSessao, sairDaSessao } from '../servicos/api.ts'
import { dadosDoAparelho } from '../servicos/aparelho.ts'
import { Contexto } from './contexto.ts'
import type { UsuarioLogado } from './tipos.ts'

interface RespostaLogin {
  tokenAcesso: string
  expiraEm: string
  usuario: UsuarioLogado
}

export function ProvedorDeSessao({ children }: { children: ReactNode }) {
  const [verificando, setVerificando] = useState(true)
  const [usuario, setUsuario] = useState<UsuarioLogado | null>(null)

  // Ao abrir: se o cookie de renovação ainda vale, o usuário continua logado sem digitar a senha.
  useEffect(() => {
    let ativo = true
    void (async () => {
      try {
        if (await renovarSessao()) {
          const eu = await api<UsuarioLogado>('GET', '/eu')
          if (ativo) setUsuario({ id: eu.id, nome: eu.nome, papel: eu.papel })
        }
      } catch {
        // Sem conexão na abertura: fica na tela de entrada. O modo offline completo chega na Fase 5.
      } finally {
        if (ativo) setVerificando(false)
      }
    })()
    return () => { ativo = false }
  }, [])

  useEffect(() => {
    aoExpirarSessao(() => setUsuario(null))
    return () => aoExpirarSessao(null)
  }, [])

  const entrar = useCallback(async (email: string, senha: string) => {
    const r = await api<RespostaLogin>('POST', '/auth/login', { email, senha, dispositivo: dadosDoAparelho() })
    definirToken(r.tokenAcesso)
    setUsuario(r.usuario)
  }, [])

  const sair = useCallback(async () => {
    try {
      await sairDaSessao()
    } finally {
      setUsuario(null)
    }
  }, [])

  const valor = useMemo(() => ({ verificando, usuario, entrar, sair }), [verificando, usuario, entrar, sair])
  return <Contexto.Provider value={valor}>{children}</Contexto.Provider>
}
