import { api, lerArquivo } from './api.ts'

/** Anexos de comprovantes (etapa 10.8, D-057). O envio passa pela fila do aparelho (dados-locais/anexosNaFila.ts). */
export type Alvo = 'DESPESA' | 'RECEBIMENTO'

export interface Anexo {
  id: string
  alvo: Alvo
  alvoId: string
  tipo: string
  tamanhoBytes: number
  nomeOriginal: string
  enviadoEm: string
  enviadoPorVoce: boolean
}

export interface ListaDeAnexos {
  /** Falso quando o Drive ainda não foi configurado no servidor. */
  ativo: boolean
  anexos: Anexo[]
}

export const TAMANHO_MAXIMO = 5 * 1024 * 1024
/** Lado maior da foto depois de reduzida: lê bem um cupom fiscal e fica perto de 300 KB. */
export const LADO_MAXIMO = 1600
export const TIPOS_ACEITOS = 'image/jpeg,image/png,image/webp,application/pdf,image/*'

export function listarAnexos(viagemId: string): Promise<ListaDeAnexos> {
  return api<ListaDeAnexos>('GET', `/anexos?viagemId=${encodeURIComponent(viagemId)}`)
}

export function abrirAnexo(id: string): Promise<Blob> {
  return lerArquivo(`/anexos/${id}/arquivo`)
}

export function removerAnexo(id: string, motivo: string): Promise<void> {
  return api<void>('POST', `/anexos/${id}/remover`, { motivo })
}

/** Reduz mantendo a proporção; nunca aumenta. */
export function dimensoesReduzidas(largura: number, altura: number, maximo = LADO_MAXIMO): { largura: number; altura: number } {
  const maior = Math.max(largura, altura)
  if (maior <= maximo) return { largura, altura }
  const fator = maximo / maior
  return { largura: Math.round(largura * fator), altura: Math.round(altura * fator) }
}

/**
 * Prepara o arquivo para o envio: foto vira JPEG reduzido (cerca de 300 KB; a foto do celular tem 3 a 8 MB);
 * PDF vai como está. Se o navegador não conseguir ler a foto (ex.: HEIC em navegador sem suporte), vai a original,
 * e o servidor recusa o que não for JPEG, PNG, WebP ou PDF com uma mensagem clara.
 */
export async function prepararArquivo(arquivo: File): Promise<Blob> {
  if (!arquivo.type.startsWith('image/') || typeof createImageBitmap === 'undefined') return arquivo
  let imagem: ImageBitmap
  try {
    imagem = await createImageBitmap(arquivo, { imageOrientation: 'from-image' })
  } catch {
    return arquivo
  }
  const { largura, altura } = dimensoesReduzidas(imagem.width, imagem.height)
  const tela = document.createElement('canvas')
  tela.width = largura
  tela.height = altura
  const ctx = tela.getContext('2d')
  if (!ctx) return arquivo
  ctx.drawImage(imagem, 0, 0, largura, altura)
  imagem.close()
  const reduzida = await new Promise<Blob | null>((ok) => tela.toBlob(ok, 'image/jpeg', 0.8))
  // Se a "redução" ficou maior (ex.: PNG pequeno de tela), vai a original.
  return reduzida && reduzida.size < arquivo.size ? reduzida : arquivo
}

/** Nome que acompanha o arquivo: a foto reduzida vira .jpg. */
export function nomeDoEnvio(original: string, enviado: Blob): string {
  if (enviado.type !== 'image/jpeg' || /\.jpe?g$/i.test(original)) return original || 'anexo'
  return `${(original || 'foto').replace(/\.[^.]*$/, '')}.jpg`
}

/**
 * Envia um arquivo já preparado. O ID vem da fila do aparelho (10.8b) e é o mesmo em todas as tentativas: se a
 * resposta se perder, o reenvio não duplica o anexo (o servidor devolve o que já tinha).
 */
export function enviarArquivo(id: string, alvo: Alvo, alvoId: string, conteudo: Blob, nome: string): Promise<Anexo> {
  const corpo = new FormData()
  corpo.append('id', id)
  corpo.append('alvo', alvo)
  corpo.append('alvoId', alvoId)
  corpo.append('arquivo', conteudo, nome)
  return api<Anexo>('POST', '/anexos', corpo, 120_000)
}

export function formatarTamanho(bytes: number): string {
  if (bytes < 1024 * 1024) return `${Math.max(1, Math.round(bytes / 1024))} KB`
  return `${(bytes / (1024 * 1024)).toFixed(1).replace('.', ',')} MB`
}
