// @vitest-environment jsdom
import { cleanup, render, screen } from '@testing-library/react'
import { afterEach, describe, expect, it } from 'vitest'
import type { EstadoSincronizacao } from '../dados-locais/contexto.ts'
import { Indicador } from './Casca.tsx'

const tudoEnviado: EstadoSincronizacao = {
  online: true, sincronizando: false, lento: false, pendentes: 0, recusadas: 0, pendenteAntiga: false,
  ultimaSincronizacao: '2026-12-09T22:28:00-03:00', erro: null, anexosPendentes: 0, anexosRecusados: 0,
}

function mostrar(mudanca: Partial<EstadoSincronizacao>) {
  render(<Indicador estado={{ ...tudoEnviado, ...mudanca }} sincronizarAgora={() => {}} />)
}

afterEach(cleanup)

describe('faixa de sincronização', () => {
  it('some quando está tudo enviado, inclusive durante uma sincronização rápida', () => {
    mostrar({})
    expect(screen.queryByRole('status')).toBeNull()
    cleanup()
    mostrar({ sincronizando: true })
    expect(screen.queryByRole('status')).toBeNull()
  })

  it('aparece quando há registro ou anexo esperando envio', () => {
    mostrar({ pendentes: 2 })
    expect(screen.getByText('Há registros esperando envio.')).toBeTruthy()
    expect(screen.getByRole('button', { name: 'Sincronizar agora' })).toBeTruthy()
    cleanup()
    mostrar({ anexosPendentes: 1 })
    expect(screen.getByText(/1 anexo aguardando envio/)).toBeTruthy()
  })

  it('aparece sem conexão, com erro, com anexo recusado e com o servidor acordando', () => {
    mostrar({ online: false })
    expect(screen.getByText(/Sem conexão/)).toBeTruthy()
    cleanup()
    mostrar({ erro: 'O servidor não respondeu.' })
    expect(screen.getByText(/A última tentativa falhou/)).toBeTruthy()
    cleanup()
    mostrar({ anexosRecusados: 2 })
    expect(screen.getByText(/2 anexos não foram aceitos pelo servidor/)).toBeTruthy()
    cleanup()
    mostrar({ sincronizando: true, lento: true })
    expect(screen.getByText(/O servidor está acordando/)).toBeTruthy()
  })

  it('aparece enquanto o aparelho ainda não sincronizou nenhuma vez', () => {
    mostrar({ ultimaSincronizacao: null })
    expect(screen.getByText('Ainda não sincronizado neste aparelho.', { exact: false })).toBeTruthy()
  })
})
