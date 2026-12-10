import { describe, expect, it } from 'vitest'
import { buscarViagens } from './busca.ts'

type V = Parameters<typeof buscarViagens>[0][number]

const viagem = (id: string, extra: Partial<V> = {}): V => ({
  id, origem: 'Rio Verde/GO', destino: 'Santos/SP', cliente: 'Cooperativa Agrícola', carga: 'Soja',
  caminhao: { placa: 'ABC1D23' }, dataSaida: '2026-12-09', dataChegada: null, ...extra,
})

const ids = (lista: V[]) => lista.map((v) => v.id)

describe('busca de viagens', () => {
  const lista = [
    viagem('santos'),
    viagem('penha', { origem: 'São Paulo/SP', destino: 'Penha/SC', cliente: null, carga: 'Milho',
      caminhao: { placa: 'XYZ-9876' }, dataSaida: '2026-11-03', dataChegada: '2026-11-05' }),
    viagem('do-ze', { destino: 'Paranaguá/PR', motorista: { nome: 'José da Silva' } }),
  ]

  it('sem texto (ou só espaços), devolve a lista inteira, na mesma ordem', () => {
    expect(ids(buscarViagens(lista, ''))).toEqual(['santos', 'penha', 'do-ze'])
    expect(ids(buscarViagens(lista, '   '))).toEqual(['santos', 'penha', 'do-ze'])
  })

  it('origem, destino, cliente e carga, sem diferenciar acento nem maiúscula', () => {
    expect(ids(buscarViagens(lista, 'sao paulo'))).toEqual(['penha'])
    expect(ids(buscarViagens(lista, 'PARANAGUA'))).toEqual(['do-ze'])
    expect(ids(buscarViagens(lista, 'agricola'))).toEqual(['santos', 'do-ze'])
    expect(ids(buscarViagens(lista, 'milho'))).toEqual(['penha'])
  })

  it('placa com ou sem hífen e em minúsculas', () => {
    expect(ids(buscarViagens(lista, 'xyz9876'))).toEqual(['penha'])
    expect(ids(buscarViagens(lista, 'XYZ-9876'))).toEqual(['penha'])
    expect(ids(buscarViagens(lista, 'abc-1d23'))).toEqual(['santos', 'do-ze'])
  })

  it('data de saída ou de chegada como aparece na tela', () => {
    expect(ids(buscarViagens(lista, '05/11'))).toEqual(['penha'])
    expect(ids(buscarViagens(lista, '09/12/2026'))).toEqual(['santos', 'do-ze'])
  })

  it('nome do motorista, quando a viagem traz (só a do gestor)', () => {
    expect(ids(buscarViagens(lista, 'jose'))).toEqual(['do-ze'])
  })

  it('várias palavras: todas precisam aparecer, em qualquer campo', () => {
    expect(ids(buscarViagens(lista, 'santos soja'))).toEqual(['santos'])
    expect(ids(buscarViagens(lista, 'soja paranagua'))).toEqual(['do-ze'])
    expect(ids(buscarViagens(lista, 'soja penha'))).toEqual([])
  })
})
