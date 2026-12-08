import type { ReactNode } from 'react'
import { BrowserRouter, Navigate, Route, Routes } from 'react-router'
import Aguardando from './paginas/Aguardando.tsx'
import Casca from './paginas/Casca.tsx'
import CriarConta from './paginas/CriarConta.tsx'
import Entrar from './paginas/Entrar.tsx'
import Inicio from './paginas/Inicio.tsx'
import MinhaConta from './paginas/MinhaConta.tsx'
import RecuperarSenha from './paginas/RecuperarSenha.tsx'
import Usuarios from './paginas/Usuarios.tsx'
import { useSessao } from './sessao/contexto.ts'
import { ProvedorDeSessao } from './sessao/SessaoContexto.tsx'

/**
 * Rotas. Esconder a aba Usuários do motorista é só conforto visual: quem protege os dados é o servidor,
 * que responde 403 para qualquer rota /api/gestor chamada por um motorista.
 */
function Rotas() {
  const { verificando, usuario } = useSessao()
  if (verificando) {
    return <p className="p-8 text-asfalto-suave" role="status">Abrindo…</p>
  }
  const logado = (el: ReactNode) => (usuario ? el : <Navigate to="/entrar" replace />)
  const deslogado = (el: ReactNode) => (usuario ? <Navigate to="/" replace /> : el)

  return (
    <Routes>
      <Route path="/entrar" element={deslogado(<Entrar />)} />
      <Route path="/criar-conta" element={deslogado(<CriarConta />)} />
      <Route path="/aguardando" element={deslogado(<Aguardando />)} />
      <Route path="/recuperar-senha" element={deslogado(<RecuperarSenha />)} />
      <Route element={logado(<Casca />)}>
        <Route index element={<Inicio />} />
        <Route path="conta" element={<MinhaConta />} />
        <Route path="usuarios" element={usuario?.papel === 'GESTOR' ? <Usuarios /> : <Navigate to="/" replace />} />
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
      </ProvedorDeSessao>
    </BrowserRouter>
  )
}
