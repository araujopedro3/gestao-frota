import { type ReactNode, useLayoutEffect } from 'react'
import { BrowserRouter, Navigate, Route, Routes } from 'react-router'
import { AvisoDeVersao } from './componentes/AvisoDeVersao.tsx'
import AlertasKm from './paginas/AlertasKm.tsx'
import Decisoes from './paginas/Decisoes.tsx'
import Aguardando from './paginas/Aguardando.tsx'
import Caminhoes from './paginas/Caminhoes.tsx'
import Casca from './paginas/Casca.tsx'
import { ComprovanteDoGestor, ComprovanteDoMotorista } from './paginas/Comprovante.tsx'
import CriarConta from './paginas/CriarConta.tsx'
import Entrar from './paginas/Entrar.tsx'
import FichaViagem from './paginas/FichaViagem.tsx'
import MinhaConta from './paginas/MinhaConta.tsx'
import MinhasViagens from './paginas/MinhasViagens.tsx'
import Painel from './paginas/Painel.tsx'
import Pendencias from './paginas/Pendencias.tsx'
import RecuperarSenha from './paginas/RecuperarSenha.tsx'
import Usuarios from './paginas/Usuarios.tsx'
import ViagemDoMotorista from './paginas/ViagemDoMotorista.tsx'
import Viagens from './paginas/Viagens.tsx'
import { useSessao } from './sessao/contexto.ts'
import { ProvedorDeSessao } from './sessao/SessaoContexto.tsx'
import { aplicarTemaDaEntrada } from './servicos/tema.ts'

/** Telas sem login: sempre no tema escuro, o padrão do sistema, antes do primeiro desenho. */
function TelaSemLogin({ children }: { children: ReactNode }) {
  useLayoutEffect(() => { aplicarTemaDaEntrada() }, [])
  return children
}

/**
 * Rotas. Esconder as telas do gestor do motorista é só conforto visual: quem protege os dados é o servidor,
 * que responde 403 para qualquer rota /api/gestor chamada por um motorista.
 */
function Rotas() {
  const { verificando, usuario } = useSessao()
  if (verificando) {
    return <p className="p-8 text-asfalto-suave" role="status">Abrindo…</p>
  }
  const logado = (el: ReactNode) => (usuario ? el : <Navigate to="/entrar" replace />)
  const deslogado = (el: ReactNode) => (usuario ? <Navigate to="/" replace /> : <TelaSemLogin>{el}</TelaSemLogin>)
  const gestor = usuario?.papel === 'GESTOR'
  const soGestor = (el: ReactNode) => (gestor ? el : <Navigate to="/" replace />)
  const soMotorista = (el: ReactNode) => (gestor ? <Navigate to="/" replace /> : el)

  return (
    <Routes>
      <Route path="/entrar" element={deslogado(<Entrar />)} />
      <Route path="/criar-conta" element={deslogado(<CriarConta />)} />
      <Route path="/aguardando" element={deslogado(<Aguardando />)} />
      <Route path="/recuperar-senha" element={deslogado(<RecuperarSenha />)} />
      <Route element={logado(<Casca />)}>
        <Route index element={gestor ? <Navigate to="/painel" replace /> : <MinhasViagens />} />
        <Route path="minhas-viagens/:id" element={soMotorista(<ViagemDoMotorista />)} />
        <Route path="minhas-viagens/:id/comprovante" element={soMotorista(<ComprovanteDoMotorista />)} />
        <Route path="pendencias" element={<Pendencias />} />
        <Route path="painel" element={soGestor(<Painel />)} />
        <Route path="viagens" element={soGestor(<Viagens />)} />
        <Route path="viagens/:id" element={soGestor(<FichaViagem />)} />
        <Route path="viagens/:id/comprovante" element={soGestor(<ComprovanteDoGestor />)} />
        <Route path="caminhoes" element={soGestor(<Caminhoes />)} />
        <Route path="alertas-km" element={soGestor(<AlertasKm />)} />
        <Route path="decisoes" element={soGestor(<Decisoes />)} />
        <Route path="usuarios" element={soGestor(<Usuarios />)} />
        <Route path="conta" element={<MinhaConta />} />
      </Route>
      <Route path="*" element={<Navigate to="/" replace />} />
    </Routes>
  )
}

export default function App() {
  return (
    <BrowserRouter>
      <ProvedorDeSessao>
        <Rotas />
        <AvisoDeVersao />
      </ProvedorDeSessao>
    </BrowserRouter>
  )
}
