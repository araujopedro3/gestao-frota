import { useEffect, useState } from 'react'
import { aoMudarVersao, atualizarAgora } from '../servicos/servicoOffline.ts'

/** Faixa fixa no rodapé quando há versão nova instalada esperando. A pessoa escolhe a hora de trocar. */
export function AvisoDeVersao() {
  const [haNova, setHaNova] = useState(false)
  useEffect(() => aoMudarVersao(setHaNova), [])
  if (!haNova) return null
  return (
    <div role="status" className="fixed inset-x-0 bottom-0 z-10 border-t-4 border-placa bg-marinho text-white">
      <div className="mx-auto flex max-w-3xl flex-wrap items-center justify-between gap-3 px-5 py-3">
        <p className="font-semibold">Nova versão do aplicativo disponível.</p>
        <button type="button" onClick={atualizarAgora}
          className="min-h-12 rounded bg-botao px-4 font-semibold text-white hover:bg-botao-hover">
          Atualizar agora
        </button>
      </div>
    </div>
  )
}
