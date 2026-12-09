/**
 * Faixa de aviso do backup (Fase 8, D-041). A situação vem pronta do servidor (GET /api/gestor/backup); aqui só se
 * escolhem as frases. Só o gestor recebe esse estado.
 */
import { formatarDataHora } from './formato.ts'

export interface Execucao { em: string; sucesso: boolean; etapa: string | null }

export interface EstadoBackup {
  situacao: 'OK' | 'NUNCA' | 'FALHOU' | 'ATRASADO'
  ultimoSucessoEm: string | null
  ultimaExecucao: Execucao | null
  ultimoTesteRestauracao: Execucao | null
}

export interface Aviso { titulo: string; detalhe: string }

const ETAPAS: Record<string, string> = {
  preparacao: 'preparação',
  validacao: 'conferência do ambiente (chave, Google Drive ou banco)',
  exportacao: 'exportação do banco',
  compactacao: 'compactação',
  criptografia: 'criptografia',
  'espaco-externo': 'espaço no Google Drive',
  envio: 'envio ao Google Drive',
  verificacao: 'conferência da cópia enviada',
  promocao: 'cópias semanal e mensal',
  retencao: 'limpeza das cópias antigas',
  'teste-restauracao': 'teste de restauração',
}

function ultimoSucesso(e: EstadoBackup): string {
  return e.ultimoSucessoEm
    ? `Último backup bem-sucedido: ${formatarDataHora(e.ultimoSucessoEm)}.`
    : 'Nenhum backup foi concluído até agora.'
}

/** Null quando não há nada a avisar. A falha do teste mensal de restauração também avisa: backup sem restauração testada não vale. */
export function avisoDoBackup(e: EstadoBackup): Aviso | null {
  if (e.situacao === 'NUNCA') {
    return {
      titulo: 'Os dados ainda não têm cópia de segurança automática.',
      detalhe: 'O backup diário ainda não foi executado. A configuração está no guia do backup (docs/BACKUP.md).',
    }
  }
  if (e.situacao === 'FALHOU' && e.ultimaExecucao) {
    const etapa = ETAPAS[e.ultimaExecucao.etapa ?? ''] ?? e.ultimaExecucao.etapa ?? 'etapa desconhecida'
    return {
      titulo: `O último backup falhou em ${formatarDataHora(e.ultimaExecucao.em)} (${etapa}).`,
      detalhe: `${ultimoSucesso(e)} O detalhe do erro está no registro do GitHub Actions.`,
    }
  }
  if (e.situacao === 'ATRASADO') {
    return {
      titulo: 'O backup automático não roda há mais de 36 horas.',
      detalhe: `${ultimoSucesso(e)} Confira se o agendamento do GitHub Actions continua ativo.`,
    }
  }
  if (e.ultimoTesteRestauracao && !e.ultimoTesteRestauracao.sucesso) {
    return {
      titulo: `O teste de restauração de ${formatarDataHora(e.ultimoTesteRestauracao.em)} falhou.`,
      detalhe: 'Os backups estão sendo feitos, mas a última tentativa de recuperá-los não deu certo. Veja o registro do GitHub Actions.',
    }
  }
  return null
}

/** Espaço no banco (Fase 9): GET /api/gestor/espaco. */
export interface EspacoNoBanco { situacao: 'OK' | 'ATENCAO' | 'CRITICO'; usadoBytes: number; limiteBytes: number; percentual: number }

export function avisoDoEspaco(e: EspacoNoBanco): Aviso | null {
  if (e.situacao === 'OK') return null
  const mb = (b: number) => `${Math.round(b / (1024 * 1024)).toLocaleString('pt-BR')} MB`
  const uso = `${e.percentual}% usado (${mb(e.usadoBytes)} de ${mb(e.limiteBytes)}).`
  return e.situacao === 'CRITICO'
    ? { titulo: 'O banco de dados está quase cheio', detalhe: `${uso} Ao encher, nada novo é gravado. Veja docs/OPERACAO.md.` }
    : { titulo: 'O banco de dados está enchendo', detalhe: `${uso} Planeje o arquivamento ou a mudança de plano.` }
}
