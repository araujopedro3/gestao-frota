import { describe, expect, it } from 'vitest'
import { escala, moedaCompacta, nomeDoMes, periodoDoAtalho } from './painel.ts'

describe('atalhos de período', () => {
  it('este mês vai do dia 1 até hoje', () => {
    expect(periodoDoAtalho('este-mes', '2026-12-09')).toEqual({ de: '2026-12-01', ate: '2026-12-09' })
  })

  it('mês passado fecha no último dia, inclusive em fevereiro bissexto e na virada do ano', () => {
    expect(periodoDoAtalho('mes-passado', '2028-03-15')).toEqual({ de: '2028-02-01', ate: '2028-02-29' })
    expect(periodoDoAtalho('mes-passado', '2027-01-05')).toEqual({ de: '2026-12-01', ate: '2026-12-31' })
  })

  it('últimos 6 meses contam o mês atual e atravessam o ano', () => {
    expect(periodoDoAtalho('seis-meses', '2027-02-10')).toEqual({ de: '2026-09-01', ate: '2027-02-10' })
  })

  it('este ano começa em 1º de janeiro', () => {
    expect(periodoDoAtalho('este-ano', '2026-12-09')).toEqual({ de: '2026-01-01', ate: '2026-12-09' })
  })
})

describe('eixo dos gráficos', () => {
  it('usa números redondos que cobrem o maior valor', () => {
    expect(escala(13400)).toEqual([0, 5000, 10000, 15000])
    expect(escala(10000)).toEqual([0, 5000, 10000])
    expect(escala(45.5)).toEqual([0, 20, 40, 60])
  })

  it('sem valores, só o zero', () => {
    expect(escala(0)).toEqual([0])
  })

  it('nomes curtos para mês e eixo', () => {
    expect(nomeDoMes('2026-11')).toBe('nov/26')
    expect(moedaCompacta(15000)).toBe('R$ 15 mil')   // espaço inquebrável entre o número e "mil"
  })
})
