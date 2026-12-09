// @vitest-environment jsdom
import { cleanup, fireEvent, render, screen, within } from '@testing-library/react'
import { MemoryRouter, Route, Routes } from 'react-router'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { MenuPrincipal, type Item } from './MenuPrincipal.tsx'

const principais: Item[] = [{ para: '/painel', rotulo: 'Painel' }, { para: '/decisoes', rotulo: 'Decisões', aviso: 2 }]
const secundarios: Item[] = [{ para: '/alertas-km', rotulo: 'Alertas de KM' }, { para: '/conta', rotulo: 'Minha conta' }]

function montar(recolherNoCelular: boolean, aoSair = vi.fn()) {
  render(
    <MemoryRouter initialEntries={['/painel']}>
      <MenuPrincipal principais={principais} secundarios={secundarios} recolherNoCelular={recolherNoCelular} aoSair={aoSair} />
      <Routes>
        <Route path="/painel" element={<h1>Tela Painel</h1>} />
        <Route path="/conta" element={<h1>Tela Conta</h1>} />
      </Routes>
    </MemoryRouter>,
  )
  return { botao: screen.getByRole('button', { name: /menu/i }), aoSair }
}

describe('menu sanduíche (10.1)', () => {
  afterEach(cleanup)

  it('começa fechado e abre com Alertas de KM, Minha conta e Sair', () => {
    const { botao } = montar(false)
    expect(botao.getAttribute('aria-expanded')).toBe('false')
    expect(screen.queryByRole('navigation', { name: 'Menu' })).toBeNull()

    fireEvent.click(botao)

    const menu = screen.getByRole('navigation', { name: 'Menu' })
    expect(botao.getAttribute('aria-expanded')).toBe('true')
    expect(within(menu).getAllByRole('link').map((l) => l.textContent)).toEqual(['Alertas de KM', 'Minha conta'])
    expect(within(menu).getByRole('button', { name: 'Sair' })).toBeTruthy()
  })

  it('fecha sozinho ao trocar de tela', () => {
    const { botao } = montar(false)
    fireEvent.click(botao)
    fireEvent.click(screen.getByRole('link', { name: 'Minha conta' }))
    expect(screen.getByRole('heading').textContent).toBe('Tela Conta')
    expect(botao.getAttribute('aria-expanded')).toBe('false')
  })

  it('Esc fecha e devolve o foco ao botão', () => {
    const { botao } = montar(false)
    fireEvent.click(botao)
    fireEvent.keyDown(document, { key: 'Escape' })
    expect(botao.getAttribute('aria-expanded')).toBe('false')
    expect(document.activeElement).toBe(botao)
  })

  it('Sair fecha o menu e chama a saída (que pede confirmação se houver pendências)', () => {
    const { botao, aoSair } = montar(false)
    fireEvent.click(botao)
    fireEvent.click(screen.getByRole('button', { name: 'Sair' }))
    expect(aoSair).toHaveBeenCalledOnce()
    expect(botao.getAttribute('aria-expanded')).toBe('false')
  })

  it('gestor: as abas principais também ficam no menu, e o contador escondido aparece no botão', () => {
    const { botao } = montar(true)
    expect(botao.textContent).toContain('2')
    fireEvent.click(botao)
    const nomes = within(screen.getByRole('navigation', { name: 'Menu' })).getAllByRole('link').map((l) => l.textContent)
    expect(nomes).toEqual(['Painel', 'Decisões (2)', 'Alertas de KM', 'Minha conta'])
  })

  it('motorista: as abas ficam à vista e não entram no menu', () => {
    const { botao } = montar(false)
    expect(botao.textContent).not.toMatch(/\d/)
    expect(within(screen.getByRole('navigation', { name: 'Principal' })).getAllByRole('link')).toHaveLength(2)
  })
})
