#!/usr/bin/env bash
# Sobe o banco e o sistema neste computador:  ./rodar-local.sh
# Na primeira vez cria o .env com senhas aleatórias e liga o modo simulado da Woovi.
set -euo pipefail
cd "$(dirname "$0")"

aleatorio() { openssl rand -hex "$1"; }

if [ ! -f .env ]; then
  (
    umask 077
    sed -e "s|^DATABASE_PASSWORD=.*|DATABASE_PASSWORD=$(aleatorio 16)|" \
        -e "s|^JWT_SECRET=.*|JWT_SECRET=$(aleatorio 32)|" \
        -e "s|^ADMIN_EMAIL=.*|ADMIN_EMAIL=admin@sementinha.local|" \
        -e "s|^ADMIN_PASSWORD=.*|ADMIN_PASSWORD=$(aleatorio 8)|" \
        -e "s|^WOOVI_SIMULATED=.*|WOOVI_SIMULATED=true|" .env.example > .env
  )
  echo "Criei o arquivo .env."
fi
valor() { sed -n "s/^$1=//p" .env | tail -1; }

aberta() { (exec 3<>/dev/tcp/127.0.0.1/5435) 2>/dev/null; }
if ! aberta; then
  if docker info >/dev/null 2>&1; then
    docker compose up -d --wait postgres
  else
    # Sem Docker: um PostgreSQL só deste projeto, na pasta .banco-local.
    bin=$(ls -d /usr/lib/postgresql/*/bin 2>/dev/null | sort -V | tail -1 || true)
    [ -n "$bin" ] || { echo "Instale o Docker ou o PostgreSQL."; exit 1; }
    if [ ! -d .banco-local ]; then
      "$bin/initdb" -D .banco-local -U "$(valor DATABASE_USERNAME)" -E UTF8 --locale=C.UTF-8 \
        --auth=scram-sha-256 --pwfile=<(valor DATABASE_PASSWORD) >/dev/null
    fi
    "$bin/pg_ctl" -D .banco-local -w -l .banco-local/servidor.log \
      -o "-p 5435 -c listen_addresses=127.0.0.1 -c unix_socket_directories=''" start >/dev/null
    export PGPASSWORD; PGPASSWORD=$(valor DATABASE_PASSWORD)
    "$bin/createdb" -h 127.0.0.1 -p 5435 -U "$(valor DATABASE_USERNAME)" sementinha 2>/dev/null || true
    unset PGPASSWORD
  fi
fi

if [ -z "${JAVA_HOME:-}" ] && ! command -v java >/dev/null; then
  JAVA_HOME=$(ls -d "$HOME"/.jdks/*21* 2>/dev/null | head -1 || true)
  [ -n "$JAVA_HOME" ] || { echo "Instale o Java 21."; exit 1; }
  export JAVA_HOME
fi

porta=$(valor PORT)
echo
echo "Painel:  http://localhost:${porta:-8090}/painel/"
echo "Swagger: http://localhost:${porta:-8090}/swagger-ui.html"
echo "Login:   $(valor ADMIN_EMAIL)   (a senha inicial está em ADMIN_PASSWORD, no arquivo .env)"
echo "Para parar: Ctrl+C"
echo
# Só este computador acessa.
export SERVER_ADDRESS=127.0.0.1
exec ./mvnw -q -DskipTests spring-boot:run
