export type Papel = 'GESTOR' | 'MOTORISTA'

export interface UsuarioLogado {
  id: string
  nome: string
  papel: Papel
}
