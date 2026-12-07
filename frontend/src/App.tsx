import { useEffect, useState } from 'react'
import { servidorDisponivel } from './servicos/api.ts'

type Estado = 'verificando' | 'online' | 'offline'

/** Tela provisória do esqueleto: só mostra se o servidor responde. As telas reais começam na Fase 3. */
export default function App() {
  const [estado, setEstado] = useState<Estado>('verificando')

  useEffect(() => {
    let ativo = true
    const verificar = () => void servidorDisponivel().then((ok) => { if (ativo) setEstado(ok ? 'online' : 'offline') })
    verificar()
    window.addEventListener('online', verificar)
    return () => { ativo = false; window.removeEventListener('online', verificar) }
  }, [])

  return (
    <main className="esqueleto">
      <h1>Gestão de Frota</h1>
      <p>Esqueleto do sistema (em desenvolvimento).</p>
      <p className={`status status-${estado}`}>
        Servidor: {estado === 'verificando' ? 'verificando…' : estado === 'online' ? 'online' : 'indisponível'}
      </p>
    </main>
  )
}
