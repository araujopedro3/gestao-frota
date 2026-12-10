#!/usr/bin/env bash
# Instala no executor do GitHub Actions (Ubuntu) as ferramentas do backup (Fase 8):
#   * cliente do PostgreSQL 18 (pg_dump/pg_restore), do repositório oficial do PostgreSQL (PGDG). Precisa ser 18,
#     a mesma versão principal do Neon: um pg_dump mais antigo que o servidor se recusa a exportar.
#   * rclone, versão fixa, conferida pelo SHA-256 gravado AQUI (não pelo arquivo de hashes baixado na hora).
# Usado pelo CI (testes) e pelos workflows de backup e de restauração.
set -euo pipefail

RCLONE_VERSAO="v1.76.0"
RCLONE_SHA256="b00f00b3266c3764413afe599d3ec316f6f43b3e0ea8a0bc1d186d2133e46df7"

sudo install -d /usr/share/postgresql-common/pgdg
sudo curl -fsSL -o /usr/share/postgresql-common/pgdg/apt.postgresql.org.asc \
  https://www.postgresql.org/media/keys/ACCC4CF8.asc
. /etc/os-release
echo "deb [signed-by=/usr/share/postgresql-common/pgdg/apt.postgresql.org.asc] https://apt.postgresql.org/pub/repos/apt ${VERSION_CODENAME}-pgdg main" \
  | sudo tee /etc/apt/sources.list.d/pgdg.list > /dev/null
sudo apt-get update -qq
sudo apt-get install -y -qq --no-install-recommends postgresql-client-18 > /dev/null
/usr/lib/postgresql/18/bin/pg_dump --version

pasta="$(mktemp -d)"
arquivo="rclone-${RCLONE_VERSAO}-linux-amd64.zip"
curl -fsSL -o "${pasta}/${arquivo}" "https://downloads.rclone.org/${RCLONE_VERSAO}/${arquivo}"
echo "${RCLONE_SHA256}  ${pasta}/${arquivo}" | sha256sum -c -
unzip -q "${pasta}/${arquivo}" -d "${pasta}"
sudo install -m 0755 "${pasta}/rclone-${RCLONE_VERSAO}-linux-amd64/rclone" /usr/local/bin/rclone
rm -rf "${pasta}"
rclone version | awk 'NR == 1'   # awk lê tudo: com head, o rclone pode levar SIGPIPE (saída 141) sob pipefail

