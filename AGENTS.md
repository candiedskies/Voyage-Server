# Voyage-Server — Agent Handbook

Last checked: **2026-12-16** for the deployed memory fix. Runtime figures below are a snapshot, not verification that the current worktree has been deployed. Repo: `candiedskies/Voyage-Server` (`origin`), upstream `comcad/Voyage-Server`.

This file is for another agent or operator checking the server. It records the current memory fix, how to verify it, what must not regress, and the deploy/rollback rules. It contains no secrets.

## 1. What runs

- One container (`voyage-server`) runs MySQL 8.4.0 and the Java 21 Voyage game server in the same container. `init: true`; `restart: on-failure`.
- Ports: login `8484`; world 1 channels `7575-7577`; admin `8585` (off without a password); DB `127.0.0.1:3307` (host-side tools only). MySQL internal `33060` is not published.
- Bind mounts: `./config.yaml -> /opt/server/config.yaml`, `./scripts -> /opt/server/scripts`, `${VOYAGE_ASSETS:-../voyage-assets} -> /opt/server/assets:ro` (assets are ~5.6 GB), `./database/docker-db-data -> /var/lib/mysql`.
- `docker/start.sh` is baked into the image at `/opt/start.sh` (Dockerfile line 20) and is the ENTRYPOINT. `config.yaml`/`scripts` are mounted, so they need a restart, not a rebuild. `start.sh` changes need a rebuild.
- Secrets: `.env` is gitignored; it holds `VOYAGE_ADMIN_PASSWORD`, `VOYAGE_BOT_API_KEY`, `VOYAGE_ASSETS`, and optional host overrides. Never commit or paste credentials or deployment addresses. `BOT_API_KEY` is environment-only; Docker maps `VOYAGE_BOT_API_KEY` to it. The DB uses an empty password in the container (`MYSQL_ALLOW_EMPTY_PASSWORD=yes`); host port `3307` is loopback-only.
- `HOST`, `LANHOST`, and `LOCALHOST` have safe loopback defaults in `config.yaml`. Set deployment-specific values locally or through `VOYAGE_HOST`, `VOYAGE_LANHOST`, and `VOYAGE_LOCALHOST`; an unset LAN address falls back to `HOST`. Docker reads the `VOYAGE_*` values from `.env`.

## 2. Current verified state (2026-12-16)

- Last checked repository history (2026-12-16): `origin/main` was at `73d0d3a3`; the memory fix `25ff5c3a` and subsequent handbook updates were in its history. Recheck refs before relying on this snapshot.
- Image: `voyage-server:latest`; `/opt/start.sh` is byte-identical to `docker/start.sh` (verified).
- Server online: log line `The Voyage server is now online after 5536 ms.`; world 0 loaded; admin page live on 8585; DB `Database is up to date, no changesets to execute.`
- Live memory: `docker stats` **1.14 GiB / 3 GiB (38.01%)** at the latest check (an earlier reading was 1.164 GiB / 3 GiB); the cgroup `memory.current` was **1,274,675,200 bytes** at that earlier check, including page cache. After a forced `GC.run`: JVM `ZHeap used 248M, capacity 384M, max capacity 768M`; Metaspace used 69,127K / committed 69,696K; class space used 7,471K / committed 7,744K.
- MySQL: `@@innodb_buffer_pool_size` **384.0000 MiB**, `@@max_connections` **100**.
- Host at the same check: `MemAvailable 2,710,824 kB`, `AnonPages 2,962,608 kB`, `Shmem 624,176 kB`.
- Other services (separate projects): `voyage-bots` ~209.3 MiB, `voyage-client` ~119.9 MiB, `voyage-editor` ~16.49 MiB. They are not the cause of the old 2.30 GB server reading. The four Voyage containers total ~1.51 GiB.
- At the verification, image ID was `7607360140807c54f5c82fcb8e17a6655bfaae0b7d35b83d88d76770b2b3e3d6`; a rebuild changes this ID.

### Why the old 2.30 GB was not a leak

- Commit `b40ebc60` set `-Xms1g -Xmx2g -XX:-ZProactive` and MySQL `--innodb-buffer-pool-size=1G`.
- The JVM heap is a memfd (`memfd:java_heap`); the committed 1 GB counted as shmem. With ZProactive off, ZGC did not return idle heap; the live heap was only ~258 MB (~240 MB after a full GC now).
- MySQL's 1 GB pool left ~600 MB RSS. Together with page cache, `docker stats` read ~2.30 GB. The committed heap is not the same as live data.

## 3. The memory fix (what changed)

