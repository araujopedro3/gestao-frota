import { useEffect, useState } from 'react'
import { api } from '../servicos/api.ts'
import { avisoDoBackup, type Aviso, type EstadoBackup } from '../servicos/backup.ts'

/**
 * Faixa vermelha para o gestor quando o backup falhou, está atrasado, nunca rodou ou o teste de restauração falhou
 * (Fase 8). Consulta ao abrir e a cada 30 minutos. Sem conexão, não mostra nada (não dá para saber).
 */
export function AvisoDeBackup() {
  const [aviso, setAviso] = useState<Aviso | null>(null)
  useEffect(() => {
    let atual = true
    const consultar = () => {
      api<EstadoBackup>('GET', '/gestor/backup')
        .then((e) => { if (atual) setAviso(avisoDoBackup(e)) })
        .catch(() => { /* offline ou servidor dormindo: mantém o que já estava */ })
    }
    consultar()
    const relogio = window.setInterval(consultar, 30 * 60_000)
    return () => { atual = false; window.clearInterval(relogio) }
  }, [])
  if (!aviso) return null
  return (
    <div role="alert" className="border-b-2 border-sinal bg-sinal-claro print:hidden">
      <div className="mx-auto flex max-w-3xl flex-col px-5 py-2">
        <p className="font-semibold text-sinal">{aviso.titulo}</p>
        <p className="text-sm">{aviso.detalhe}</p>
      </div>
    </div>
  )
}
