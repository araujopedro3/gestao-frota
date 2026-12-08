import type { ReactNode } from 'react'

/** Moldura das telas sem login (entrar, criar conta, recuperar senha): uma coluna estreita, alinhada à esquerda. */
export function TelaAvulsa({ titulo, children }: { titulo: string; children: ReactNode }) {
  return (
    <div className="min-h-dvh">
      <div className="bg-placa px-5 pb-6 pt-8 text-white">
        <div className="mx-auto max-w-md">
          <p className="text-lg font-semibold">Gestão de Frota</p>
          <div className="mt-3 h-1.5 w-16 bg-faixa" aria-hidden="true" />
        </div>
      </div>
      <main className="mx-auto flex max-w-md flex-col gap-6 px-5 py-8">
        <h1 className="text-3xl font-bold leading-tight">{titulo}</h1>
        {children}
      </main>
    </div>
  )
}
