import { useEffect, useState } from 'react'
import {
  aoMudarInstalacao, armazenamentoLocal, conviteDispensado, dispensarConvite, formatarBytes, instalar,
  pedirPersistencia, situacaoAtual, type Armazenamento, type Situacao,
} from '../servicos/instalacao.ts'
import { Botao } from './ui.tsx'

function useSituacao(): Situacao {
  const [situacao, setSituacao] = useState<Situacao>(situacaoAtual)
  useEffect(() => aoMudarInstalacao(() => setSituacao(situacaoAtual())), [])
  return situacao
}

/** Os passos do Safari, com os nomes exatos que aparecem no iPhone. */
function PassosDoIphone() {
  return (
    <ol className="list-decimal pl-6">
      <li>Abra este endereço no <strong>Safari</strong>.</li>
      <li>Toque em <strong>Compartilhar</strong> (o quadrado com a seta para cima).</li>
      <li>Escolha <strong>Adicionar à Tela de Início</strong> e depois <strong>Adicionar</strong>.</li>
    </ol>
  )
}

/** Convite discreto no topo das telas, até a pessoa instalar ou tocar em "Agora não" (volta em 30 dias). */
export function ConviteDeInstalacao() {
  const situacao = useSituacao()
  const [dispensado, setDispensado] = useState(() => conviteDispensado())
  if (dispensado || (situacao !== 'PODE_INSTALAR' && situacao !== 'IPHONE_SEM_INSTALAR')) return null
  return (
    <section aria-labelledby="t-instalar" className="flex flex-col gap-3 border-l-8 border-placa bg-superficie p-4 print:hidden">
      <h2 id="t-instalar" className="font-semibold">Instale o aplicativo neste aparelho</h2>
      <p className="max-w-prose">
        Ele abre pelo ícone, funciona sem internet e o celular guarda os seus registros com mais segurança.
      </p>
      {situacao === 'IPHONE_SEM_INSTALAR' && <PassosDoIphone />}
      <div className="flex flex-wrap gap-2">
        {situacao === 'PODE_INSTALAR' && <Botao onClick={() => void instalar()}>Instalar aplicativo</Botao>}
        <Botao variante="secundario" onClick={() => { dispensarConvite(); setDispensado(true) }}>Agora não</Botao>
      </div>
    </section>
  )
}

/** Seção de "Minha conta": instalação e o espaço que os dados ocupam neste aparelho. */
export function EsteAparelho() {
  const situacao = useSituacao()
  const [arm, setArm] = useState<Armazenamento | null>(null)
  const ler = () => void armazenamentoLocal().then(setArm)
  useEffect(ler, [])
  return (
    <section className="flex flex-col gap-4 bg-superficie px-4 py-5">
      <h2 className="text-xl font-bold">Este aparelho</h2>
      <p>
        {situacao === 'INSTALADO' ? 'Aplicativo instalado: aberto pelo ícone da tela inicial.'
          : 'Aberto pelo navegador (o aplicativo não está instalado ou foi aberto fora do ícone).'}
      </p>
      {situacao === 'PODE_INSTALAR' && <Botao className="self-start" onClick={() => void instalar()}>Instalar aplicativo</Botao>}
      {situacao === 'IPHONE_SEM_INSTALAR' && <PassosDoIphone />}
      {arm && (
        <>
          <p>
            {arm.persistente === true && 'Os dados deste aparelho estão protegidos: o navegador não os apaga sozinho.'}
            {arm.persistente === false && 'O navegador ainda pode apagar os dados deste aparelho se faltar espaço.'}
            {arm.persistente === null && 'Este navegador não informa se protege os dados guardados.'}
          </p>
          {arm.persistente === false && (
            <Botao variante="secundario" className="self-start" onClick={() => void pedirPersistencia().then(ler)}>
              Proteger os dados
            </Botao>
          )}
          {arm.usadoBytes !== null && (
            <p className="text-sm text-asfalto-suave">
              Em uso: {formatarBytes(arm.usadoBytes)}
              {arm.cotaBytes ? ` de ${formatarBytes(arm.cotaBytes)} disponíveis para o aplicativo.` : '.'}
            </p>
          )}
        </>
      )}
    </section>
  )
}