- `docker/start.sh`: MySQL uses `--innodb-buffer-pool-size=384M --max-connections=100 --innodb-redo-log-capacity=512M --innodb-flush-log-at-trx-commit=2`.
- `docker/start.sh`: JVM `-Xms384m -Xmx768m`, ZGC generational, string dedup, GC log; removed `-XX:-ZProactive` so ZGC can uncommit idle heap. Hikari reads `HIKARI_MAXIMUMPOOLSIZE`, `HIKARI_MINIMUMIDLE`, `HIKARI_CONNECTIONTIMEOUT`, `HIKARI_IDLETIMEOUT`, and `HIKARI_MAXLIFETIME`; defaults are 50, 10, 30 s, 10 min, and 30 min. Invalid values fail configuration instead of silently falling back.
- `docker-compose.yml:21-25`: limit **3 GiB** (was 5 GiB); the comment says 768 MiB heap + 384 MiB MySQL pool + overhead.
- `docker-compose.yml:33-34`: comment that `config.yaml`/`scripts` need a restart, but `docker/start.sh` is baked and needs a rebuild.
- `Dockerfile:20`: `COPY docker/start.sh /opt/start.sh`; line 25 is the ENTRYPOINT. The running image's `/opt/start.sh` matches the source.
- Why these numbers: live heap after forced GC is ~240 MB; 384 MB initial is close to live, 768 MB max is headroom; ZGC with ZProactive gives memory back when idle. 384 MB MySQL pool is generous for a voyage schema with ~7 MB of tables (`/var/lib/mysql` is 655 MB only because of system/undo/binlogs). 3 GiB is a guardrail with headroom, not a target.
- Why not 400 MB: live heap is ~240-304 MB; JVM native overhead (Metaspace, code cache, threads, direct buffers) is ~400 MB; MySQL is ~380 MB with its pool; page cache is another ~450-530 MB. `docker stats` includes page cache, which is reclaimable; use anon/shmem and `MemAvailable` for real pressure. The old 400 MB figure was likely the JVM heap cap or an early-startup measurement, not the whole container.

## 4. Verification (copy-paste; expect these)

```bash
# Container memory: ~1.2 GiB / 3 GiB, not 2.3 GB
docker stats --no-stream voyage-server

# JVM heap: ZHeap used ~240-350M, capacity ~384-408M, max 768M; ZGC generational; no -XX:-ZProactive
docker exec voyage-server sh -c 'PID=$(jcmd -l | grep "voyage-server.jar" | head -1 | cut -d" " -f1); jcmd "$PID" GC.run; sleep 6; jcmd "$PID" GC.heap_info; jcmd "$PID" VM.flags | grep -E "UseZGC|ZGenerational|ZProactive|InitialHeapSize|MaxHeapSize"'

# MySQL pool: 384.0000 MiB; redo capacity 512 MiB; max_connections 100
docker exec voyage-server sh -c 'mysql -uroot -e "SELECT @@innodb_buffer_pool_size/1048576 AS pool_mb, @@innodb_redo_log_capacity/1048576 AS redo_mb, @@max_connections AS max_conn;"'

# Server/DB online; expect the online line and DB up to date
docker logs voyage-server 2>&1 | grep -E "now online|world 0 loaded|Database is up to date"

# Baked start script must match source (no output = identical)
docker exec voyage-server sh -c 'cat /opt/start.sh' | diff -u docker/start.sh -

# Host pressure: MemAvailable should be high (~2.7 GB in this check); Shmem should not be ~1.3 GB
grep -E 'MemAvailable|Shmem|AnonPages' /proc/meminfo
```

Expected: `docker stats` ~1.14-1.21 GiB / 3 GiB; ZHeap used ~240-350 MB, capacity ~384-408 MB, max 768 MB; `InitialHeapSize 402653184`, `MaxHeapSize 805306368`; MySQL pool 384.0000 MiB, redo capacity 512 MiB; server online; `/opt/start.sh` diff empty; host `MemAvailable` ~2.7 GB and `Shmem` ~600-700 MB.

If the server is back at ~2.3 GB:

1. Check the container was recreated from the new image (`docker inspect -f '{{.Image}}' voyage-server`) and that `/opt/start.sh` matches source.
2. Check the JVM flags for `-Xms1g -Xmx2g` or `-XX:-ZProactive`; they must not be present.
3. Check MySQL pool is 384M, not 1G.
4. Separate page cache from anon/shmem: `docker stats` can include reclaimable page cache; cgroup `anon`/`shmem` and host `MemAvailable` are the real pressure.
5. If `docker stats` is high but anon/shmem is low and `MemAvailable` is high, it is page cache, not a leak.

