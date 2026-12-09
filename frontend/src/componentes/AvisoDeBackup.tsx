import { useEffect, useState } from 'react'
import { api } from '../servicos/api.ts'
import { avisoDoBackup, avisoDoEspaco, type Aviso, type EspacoNoBanco, type EstadoBackup } from '../servicos/backup.ts'

/**
 * Consulta o servidor ao abrir e a cada 30 minutos e guarda o aviso calculado. Sem conexão, mantém o que já
 * estava (não dá para saber).
 */
function useAvisoDoServidor<T>(caminho: string, regra: (e: T) => Aviso | null): Aviso | null {
  const [aviso, setAviso] = useState<Aviso | null>(null)
  useEffect(() => {
    let atual = true
    const consultar = () => {
      api<T>('GET', caminho)
        .then((e) => { if (atual) setAviso(regra(e)) })
        .catch(() => { /* offline ou servidor dormindo */ })
    }
    consultar()
    const relogio = window.setInterval(consultar, 30 * 60_000)
    return () => { atual = false; window.clearInterval(relogio) }
  }, [caminho, regra])
  return aviso
}

function Faixa({ aviso }: { aviso: Aviso | null }) {
  if (!aviso) return null
  return (
    <div role="alert" className="border-b-2 border-sinal bg-sinal-claro print:hidden lg:mx-auto lg:mt-3 lg:max-w-5xl lg:rounded-2xl lg:border-2">
      <div className="mx-auto flex max-w-5xl flex-col px-5 py-2">
        <p className="font-semibold text-sinal">{aviso.titulo}</p>
        <p className="text-sm">{aviso.detalhe}</p>
      </div>
    </div>
  )
}

/** Faixa vermelha para o gestor quando o backup falhou, está atrasado, nunca rodou ou o teste falhou (Fase 8). */
export function AvisoDeBackup() {
  return <Faixa aviso={useAvisoDoServidor<EstadoBackup>('/gestor/backup', avisoDoBackup)} />
}

/** Faixa para o gestor quando o banco passa de 70% do limite do plano (Fase 9). */
export function AvisoDeEspaco() {
  return <Faixa aviso={useAvisoDoServidor<EspacoNoBanco>('/gestor/espaco', avisoDoEspaco)} />
}
