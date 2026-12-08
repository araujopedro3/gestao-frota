import { useCallback, useState } from 'react'

/** Estado de uma ação assíncrona da tela: erro para mostrar e "ocupado" para desabilitar o botão. */
export function useExecucao() {
  const [erro, setErro] = useState<string | null>(null)
  const [ocupado, setOcupado] = useState(false)
  const executar = useCallback(async (acao: () => Promise<void>) => {
    setErro(null)
    setOcupado(true)
    try {
      await acao()
    } catch (e) {
      setErro(e instanceof Error ? e.message : 'A ação falhou.')
    } finally {
      setOcupado(false)
    }
  }, [])
  return { erro, ocupado, executar }
}
