#!/usr/bin/env bash
# Medições da POC (Fase 1). Uso:
#   scripts/medir.sh <url-base> <comando>
# Comandos:
#   acordar      mede o tempo da 1ª resposta de /health (Render acordando) e, em seguida, de /health/db (Neon acordando)
#   db           uma chamada a /health/db
#   memoria      uma leitura de /poc/memoria
#   carga N      N chamadas sucessivas alternando /health/db e POST /poc/registros (precisa POC_TOKEN), com memória antes e depois
set -u
BASE="${1:?url-base}"; CMD="${2:?comando}"
agora() { date -u +%Y-%m-%dT%H:%M:%SZ; }

tempo() { # imprime "http_code tempo_total_s" e o corpo em seguida
  curl -s -o /tmp/poc_corpo.$$ -w '%{http_code} %{time_total}' --max-time "${3:-180}" -X "${2:-GET}" ${POC_TOKEN:+-H "X-Poc-Token: $POC_TOKEN"} "$BASE$1"
  echo " $(cat /tmp/poc_corpo.$$ 2>/dev/null)"; rm -f /tmp/poc_corpo.$$
}

case "$CMD" in
  acordar)
    echo "[$(agora)] /health    -> $(tempo /health GET 300)"
    echo "[$(agora)] /health/db -> $(tempo /health/db GET 120)"
    echo "[$(agora)] /health/db -> $(tempo /health/db GET 120)  (2ª chamada, já acordado)"
    ;;
  db) echo "[$(agora)] /health/db -> $(tempo /health/db)";;
  memoria) echo "[$(agora)] memoria -> $(tempo /poc/memoria)";;
  carga)
    N="${3:-200}"
    echo "[$(agora)] antes  -> $(tempo /poc/memoria)"
    ok=0; falha=0; soma=0; max=0
    for i in $(seq 1 "$N"); do
      if (( i % 2 )); then r=$(tempo /health/db GET 30); else r=$(tempo /poc/registros POST 30); fi
      codigo=${r%% *}; t=$(echo "$r" | awk '{print $2}')
      if [[ "$codigo" == 200 ]]; then ok=$((ok+1)); else falha=$((falha+1)); fi
      ms=$(awk -v t="$t" 'BEGIN{printf "%d", t*1000}'); soma=$((soma+ms)); (( ms > max )) && max=$ms
    done
    echo "[$(agora)] carga N=$N ok=$ok falha=$falha media_ms=$((soma/N)) max_ms=$max"
    echo "[$(agora)] depois -> $(tempo /poc/memoria)"
    ;;
  *) echo "comando desconhecido: $CMD"; exit 2;;
esac
