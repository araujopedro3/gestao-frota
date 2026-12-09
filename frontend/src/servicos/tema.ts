/**
 * Tema da interface (etapa 10.5, D-052): o gestor usa o escuro, inspirado no Lavacar Gestão; o motorista, o claro,
 * com painéis sólidos para ler no sol. O tema é aplicado no <html> (data-tema) e lembrado no aparelho, para a tela
 * de entrada abrir com a cara de quem usou o aparelho por último.
 */
export type Tema = 'claro' | 'escuro'

const CHAVE = 'gestao-frota:tema'

export function temaDoPapel(papel: string | undefined): Tema {
  return papel === 'MOTORISTA' ? 'claro' : 'escuro'
}

export function aplicarTema(tema: Tema) {
  document.documentElement.dataset.tema = tema
  try { localStorage.setItem(CHAVE, tema) } catch { /* modo privado: só não lembra */ }
}

export function temaGuardado(): Tema {
  try { return localStorage.getItem(CHAVE) === 'claro' ? 'claro' : 'escuro' } catch { return 'escuro' }
}