## 5. Build/deploy/restart

- Source (Java) changes: `docker compose build voyage-server && docker compose up -d`. The Dockerfile uses a Maven `3.9.6-amazoncorretto-21` build stage and a `mysql:8.4.0` runtime; the jar is `/opt/server/voyage-server.jar`. The rebuild recreates the container; the DB is on a bind mount, so data is preserved. The game server saves on stop (90 s grace).
- `config.yaml` or `scripts` changes: `docker compose restart voyage-server` (bind-mounted; no rebuild).
- `docker/start.sh` or `Dockerfile` changes: rebuild + `up -d` (baked `/opt/start.sh`).
- For Docker, set the advertised client addresses and secrets in ignored `.env`; for direct Java runs, use local config values or environment overrides (`VOYAGE_HOST`, `VOYAGE_LANHOST`, `VOYAGE_LOCALHOST`, and `BOT_API_KEY`). Do not place credentials or machine-specific addresses in tracked configuration.
- The admin page's Restart ends the game server with exit code 75; `start.sh` restarts it, the container stays up.
- Logs: `docker logs voyage-server`; GC log `/opt/server/logs/gc.log` (rotated 5x10 MB).
- Do not remove `init: true`, `stop_grace_period: 90s`, or the `/var/lib/mysql` bind mount.
- After any rebuild/recreate, re-run section 4; especially the `/opt/start.sh` diff and the JVM heap.

## 6. Preserved functional optimizations (do not regress)

These are intentional gameplay/performance changes, separate from memory:

- `86663af1` Optimize map object lookups; make autosave interval configurable.
- New-character NX is account-scoped and committed in the same transaction as character creation; failed creation rolls back both. Do not reintroduce a post-insert best-effort grant.
- MapleMap typed lookups return matching objects, but result order is unspecified; callers must not depend on order.
- `c8136ece` Add null checks to 30+ packet handlers to prevent NPE crashes.
- `daf757f9` Merge pull request #1 from candiedskies/voyage-optimizations.
- `1d758d5f` Chore: optimize for 8 GiB host.

Do not change gameplay code, packet handlers, map lookups, autosave semantics, NX grant semantics, or null checks for memory reasons.

## 7. History / credential hygiene

- The bot API credential was present in a previously pushed `config.yaml` revision. Removing it from the current file does not erase it from Git history.
- Revoke and rotate that credential with the bot service owner. Do not rewrite or force-push history as part of ordinary cleanup; use the repository's approved history-cleanup process only if separately authorized.
- Verify the intended base and remote refs before pushing. Never push directly to `main` from an implementation worktree.
- Commit messages are imperative; never commit secrets or deployment-specific addresses.

## 8. Known benign warnings / caveats

- MySQL 8.4 uses `--innodb-redo-log-capacity=512M`, equivalent to the prior two 256 MiB redo log files; this avoids the deprecated `--innodb-log-file-size` option.
- `Insecure configuration for --pid-file ...` and the self-signed cert warning are benign for this local container.
- The JVM may run with compressed oops disabled because the heap is at a high address (memfd); not caused by this fix. Do not force `-XX:+UseCompressedOops` blindly.
- `docker stats` includes page cache; 450-530 MB of file cache is normal. It is reclaimable. Do not tune it to chase a number.
- The 400 MB baseline is not a fair whole-container target; see section 3.

## 9. Optional next step (not applied)

- Lower the MySQL pool from 384M to 256M (voyage tables ~7 MB) would save ~100 MB. It requires editing `docker/start.sh`, rebuilding, recreating, and re-running section 4. 384M is the current safe balance.
- The heap cannot go much below ~240 MB live plus native overhead; 768M max is headroom. If you need lower, measure live heap and consider 256m/512m only after checking GC/live data.

## 10. Quick checklist for another agent

1. Check `git status`, then verify the current `origin/main` and intended deployment refs; do not assume the worktree branch is the base branch.
2. `docker stats voyage-server` ~1.2 GiB / 3 GiB.
3. JVM ZHeap ~240-350M used / ~384-408M committed / 768M max; ZGC generational; no `-XX:-ZProactive`.
4. MySQL buffer pool 384M; redo capacity 512M; max connections 100. Confirm Hikari pool values from environment or their defaults.
5. Server log: online, world 0 loaded, DB up to date.
6. `/opt/start.sh` identical to `docker/start.sh`.
7. Host `MemAvailable` high (~2.7 GB), `Shmem` not ~1.3 GB.
8. If any check fails, use section 4. After removing the credential from the working revision, ensure its owner revokes and rotates it; history still contains older revisions unless separately cleaned.
