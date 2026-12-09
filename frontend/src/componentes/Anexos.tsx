import { useEffect, useRef, useState } from 'react'
import {
  abrirAnexo, enviarAnexo, formatarTamanho, removerAnexo, TIPOS_ACEITOS, type Alvo, type Anexo,
} from '../servicos/anexos.ts'
import type { AnexosDaViagem } from './useAnexosDaViagem.ts'
import { FormMotivo } from './Lancamentos.tsx'
import { Aviso, Botao, CLASSE_BOTAO_LINK } from './ui.tsx'
import { useExecucao } from './useExecucao.ts'

/** Uma linha só, embaixo do título da seção, quando os anexos não estão disponíveis agora. */
export function AvisoDosAnexos({ anexos }: { anexos: AnexosDaViagem }) {
  if (anexos.situacao === 'SEM_INTERNET') {
    return <p className="text-sm text-asfalto-suave">Os anexos (fotos e PDFs dos comprovantes) aparecem com internet.</p>
  }
  if (anexos.situacao === 'ERRO') return <p className="text-sm text-asfalto-suave">Anexos: {anexos.erro}</p>
  if (anexos.situacao === 'OK' && anexos.lista && !anexos.lista.ativo) {
    return <p className="text-sm text-asfalto-suave">Os anexos de comprovantes ainda não foram configurados no servidor.</p>
  }
  return null
}

/**
 * Anexos de uma despesa ou de um recebimento: ver, anexar (foto ou PDF) e remover com motivo. Quem pode o quê vem
 * da tela; o servidor confere tudo de novo.
 */
export function AnexosDoLancamento({ anexos, alvo, alvoId, podeAnexar, pendente = false, podeRemover }: {
  anexos: AnexosDaViagem; alvo: Alvo; alvoId: string; podeAnexar: boolean
  /** O lançamento ainda está só no aparelho: o servidor não o conhece, então ainda não dá para anexar. */
  pendente?: boolean
  podeRemover: (a: Anexo) => boolean
}) {
  const { erro, ocupado, executar } = useExecucao()
  const entrada = useRef<HTMLInputElement>(null)
  if (anexos.situacao !== 'OK' || !anexos.lista?.ativo) return null
  const meus = anexos.lista.anexos.filter((a) => a.alvo === alvo && a.alvoId === alvoId)
  return (
    <div className="mt-2 flex flex-col gap-2">
      {meus.length > 0 && (
        <ul className="flex flex-col gap-2" aria-label="Anexos">
          {meus.map((a) => (
            <ItemDoAnexo key={a.id} anexo={a} podeRemover={podeRemover(a)} aoRemover={anexos.recarregar} />
          ))}
        </ul>
      )}
      {podeAnexar && pendente && (
        <p className="text-sm text-asfalto-suave">Para anexar o comprovante, espere este lançamento ser enviado.</p>
      )}
      {podeAnexar && !pendente && meus.length < 10 && (
        <div>
          <label className={`${CLASSE_BOTAO_LINK} cursor-pointer ${ocupado ? 'pointer-events-none opacity-50' : ''}`}>
            {ocupado ? 'Enviando…' : 'Anexar foto ou PDF'}
            <input ref={entrada} type="file" accept={TIPOS_ACEITOS} className="sr-only" disabled={ocupado}
              onChange={(e) => {
                const arquivo = e.target.files?.[0]
                if (!arquivo) return
                void executar(async () => {
                  try {
                    await enviarAnexo(alvo, alvoId, arquivo)
                    await anexos.recarregar()
                  } finally {
                    if (entrada.current) entrada.current.value = ''
                  }
                })
              }} />
          </label>
        </div>
      )}
      {erro && <Aviso tipo="erro">{erro}</Aviso>}
    </div>
  )
}

function ItemDoAnexo({ anexo: a, podeRemover, aoRemover }: {
  anexo: Anexo; podeRemover: boolean; aoRemover: () => Promise<void>
}) {
  const [url, setUrl] = useState<string | null>(null)
  const { erro, ocupado, executar } = useExecucao()
  useEffect(() => () => {
    if (url) URL.revokeObjectURL(url)
  }, [url])
  const foto = a.tipo.startsWith('image/')
  return (
    <li className="rounded-2xl border-2 border-linha px-3 py-2">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <p className="min-w-0 break-words text-sm">
          <span className="font-semibold">{foto ? 'Foto' : 'PDF'}:</span> {a.nomeOriginal}{' '}
          <span className="text-asfalto-suave">({formatarTamanho(a.tamanhoBytes)})</span>
        </p>
        {!url && (
          <Botao variante="secundario" disabled={ocupado}
            onClick={() => void executar(async () => setUrl(URL.createObjectURL(await abrirAnexo(a.id))))}>
            {ocupado ? 'Abrindo…' : foto ? 'Ver foto' : 'Carregar PDF'}
          </Botao>
        )}
        {url && !foto && (
          // O toque no link abre o PDF (um gesto da pessoa: o navegador não bloqueia a janela nova).
          <a className={CLASSE_BOTAO_LINK} href={url} target="_blank" rel="noopener" download={a.nomeOriginal}>Abrir PDF</a>
        )}
      </div>
      {url && foto && (
        <img src={url} alt={`Comprovante: ${a.nomeOriginal}`} className="mt-2 max-h-[70vh] w-auto max-w-full rounded-xl" />
      )}
      {erro && <Aviso tipo="erro">{erro}</Aviso>}
      {podeRemover && (
        <FormMotivo titulo="Remover anexo" botao="Remover anexo" perigo compacto
          ajuda="Pelo menos 5 caracteres. O arquivo não é apagado: some da lista e fica registrado quem removeu."
          aoEnviar={async (motivo) => {
            await removerAnexo(a.id, motivo)
          }}
          aoConcluir={() => void aoRemover()} />
      )}
    </li>
  )
}
