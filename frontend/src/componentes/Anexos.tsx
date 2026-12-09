import { useEffect, useRef, useState } from 'react'
import { MAXIMO_POR_LANCAMENTO, type AnexoNaFila } from '../dados-locais/anexosNaFila.ts'
import {
  abrirAnexo, formatarTamanho, removerAnexo, TIPOS_ACEITOS, type Alvo, type Anexo,
} from '../servicos/anexos.ts'
import type { AnexosDaViagem } from './useAnexosDaViagem.ts'
import { FormMotivo } from './Lancamentos.tsx'
import { Aviso, Botao, CLASSE_BOTAO_LINK } from './ui.tsx'
import { useExecucao } from './useExecucao.ts'

/** Uma linha só, embaixo do título da seção, quando os anexos já enviados não estão disponíveis agora. */
export function AvisoDosAnexos({ anexos }: { anexos: AnexosDaViagem }) {
  if (anexos.situacao === 'SEM_INTERNET') {
    return (
      <p className="text-sm text-asfalto-suave">
        {anexos.ativo
          ? 'Sem internet: os anexos já enviados aparecem quando a conexão voltar. Fotos novas ficam guardadas neste aparelho e são enviadas depois.'
          : 'Os anexos (fotos e PDFs dos comprovantes) aparecem com internet.'}
      </p>
    )
  }
  if (anexos.situacao === 'ERRO') return <p className="text-sm text-asfalto-suave">Anexos: {anexos.erro}</p>
  if (anexos.situacao === 'OK' && anexos.ativo === false) {
    return <p className="text-sm text-asfalto-suave">Os anexos de comprovantes ainda não foram configurados no servidor.</p>
  }
  return null
}

/**
 * Anexos de uma despesa ou de um recebimento: ver, anexar (foto ou PDF) e remover com motivo. O arquivo novo vai
 * primeiro para a fila do aparelho (10.8b) e sobe sozinho, mesmo que tenha sido tirado sem sinal. Quem pode o quê
 * vem da tela; o servidor confere tudo de novo.
 */
export function AnexosDoLancamento({ anexos, alvo, alvoId, podeAnexar, pendente = false, podeRemover }: {
  anexos: AnexosDaViagem; alvo: Alvo; alvoId: string; podeAnexar: boolean
  /** O lançamento ainda está só no aparelho: o anexo espera o lançamento chegar ao servidor. */
  pendente?: boolean
  podeRemover: (a: Anexo) => boolean
}) {
  const { erro, ocupado, executar } = useExecucao()
  const entrada = useRef<HTMLInputElement>(null)
  const doServidor = (anexos.lista?.anexos ?? []).filter((a) => a.alvo === alvo && a.alvoId === alvoId)
  const enviados = new Set(doServidor.map((a) => a.id))
  const naFila = anexos.naFila.filter((a) => a.alvo === alvo && a.alvoId === alvoId && !enviados.has(a.id))
  if (anexos.ativo !== true && naFila.length === 0) return null
  const esperando = naFila.filter((a) => a.situacao === 'ESPERANDO').length
  const cabeMais = doServidor.length + esperando < MAXIMO_POR_LANCAMENTO
  return (
    <div className="mt-2 flex flex-col gap-2">
      {(doServidor.length > 0 || naFila.length > 0) && (
        <ul className="flex flex-col gap-2" aria-label="Anexos">
          {doServidor.map((a) => (
            <ItemDoAnexo key={a.id} anexo={a} podeRemover={podeRemover(a)} aoRemover={anexos.recarregar} />
          ))}
          {naFila.map((a) => (
            <ItemNaFila key={a.id} anexo={a} pendente={pendente} aoDescartar={() => anexos.descartar(a.id)} />
          ))}
        </ul>
      )}
      {podeAnexar && anexos.ativo === true && cabeMais && (
        <div>
          <label className={`${CLASSE_BOTAO_LINK} cursor-pointer ${ocupado ? 'pointer-events-none opacity-50' : ''}`}>
            {ocupado ? 'Guardando…' : 'Anexar foto ou PDF'}
            <input ref={entrada} type="file" accept={TIPOS_ACEITOS} className="sr-only" disabled={ocupado}
              onChange={(e) => {
                const arquivo = e.target.files?.[0]
                if (!arquivo) return
                void executar(async () => {
                  try {
                    await anexos.anexar(alvo, alvoId, arquivo)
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

/** Anexo que ainda está só no aparelho: esperando envio, ou recusado pelo servidor (com o motivo e "Descartar"). */
function ItemNaFila({ anexo: a, pendente, aoDescartar }: {
  anexo: AnexoNaFila; pendente: boolean; aoDescartar: () => Promise<void>
}) {
  const [url, setUrl] = useState<string | null>(null)
  const [confirmando, setConfirmando] = useState(false)
  useEffect(() => () => {
    if (url) URL.revokeObjectURL(url)
  }, [url])
  const foto = a.tipo.startsWith('image/')
  const recusado = a.situacao === 'RECUSADO'
  return (
    <li className={`rounded-2xl border-2 px-3 py-2 ${recusado ? 'border-sinal' : 'border-dashed border-faixa'}`}>
      <div className="flex flex-wrap items-center justify-between gap-2">
        <p className="min-w-0 break-words text-sm">
          <span className="font-semibold">{foto ? 'Foto' : 'PDF'}:</span> {a.nome}{' '}
          <span className="text-asfalto-suave">({formatarTamanho(a.tamanho)})</span>
        </p>
        {!url && (
          <Botao variante="secundario"
            onClick={() => setUrl(URL.createObjectURL(new Blob([a.bytes], { type: a.tipo })))}>
            {foto ? 'Ver foto' : 'Carregar PDF'}
          </Botao>
        )}
        {url && !foto && (
          <a className={CLASSE_BOTAO_LINK} href={url} target="_blank" rel="noopener" download={a.nome}>Abrir PDF</a>
        )}
      </div>
      {recusado
        ? <p className="text-sm font-semibold text-sinal">Não enviado: {a.erro}</p>
        : (
          <p className="text-sm text-asfalto-suave">
            {pendente ? 'Guardado neste aparelho. Será enviado depois deste lançamento.' : 'Guardado neste aparelho, aguardando envio.'}
          </p>
        )}
      {url && foto && (
        <img src={url} alt={`Comprovante: ${a.nome}`} className="mt-2 max-h-[70vh] w-auto max-w-full rounded-xl" />
      )}
      {!confirmando && (
        <button type="button" className={`${CLASSE_BOTAO_LINK} mt-1`} onClick={() => setConfirmando(true)}>
          Descartar
        </button>
      )}
      {confirmando && (
        <div className="mt-2 flex flex-wrap items-center gap-2">
          <span className="text-sm">Descartar este arquivo? Ele sai deste aparelho{recusado ? '' : ' sem ser enviado'}.</span>
          <Botao variante="perigo" onClick={() => void aoDescartar()}>Descartar</Botao>
          <Botao variante="secundario" onClick={() => setConfirmando(false)}>Manter</Botao>
        </div>
      )}
    </li>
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
