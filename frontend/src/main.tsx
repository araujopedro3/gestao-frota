import { StrictMode } from 'react'
import { createRoot } from 'react-dom/client'
import App from './App.tsx'
import './index.css'
import { capturarConviteDeInstalacao } from './servicos/instalacao.ts'
import { registrarServicoOffline } from './servicos/servicoOffline.ts'
import { aplicarTema, temaGuardado } from './servicos/tema.ts'

// Service Worker só no build de produção: em desenvolvimento ele guardaria arquivos velhos e confundiria o Vite.
if (import.meta.env.PROD) registrarServicoOffline()
// O Android avisa cedo que dá para instalar; o aviso é guardado até a tela de convite aparecer.
capturarConviteDeInstalacao()
// Antes do primeiro desenho: a tela de entrada já abre no tema de quem usou o aparelho por último.
aplicarTema(temaGuardado())
createRoot(document.getElementById('root')!).render(
  <StrictMode>
    <App />
  </StrictMode>,
)
