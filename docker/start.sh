#!/bin/bash
# Voyage-Server's container: MySQL, then the game server. The admin page's Restart ends the game server with code 75
# and it is started again here; any other end of it stops the database and the container. Stopping the container
# stops the game server first (it saves what it holds), then the database.
set -u

# MySQL, through its image's own start script, which sets an empty data folder up first (MYSQL_DATABASE).
# Tuned for 8 GiB host: 384M buffer pool, 512M redo log capacity, relaxed flush for throughput.
docker-entrypoint.sh mysqld --innodb-buffer-pool-size=384M --max-connections=100 \
  --innodb-redo-log-capacity=512M --innodb-flush-log-at-trx-commit=2 \
  > >(sed -u 's/^/[database] /') 2>&1 &
db=$!
game=

stop() {
  trap - TERM INT
  if [ -n "$game" ] && kill -0 "$game" 2>/dev/null; then echo "Stopping the game server..."; kill -TERM "$game"; wait "$game"; fi
  echo "Stopping the database..."
  kill -TERM "$db" 2>/dev/null; wait "$db" 2>/dev/null
  exit "${1:-0}"
}
trap stop TERM INT

echo "Waiting for the database..."
until mysqladmin ping -h 127.0.0.1 --silent >/dev/null 2>&1; do
  kill -0 "$db" 2>/dev/null || { echo "The database did not start."; exit 1; }
  sleep 1
done

# JVM tuned for 8 GiB host: 768 MiB max heap, 384 MiB initial, ZGC generational, string deduplication.
# ZProactive stays on so ZGC gives the heap back when idle; -XX:-ZProactive pinned it at the high-water mark.
# GC logs to /opt/server/logs/gc.log (rotated 5x10M).
mkdir -p /opt/server/logs
# HikariCP pool sizing (picked up by ServerConfig via env var fallback).
export HIKARI_MAXIMUMPOOLSIZE=50
export HIKARI_MINIMUMIDLE=10
export HIKARI_CONNECTIONTIMEOUT=30000
export HIKARI_IDLETIMEOUT=600000
export HIKARI_MAXLIFETIME=1800000
JVM_OPTS=(
  -Xms384m -Xmx768m
  -XX:+UseZGC -XX:+ZGenerational
  -XX:+UnlockExperimentalVMOptions -XX:+UseStringDeduplication
  -Xlog:gc*:file=/opt/server/logs/gc.log:time,uptime:filecount=5,filesize=10m
)

while :; do
  java "${JVM_OPTS[@]}" -jar /opt/server/voyage-server.jar &
  game=$!
  wait "$game"
  code=$?
  if [ "$code" = 75 ]; then echo "Starting the game server again..."; continue; fi
  game=
  stop "$code"
done
