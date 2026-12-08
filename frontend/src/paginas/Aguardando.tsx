import { Link } from 'react-router'
import { Aviso } from '../componentes/ui.tsx'
import { TelaAvulsa } from '../componentes/TelaAvulsa.tsx'

export default function Aguardando() {
  return (
    <TelaAvulsa titulo="Conta aguardando aprovação">
      <Aviso tipo="atencao">
        Sua conta foi criada, mas só funciona depois que o gestor aprovar. Avise o gestor e tente entrar depois.
      </Aviso>
      <Link to="/entrar" className="font-semibold text-placa underline underline-offset-4">Voltar para a entrada</Link>
    </TelaAvulsa>
  )
}
