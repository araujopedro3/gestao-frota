import { StrictMode } from 'react'
import { createRoot } from 'react-dom/client'
import App from './App.tsx'
import './index.css'
import { registrarServicoOffline } from './servicos/servicoOffline.ts'

// Service Worker só no build de produção: em desenvolvimento ele guardaria arquivos velhos e confundiria o Vite.
if (import.meta.env.PROD) registrarServicoOffline()
createRoot(document.getElementById('root')!).render(
  <StrictMode>
    <App />
  </StrictMode>,
)
