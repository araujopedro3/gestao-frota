#!/usr/bin/env bash
# Executa pg_dump/pg_restore 17 dentro de um contêiner, para máquinas sem o cliente do PostgreSQL instalado
# (ex.: o Windows de desenvolvimento). Usado só pelos testes, via BACKUP_TESTE_PG_PREFIXO="<bash>|<este arquivo>".
# No CI e no backup de verdade, os programas são os do pacote postgresql-client-17 (sem contêiner).
#
# "localhost" vira "host.docker.internal": de dentro do contêiner, é assim que se alcança a porta publicada pelo
# PostgreSQL do Testcontainers. A senha vem por PGPASSWORD (variável de ambiente), nunca pela linha de comando.
set -euo pipefail
programa="$1"
shift
argumentos=()
for a in "$@"; do
  case "$a" in
    localhost|127.0.0.1) argumentos+=("host.docker.internal") ;;
    *) argumentos+=("$a") ;;
  esac
done
exec docker run --rm -i -e PGPASSWORD -e PGSSLMODE -e PGCONNECT_TIMEOUT postgres:17-alpine "$programa" "${argumentos[@]}"
