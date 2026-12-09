import type { ReactNode } from 'react'
import { Marca } from './Marca.tsx'

/** Moldura das telas sem login (entrar, criar conta, recuperar senha): uma coluna estreita, alinhada à esquerda. */
export function TelaAvulsa({ titulo, children }: { titulo: string; children: ReactNode }) {
  return (
    <div className="min-h-dvh">
      <div className="bg-marinho px-5 pb-6 pt-8 text-white">
        <div className="mx-auto flex max-w-md items-center gap-3">
          <Marca className="size-12" />
          <div className="leading-tight">
            <p className="font-titulo text-xl font-semibold">Gestão de Frota</p>
            <p className="text-sm text-white/65">Viagens, despesas e caminhões em um só lugar</p>
          </div>
        </div>
      </div>
      <main className="mx-auto flex max-w-md flex-col gap-6 px-5 py-8">
        <h1 className="text-3xl font-bold leading-tight">{titulo}</h1>
        {children}
      </main>
    </div>
  )
}
