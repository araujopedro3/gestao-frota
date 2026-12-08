/** Placa do caminhão em destaque, como numa placa de verdade: é por ela que todo mundo identifica o veículo. */
export function Placa({ placa, apagada = false }: { placa: string; apagada?: boolean }) {
  const formatada = /^[A-Z]{3}\d{4}$/.test(placa) ? `${placa.slice(0, 3)}-${placa.slice(3)}` : placa
  return (
    <span className={`inline-block rounded border-2 border-asfalto bg-white px-2 text-xl font-bold tracking-widest tabular-nums ${
      apagada ? 'opacity-50' : ''}`}>
      {formatada}
    </span>
  )
}
