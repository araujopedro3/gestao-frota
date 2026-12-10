/**
 * Tema da interface (etapa 10.5, D-052): o gestor usa o escuro, inspirado no Lavacar Gestão; o motorista, o claro,
 * com painéis sólidos para ler no sol. O tema é aplicado no <html> (data-tema) e lembrado no aparelho, para o app
 * logado abrir sem piscar. As telas sem login (entrar, criar conta, recuperar senha) usam sempre o escuro, o padrão
 * do sistema (pedido do dono em 09/12/2026).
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

/** Telas sem login: sempre o escuro, sem trocar o tema lembrado (o do motorista continua claro ao entrar). */
export function aplicarTemaDaEntrada() {
  document.documentElement.dataset.tema = 'escuro'
}

export function temaGuardado(): Tema {
  try { return localStorage.getItem(CHAVE) === 'claro' ? 'claro' : 'escuro' } catch { return 'escuro' }
}
