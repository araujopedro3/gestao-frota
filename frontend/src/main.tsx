import { StrictMode } from 'react'
import { createRoot } from 'react-dom/client'
import App from './App.tsx'
import './index.css'

// O Service Worker (abrir sem conexão) e o IndexedDB (fila offline) entram nas Fases 5 e 9.
createRoot(document.getElementById('root')!).render(
  <StrictMode>
    <App />
  </StrictMode>,
)
