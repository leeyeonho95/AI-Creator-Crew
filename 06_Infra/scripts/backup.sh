#!/usr/bin/env bash
# DB와 MinIO 볼륨 백업. 호스트에서 cron 으로 돌린다.
#
#   bash 06_Infra/scripts/backup.sh --env prod [--keep 7]
#
# pg_dump 는 MinIO에 올라간 파일을 백업하지 않는다. 둘 다 떠야 한다.
# 컨테이너 이미지는 백업 대상이 아니다. 저장소에서 다시 빌드하면 된다.

set -euo pipefail
source "$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)/lib.sh"

ENV_ARG='prod'; KEEP=7
while [ $# -gt 0 ]; do
    case "$1" in
        --env)  ENV_ARG="${2:-}"; shift 2 ;;
        --keep) KEEP="${2:-}"; shift 2 ;;
        *) die "알 수 없는 인자: $1" ;;
    esac
done

require_docker
resolve_env "$ENV_ARG"
BACKUP_DIR="${DEPLOY_DIR}/backups"
STAMP="$(date +%F-%H%M)"
mkdir -p "$BACKUP_DIR"

# .env 에서 DB 접속 정보를 읽는다. set -a 로 export 까지 한 번에.
set -a
# shellcheck disable=SC1090
source "$ENV_FILE"
set +a

PG_CID="$(compose_deploy ps -q postgres)"
[ -n "$PG_CID" ] || die 'postgres 컨테이너가 없다'

log "PostgreSQL 덤프 → ${BACKUP_DIR}/db-${STAMP}.sql.gz"
docker exec -e PGPASSWORD="$POSTGRES_PASSWORD" "$PG_CID" \
    pg_dump -U "$POSTGRES_USER" -d "$POSTGRES_DB" --no-owner \
    | gzip > "${BACKUP_DIR}/db-${STAMP}.sql.gz"

# MSA 스택은 체인 요청·시도 기록의 정본을 Blockchain 전용 DB 에 둔다. 공용 DB 덤프에 들어 있지 않다
BC_CID=''
if [ "${STACK_MODE:-monolith}" = msa ]; then
    BC_CID="$(compose_deploy ps -q blockchain-postgres 2>/dev/null || true)"
    if [ -z "$BC_CID" ]; then
        # 첫 전환 전(msa-cutover.sh freeze)에는 아직 Blockchain DB 가 없다. 체인 기록은 공용 DB 덤프에 들어 있다
        msa_active && die 'MSA 로 전환했는데 blockchain-postgres 컨테이너가 없다'
        log 'Blockchain 전용 DB 가 아직 없다(첫 전환 전) — 공용 DB 덤프에 체인 기록이 들어 있다'
    fi
fi
if [ -n "$BC_CID" ]; then
    log "Blockchain DB 덤프 → ${BACKUP_DIR}/blockchain-db-${STAMP}.sql.gz"
    docker exec -e PGPASSWORD="$BLOCKCHAIN_DB_OWNER_PASSWORD" "$BC_CID" \
        pg_dump -U "$BLOCKCHAIN_DB_OWNER_USERNAME" -d "${BLOCKCHAIN_DB_NAME:-blockchain}" --no-owner \
        | gzip > "${BACKUP_DIR}/blockchain-db-${STAMP}.sql.gz"
fi

# 볼륨 이름은 compose 프로젝트명이 접두사로 붙는다.
MINIO_VOL="${COMPOSE_PROJECT}_miniodata"
if docker volume inspect "$MINIO_VOL" >/dev/null 2>&1; then
    log "MinIO 볼륨 백업 → ${BACKUP_DIR}/minio-${STAMP}.tar.gz"
    docker run --rm \
        -v "${MINIO_VOL}:/data:ro" \
        -v "${BACKUP_DIR}:/backup" \
        alpine tar czf "/backup/minio-${STAMP}.tar.gz" -C /data .
else
    warn "볼륨 ${MINIO_VOL} 을 찾을 수 없다 — MinIO 백업 건너뜀"
fi

# 오래된 백업 정리. 디스크가 306GB뿐이다.
log "${KEEP}일 이전 백업 삭제"
find "$BACKUP_DIR" -maxdepth 1 -name 'db-*.sql.gz'    -mtime "+${KEEP}" -delete
find "$BACKUP_DIR" -maxdepth 1 -name 'blockchain-db-*.sql.gz' -mtime "+${KEEP}" -delete
find "$BACKUP_DIR" -maxdepth 1 -name 'minio-*.tar.gz' -mtime "+${KEEP}" -delete

log '백업 완료:'
ls -lh "$BACKUP_DIR" | tail -n +2 | sed 's/^/    /'
