/**
 * Marca do Gestão de Frota (etapa 10.5): um caminhão em traço claro sobre um ladrilho grafite, com contorno
 * turquesa e um trecho de estrada. Mesmo espírito do ladrilho do Lavacar Gestão, desenho próprio.
 * O mesmo desenho gera os ícones do aplicativo instalado (public/icone.svg).
 */
export function Marca({ className = 'size-11' }: { className?: string }) {
  return (
    <svg viewBox="0 0 64 64" aria-hidden="true" className={`shrink-0 drop-shadow-[0_0_10px_rgba(45,212,191,0.35)] ${className}`}>
      <rect x="1.5" y="1.5" width="61" height="61" rx="16" fill="#131b2e" stroke="#2dd4bf" strokeOpacity="0.55" strokeWidth="2" />
      <g fill="none" stroke="#e9edf4" strokeWidth="3" strokeLinejoin="round" strokeLinecap="round">
        <path d="M11 39V21h24v18" />
        <path d="M35 26h8.5l6.5 7.5V39" />
        <path d="M11 39h39" />
      </g>
      <path d="M38.5 29.5h5l3.2 3.8h-8.2z" fill="#5b8cff" />
      <circle cx="20" cy="40.5" r="4.5" fill="#131b2e" stroke="#e9edf4" strokeWidth="3" />
      <circle cx="42" cy="40.5" r="4.5" fill="#131b2e" stroke="#e9edf4" strokeWidth="3" />
      <path d="M10 51h8M26 51h12M46 51h8" stroke="#2dd4bf" strokeWidth="3" strokeLinecap="round" />
    </svg>
  )
}
