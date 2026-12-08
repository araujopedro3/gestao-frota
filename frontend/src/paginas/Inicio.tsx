import { useSessao } from '../sessao/contexto.ts'

export default function Inicio() {
  const { usuario } = useSessao()
  return (
    <>
      <h1 className="text-3xl font-bold">Olá, {usuario?.nome.split(' ')[0]}</h1>
      <p className="max-w-prose text-asfalto-suave">
        {usuario?.papel === 'GESTOR'
          ? 'Caminhões, viagens e relatórios vão aparecer aqui. Por enquanto, aprove os motoristas na aba Usuários.'
          : 'Suas viagens vão aparecer aqui.'}
      </p>
    </>
  )
}
