import {
  type DetalhesNaViagem, type FormDetalhes, type ValoresNaViagem,
} from '../servicos/detalhesViagem.ts'
import { formatarData, formatarMoeda } from '../servicos/formato.ts'
import { Campo, CampoNumero, Texto } from './ui.tsx'

/** Fase 10, etapa 10.3: campos e exibição dos detalhes da viagem (regras em servicos/detalhesViagem.ts). */
/** Campos do formulário do gestor (criar e editar viagem). */
export function CamposDeDetalhes({ f, mudar }: {
  f: FormDetalhes; mudar: (nome: keyof FormDetalhes, valor: string) => void
}) {
  const campo = (nome: keyof FormDetalhes) => ({
    value: f[nome], onChange: (e: { target: { value: string } }) => mudar(nome, e.target.value),
  })
  const ponto = (prefixo: 'coleta' | 'entrega', titulo: string) => (
    <fieldset className="grid gap-4 border-2 border-linha p-3 sm:grid-cols-2">
      <legend className="px-1 font-semibold">{titulo}</legend>
      <Campo rotulo="Empresa ou local" opcional {...campo(`${prefixo}Local`)} maxLength={120} />
      <Campo rotulo="Endereço" opcional {...campo(`${prefixo}Endereco`)} maxLength={200} />
      <div className="sm:col-span-2">
        <Texto rotulo="Informações adicionais" opcional {...campo(`${prefixo}Info`)} maxLength={500} />
      </div>
    </fieldset>
  )
  return (
    <>
      {ponto('coleta', 'Coleta')}
      {ponto('entrega', 'Entrega')}
      <div className="grid gap-4 sm:grid-cols-2">
        <Campo rotulo="Data prevista de entrega" type="date" opcional {...campo('dataPrevistaEntrega')} />
      </div>
      <fieldset className="grid gap-4 border-2 border-linha p-3 sm:grid-cols-2">
        <legend className="px-1 font-semibold">Valores da carga</legend>
        <p className="text-sm text-asfalto-suave sm:col-span-2">
          Só o gestor vê. São informativos: não mudam o lucro nem o "a receber".
        </p>
        <CampoNumero rotulo="Valor da carga (R$)" casas={2} opcional {...campo('valorCarga')}
          ajuda="Valor da mercadoria, diferente do frete." />
        <CampoNumero rotulo="Outros valores (R$)" casas={2} opcional {...campo('outrosValores')} />
        <div className="sm:col-span-2">
          <Campo rotulo="Descrição dos outros valores" opcional {...campo('outrosValoresDescricao')} maxLength={500}
            ajuda="Ex.: seguro da carga, taxa de descarga." />
        </div>
      </fieldset>
    </>
  )
}

function Ponto({ titulo, local, endereco, info }: {
  titulo: string; local?: string | null; endereco?: string | null; info?: string | null
}) {
  if (!local && !endereco && !info) return null
  return (
    <div>
      <h3 className="font-semibold">{titulo}</h3>
      {local && <p>{local}</p>}
      {endereco && <p>{endereco}</p>}
      {info && <p className="text-asfalto-suave">{info}</p>}
    </div>
  )
}

/** Exibição na ficha. {@code valores} só é passado na tela do gestor. */
export function DetalhesNaFicha({ d, valores }: { d: DetalhesNaViagem; valores?: ValoresNaViagem }) {
  const temValores = valores && (valores.valorCarga || valores.outrosValores || valores.outrosValoresDescricao)
  if (!d.coletaLocal && !d.coletaEndereco && !d.coletaInfo && !d.entregaLocal && !d.entregaEndereco && !d.entregaInfo
    && !d.dataPrevistaEntrega && !temValores) return null
  return (
    <div className="mt-4 grid gap-4 border-t-2 border-linha pt-4 sm:grid-cols-2">
      <Ponto titulo="Coleta" local={d.coletaLocal} endereco={d.coletaEndereco} info={d.coletaInfo} />
      <Ponto titulo="Entrega" local={d.entregaLocal} endereco={d.entregaEndereco} info={d.entregaInfo} />
      {d.dataPrevistaEntrega && (
        <p><span className="font-semibold">Entrega prevista: </span>{formatarData(d.dataPrevistaEntrega)}</p>
      )}
      {temValores && (
        <div>
          <h3 className="font-semibold">Valores da carga</h3>
          {valores.valorCarga && <p>Valor da carga: {formatarMoeda(valores.valorCarga)}</p>}
          {valores.outrosValores && (
            <p>Outros valores: {formatarMoeda(valores.outrosValores)}
              {valores.outrosValoresDescricao ? ` (${valores.outrosValoresDescricao})` : ''}</p>
          )}
          {!valores.outrosValores && valores.outrosValoresDescricao && <p>{valores.outrosValoresDescricao}</p>}
        </div>
      )}
    </div>
  )
}
