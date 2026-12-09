import { describe, expect, it } from 'vitest'
import { detalhesIniciais, detalhesParaApi } from './detalhesViagem.ts'

describe('detalhes da viagem (10.3)', () => {
  it('formulário vazio vira tudo null (viagem antiga continua igual)', () => {
    const r = detalhesParaApi(detalhesIniciais())
    expect(r).toEqual({ campos: {
      coletaLocal: null, coletaEndereco: null, coletaInfo: null, entregaLocal: null, entregaEndereco: null,
      entregaInfo: null, outrosValoresDescricao: null, dataPrevistaEntrega: null, valorCarga: null, outrosValores: null,
    } })
  })

  it('converte dinheiro para o formato da API e apara os textos', () => {
    const f = { ...detalhesIniciais(), coletaLocal: '  Armazém Comigo ', valorCarga: '350.000,00', outrosValores: '1.200,5',
      dataPrevistaEntrega: '2026-12-20' }
    const r = detalhesParaApi(f)
    expect(r).toMatchObject({ campos: { coletaLocal: 'Armazém Comigo', valorCarga: '350000.00', outrosValores: '1200.50',
      dataPrevistaEntrega: '2026-12-20' } })
  })

  it('valor mal digitado vira erro em texto', () => {
    expect(detalhesParaApi({ ...detalhesIniciais(), valorCarga: 'abc' })).toEqual({
      erro: 'Valor da carga: informe em reais, por exemplo 350.000,00.' })
  })

  it('ida e volta: o que veio do servidor, sem mexer, volta igual', () => {
    const doServidor = { coletaLocal: 'A', coletaEndereco: null, coletaInfo: null, entregaLocal: 'B',
      entregaEndereco: 'Rua 1', entregaInfo: null, dataPrevistaEntrega: '2026-12-20', valorCarga: '350000.00',
      outrosValores: null, outrosValoresDescricao: 'Seguro' }
    const r = detalhesParaApi(detalhesIniciais(doServidor))
    expect(r).toEqual({ campos: doServidor })
  })
})
