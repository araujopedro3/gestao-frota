import { useCallback, useEffect, useMemo, useState, type ReactNode } from 'react'
import { EVENTO_BANCO_APAGADO, apagarDadosSeNadaPendente, esquecerConexao, lembrarPerfil, perfilParaAbrirOffline } from '../dados-locais/banco.ts'
import { esquecerNotificacoesAoSair } from '../servicos/notificacoes.ts'
import { ApiErro, aoExpirarSessao, api, definirDono, definirToken, renovarSessao, sairDaSessao } from '../servicos/api.ts'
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
  const [aviso, setAviso] = useState<string | null>(null)

  // Ao abrir: se o cookie de renovação ainda vale, o usuário continua logado sem digitar a senha.
  useEffect(() => {
    let ativo = true
    void (async () => {
      try {
        if (await renovarSessao()) {
          const eu = await api<UsuarioLogado>('GET', '/eu')
          definirDono(eu.id)
          await lembrarPerfil(eu).catch(() => undefined)
          if (ativo) setUsuario({ id: eu.id, nome: eu.nome, papel: eu.papel })
        }
      } catch (e) {
        // Sem conexão (ou servidor dormindo além do limite): o motorista que não saiu da conta abre com os dados
        // guardados no aparelho. A sincronização renova a sessão sozinha quando a internet voltar.
        if (e instanceof ApiErro && e.status === 0) {
          const perfil = await perfilParaAbrirOffline().catch(() => null)
          if (perfil) definirDono(perfil.id)
          if (ativo && perfil) setUsuario({ id: perfil.id, nome: perfil.nome, papel: perfil.papel })
        }
      } finally {
        if (ativo) setVerificando(false)
      }
    })()
    return () => { ativo = false }
  }, [])

  useEffect(() => {
    aoExpirarSessao((motivo) => {
      // A fila NÃO é apagada: fica no banco deste usuário e é enviada quando ele entrar de novo.
      setAviso(motivo === 'OUTRA_CONTA'
        ? 'Outra conta entrou neste aparelho, em outra aba. Entre de novo para continuar; o que estiver guardado aqui será enviado.'
        : 'Sua sessão expirou. Entre de novo; o que estiver guardado neste aparelho será enviado.')
      setUsuario(null)
    })
    return () => aoExpirarSessao(null)
  }, [])

  // A pessoa saiu da conta em OUTRA aba, que apagou o banco local dela: esta aba também sai (correção da 10.5).
  const idAtual = usuario?.id
  useEffect(() => {
    if (!idAtual) return
    const aoApagar = (e: Event) => {
      if ((e as CustomEvent<string>).detail !== idAtual) return
      definirToken(null)
      definirDono(null)
      setAviso('Você saiu desta conta em outra aba. Entre de novo para continuar.')
      setUsuario(null)
    }
    window.addEventListener(EVENTO_BANCO_APAGADO, aoApagar)
    return () => window.removeEventListener(EVENTO_BANCO_APAGADO, aoApagar)
  }, [idAtual])

  const entrar = useCallback(async (email: string, senha: string) => {
    const r = await api<RespostaLogin>('POST', '/auth/login', { email, senha, dispositivo: dadosDoAparelho() })
    definirToken(r.tokenAcesso)
    definirDono(r.usuario.id)
    await lembrarPerfil(r.usuario).catch(() => undefined)
    // Pede ao navegador para não apagar o banco local quando faltar espaço (a fila offline mora lá).
    void navigator.storage?.persist?.().catch(() => false)
    setAviso(null)
    setUsuario(r.usuario)
  }, [])

  const sair = useCallback(async () => {
    try {
      if (usuario) await esquecerConexao(usuario.id).catch(() => undefined)
      // Antes de encerrar a sessão (ainda com o token): num celular dividido, a próxima pessoa não recebe os avisos.
      await esquecerNotificacoesAoSair().catch(() => undefined)
      await sairDaSessao()
    } catch {
      // Sem internet: o cookie fica no navegador até expirar, mas este aparelho já não abre mais a conta sozinho.
    } finally {
      setUsuario(null)
      // Gestor: os dados financeiros da frota saem deste aparelho, se nada estiver pendente (D-043). O motorista
      // mantém os dele: não recebe dado financeiro restrito e precisa reabrir offline na estrada.
      if (usuario?.papel === 'GESTOR') await apagarDadosSeNadaPendente(usuario.id).catch(() => false)
    }
  }, [usuario])

  const valor = useMemo(() => ({ verificando, usuario, aviso, entrar, sair }), [verificando, usuario, aviso, entrar, sair])
  return <Contexto.Provider value={valor}>{children}</Contexto.Provider>
}
