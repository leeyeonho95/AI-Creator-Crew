#!/usr/bin/env bash
# MSA 첫 전환(모놀리스 → MSA) 을 사람이 한 단계씩 돌린다. 운영 순서는 06_Infra/README.md 「MSA 전환」이 정본이다.
#
#   msa-cutover.sh --env dev freeze        # Blockchain 쓰기 중지(backend·chain-listener 정지) + 공용 DB 백업
#   msa-cutover.sh --env dev export        # 공용 DB 의 Blockchain 표 → CSV, 원본 대조값
#   msa-cutover.sh --env dev prepare       # Blockchain 전용 DB 기동·migration·런타임 계정
#   msa-cutover.sh --env dev import        # CSV → Blockchain DB, 원본과 대조해 같으면 verified
#   msa-cutover.sh --env dev verify        # (deploy.sh --cutover 가 부른다) export 뒤 원본·대상에 쓰기가 없었는지
#   deploy.sh --env dev --cutover --tag <태그> --services "<전체>"   # app DB migration + 서비스 교체 + Gateway(여기서 사용자 요청이 들어온다)
#   health-check.sh --env dev → deploy.sh --env dev --commit          # 확정(.msa-active). 이제부터 Jenkins 일반 배포
#
# 실패했을 때:
#   msa-cutover.sh --env dev reset-target  # 대조가 틀렸을 때 Blockchain DB 를 비운다(export 부터 다시)
#   msa-cutover.sh --env dev abort         # app DB migration 전 — 모놀리스를 그대로 다시 띄운다(데이터 손실 없음)
#   msa-cutover.sh --env dev restore --yes # app DB migration 뒤·확정 전 — freeze 때 뜬 백업을 복원하고 모놀리스로 되돌린다.
#                                          # 전환 배포 뒤 Blockchain DB 가 바뀌었으면(체인 제출) 멈춘다 → --discard-chain-progress
#   msa-cutover.sh --env dev status
#
# 작업 기록은 /srv/a302/<env>/cutover/ 에 남는다(권한 700). 이관 CSV 는 지갑·트랜잭션 데이터다 — 복사·공유하지 않는다.
# 쓰기 차단: 전환 전 모놀리스에서 Blockchain 표(blockchain_requests·blockchain_transaction_attempts)에 쓰는 것은 backend 프로세스
# 하나다(API 요청·보상 재전송·영수증 확인 worker). chain-listener 는 backend 로 확정 콜백을 보낸다. 둘을 멈추면 쓰기가 멈추고,
# 전환 창 전에 이 코드를 dev(prod 는 master)에 병합해 둔다 — 그래야 창 동안 Jenkins 가 돌려도 이 deploy.sh 의 첫 전환 가드
# (STACK_MODE=msa 인데 .msa-active 없음)에 걸려 backend 를 다시 띄우지 못한다. 병합 전 코드의 deploy.sh 에는 이 가드가 없다.
# 해제는 deploy.sh --cutover 가 blockchain-service·gateway 를 띄울 때다(원본 표에는 다시 아무도 쓰지 않는다).

set -euo pipefail
source "$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)/lib.sh"

ENV_ARG=''; CMD=''; YES=0; DISCARD_CHAIN=0
while [ $# -gt 0 ]; do
    case "$1" in
        --env)          ENV_ARG="${2:-}"; shift 2 ;;
        --yes)          YES=1; shift ;;
        --discard-chain-progress) DISCARD_CHAIN=1; shift ;;
        freeze|export|prepare|import|verify|reset-target|abort|restore|status) CMD="$1"; shift ;;
        *) die "알 수 없는 인자: $1" ;;
    esac
done
[ -n "$CMD" ] || die '단계를 준다: freeze export prepare import verify reset-target abort restore status'

require_docker
resolve_env "$ENV_ARG"
[ -f "$ENV_FILE" ] || die "환경 파일이 없다: ${ENV_FILE}"
CD="$(cutover_dir)"
BC_VOLUME="${COMPOSE_PROJECT}_blockchainpgdata"
# 전환 전 모놀리스의 앱 서비스(되살릴 때 쓴다). resolve_env 가 msa 서비스를 붙이기 전 목록
MONOLITH_APP_SERVICES='frontend backend chain-listener ml test'
MSA_ONLY_CONTAINERS="gateway ${MSA_BACKEND_SERVICES} blockchain-postgres"

app_pg() { compose_all ps -q postgres; }
bc_pg()  { compose_all ps -q blockchain-postgres 2>/dev/null || true; }
# Blockchain DB 를 쓸 수 있게 한다. 컨테이너가 멈췄거나 지워졌어도 볼륨이 있으면 다시 붙여 띄우고 healthy 까지 기다린다.
# 볼륨도 없으면 1(지킬 데이터가 없다)
ensure_bc_up() {
    docker volume inspect "$BC_VOLUME" >/dev/null 2>&1 || return 1
    compose_all up -d --no-deps blockchain-postgres >/dev/null \
        || die 'blockchain-postgres 를 띄우지 못했다(위 오류) — Blockchain DB 를 확인하기 전에는 지우지 않는다'
    local _
    for _ in $(seq 1 30); do
        [ "$(docker inspect -f '{{.State.Health.Status}}' "$(bc_pg)" 2>/dev/null)" = healthy ] && return 0
        sleep 2
    done
    die 'blockchain-postgres 가 healthy 가 되지 않는다 — Blockchain DB 를 확인하기 전에는 지우지 않는다'
}
# 공용 DB(원본)와 Blockchain DB(대상)에 psql. 나머지 인자는 psql 에 그대로 넘긴다
psql_app() {
    local pg; pg="$(app_pg)"; [ -n "$pg" ] || die 'postgres 컨테이너가 없다'
    docker exec -i -e PGPASSWORD="$(env_value POSTGRES_PASSWORD)" "$pg" \
        psql -U "$(env_value POSTGRES_USER)" -d "$(env_value POSTGRES_DB)" -v ON_ERROR_STOP=1 -q "$@"
}
psql_bc() {
    local pg; pg="$(bc_pg)"; [ -n "$pg" ] || die 'blockchain-postgres 컨테이너가 없다 — prepare 를 먼저 한다'
    local db; db="$(env_value BLOCKCHAIN_DB_NAME)"
    docker exec -i -e PGPASSWORD="$(env_value BLOCKCHAIN_DB_OWNER_PASSWORD)" "$pg" \
        psql -U "$(env_value BLOCKCHAIN_DB_OWNER_USERNAME)" -d "${db:-blockchain}" -v ON_ERROR_STOP=1 -q "$@"
}
summary_app() { psql_app -At < "${DEPLOY_DIR}/db-scripts/blockchain-cutover-summary.sql"; }
summary_bc()  { psql_bc  -At < "${DEPLOY_DIR}/db-scripts/blockchain-cutover-summary.sql"; }

need() { [ -f "${CD}/$1" ] || die "$2"; }
writers_stopped() {
    service_running backend && die '모놀리스 backend 가 떠 있다 — freeze 부터 한다(Blockchain 쓰기가 멈추지 않았다)'
    service_running chain-listener && die 'chain-listener 가 떠 있다 — freeze 부터 한다'
    return 0
}
show_counts() { grep -E '^(requests|attempts)\.(count|in_flight|with_tx_hash)\|' "$1" | sed 's/^/    /'; }

# 전환 전 모놀리스를 되살린다(abort·restore 공통). .env 는 사람이 먼저 STACK_MODE=monolith 로 되돌린다
bring_back_monolith() {
    [ -f "${CD}/tags.before" ] && cp "${CD}/tags.before" "$TAGS_FILE"
    # Blockchain DB 를 지우는 데는 MSA 정의가 필요하다. 지운 뒤 전환 전 compose 정의로 돌려놓는다
    log "Blockchain 전용 DB 를 지운다(이관한 사본뿐이다. 원본은 공용 DB 에 있다)"
    compose_all rm -sf blockchain-postgres >/dev/null
    docker volume rm -f "${COMPOSE_PROJECT}_blockchainpgdata" >/dev/null
    if [ -d "${CD}/compose.before" ]; then
        cp "${CD}/compose.before/"* "$DEPLOY_DIR/"
        log '전환 전 compose 정의로 돌려놓았다'
    fi
    local services; services="$(cat "${CD}/services.before" 2>/dev/null || true)"
    if [ -n "${services// /}" ]; then
        log "모놀리스 서비스 기동: ${services}"
        # 옛 gateway·업무 서비스 컨테이너는 compose 정의에 없으니 --remove-orphans 로 치운다
        compose_deploy up -d --no-deps --remove-orphans $services
    else
        warn '전환 전에 떠 있던 앱 서비스 기록이 없다 — 손으로 띄운다'
    fi
    rm -f "$STATE_FILE"
}

case "$CMD" in
# ------------------------------------------------------------------ 상태
status)
    echo "환경: ${ENV_NAME}  STACK_MODE=${STACK_MODE}  전환 확정: $(msa_active && echo 예 || echo 아니오)"
    if [ -d "$CD" ]; then
        for f in frozen backup exported prepared verified app-migrated; do
            [ -f "${CD}/$f" ] && echo "  ✔ ${f}  $(head -1 "${CD}/$f")" || echo "  · ${f}"
        done
    else
        echo '  진행 중인 전환 없음'
    fi
    for s in backend chain-listener blockchain-service gateway; do
        echo "  ${s}: $(service_running "$s" && echo 실행 중 || echo 멈춤)"
    done
    ;;

# ------------------------------------------------------------------ 1. 쓰기 중지 + 백업
freeze)
    [ "$STACK_MODE" = msa ] || die ".env 를 먼저 STACK_MODE=msa 로 바꾸고 MSA 값을 채운다 — 그래야 Jenkins 자동 배포가 첫 전환 가드에 걸려 모놀리스를 다시 띄우지 못한다"
    msa_active && die "이미 MSA 로 전환했다(${DEPLOY_DIR}/${MSA_ACTIVE_MARK})"
    [ -e "$CD" ] && die "진행 중인 전환 작업이 있다: ${CD} — status 로 보고 abort 나 restore 로 정리한다"
    validate_env
    ensure_tags_file
    install -d -m 700 "$CD"
    cp "$TAGS_FILE" "${CD}/tags.before"
    # 되돌릴 때 전환 전 모놀리스를 전환 전 compose 정의로 띄운다. 새 정의로 덮기 전에 보관한다
    install -d -m 700 "${CD}/compose.before"
    cp "${DEPLOY_DIR}/docker-compose.yml" "${DEPLOY_DIR}/${OVERRIDE}" "${CD}/compose.before/"
    sync_deploy_files
    running=''
    for s in $MONOLITH_APP_SERVICES; do service_running "$s" && running="${running}${running:+ }${s}"; done
    echo "$running" > "${CD}/services.before"
    log "전환 전 떠 있던 앱 서비스: ${running:-(없음)}"

    log 'Blockchain 쓰기 중지: backend·chain-listener 를 멈춘다(여기서부터 사용자 API 는 멈춘다)'
    compose_deploy stop backend chain-listener >/dev/null 2>&1 || true
    writers_stopped
    date -Is > "${CD}/frozen"

    log '공용 DB 백업(전환 실패 때 restore 가 이 파일을 쓴다)'
    bash "${SCRIPT_DIR}/backup.sh" --env "$ENV_NAME"
    newest="$(ls -t "${DEPLOY_DIR}/backups"/db-*.sql.gz 2>/dev/null | head -1)"
    [ -n "$newest" ] && [ "$newest" -nt "${CD}/frozen" ] || die '방금 만든 백업 파일을 찾지 못했다'
    gzip -t "$newest" || die "백업 파일이 깨졌다: ${newest}"
    echo "$newest" > "${CD}/backup"
    sha256sum "$newest" | cut -d' ' -f1 >> "${CD}/backup"
    log "백업: ${newest}"
    log '다음: msa-cutover.sh export'
    ;;

# ------------------------------------------------------------------ 2. 원본 → CSV
export)
    need frozen 'freeze 를 먼저 한다'
    [ -f "${CD}/verified" ] && die '이미 이관·대조를 마쳤다. 다시 하려면 reset-target 뒤 export'
    writers_stopped
    pg="$(app_pg)"
    docker exec "$pg" sh -c 'rm -rf /tmp/bc-cutover && mkdir -m 700 /tmp/bc-cutover'
    log 'Blockchain 표 내보내기(공용 DB, 읽기 전용 스냅숏)'
    docker exec -i -w /tmp/bc-cutover -e PGPASSWORD="$(env_value POSTGRES_PASSWORD)" "$pg" \
        psql -U "$(env_value POSTGRES_USER)" -d "$(env_value POSTGRES_DB)" -v ON_ERROR_STOP=1 -q \
        < "${DEPLOY_DIR}/db-scripts/blockchain-export.psql"
    rm -rf "${CD}/data"; install -d -m 700 "${CD}/data"
    docker cp "${pg}:/tmp/bc-cutover/." "${CD}/data/" >/dev/null
    docker exec "$pg" rm -rf /tmp/bc-cutover
    chmod 600 "${CD}/data/"*.csv
    summary_app > "${CD}/source.txt"
    date -Is > "${CD}/exported"
    log '원본 대조값:'; show_counts "${CD}/source.txt"
    log '다음: msa-cutover.sh prepare'
    ;;

# ------------------------------------------------------------------ 3. Blockchain DB 준비
prepare)
    need exported 'export 를 먼저 한다'
    [ "$STACK_MODE" = msa ] || die 'STACK_MODE=msa 여야 한다'
    tag="$(sed -n 's/^MIGRATOR_TAG=//p' "$TAGS_FILE" | head -1)"
    docker image inspect "a302/db-migrator:${tag:-current}" >/dev/null 2>&1 \
        || die "migration 이미지가 없다: a302/db-migrator:${tag:-current} — build.sh --services db-migrator 뒤 .tags 에 MIGRATOR_TAG 를 적는다"
    service_running blockchain-service && die 'blockchain-service 가 떠 있다 — 이관 전에는 띄우지 않는다'
    compose_deploy up -d --no-deps blockchain-postgres
    for _ in $(seq 1 30); do
        [ "$(docker inspect -f '{{.State.Health.Status}}' "$(bc_pg)" 2>/dev/null)" = healthy ] && break
        sleep 2
    done
    log 'Blockchain DB migration(V1~)'
    compose_deploy --profile migrate run --rm -T blockchain-migrator
    compose_deploy --profile migrate run --rm -T blockchain-db-account
    date -Is > "${CD}/prepared"
    log '다음: msa-cutover.sh import'
    ;;

# ------------------------------------------------------------------ 4. CSV → Blockchain DB + 대조
import)
    need prepared 'prepare 를 먼저 한다'
    [ -f "${CD}/verified" ] && die '이미 넣었다. 다시 하려면 reset-target 뒤 export 부터'
    writers_stopped
    service_running blockchain-service && die 'blockchain-service 가 떠 있다 — import 는 서비스가 뜨기 전에만 한다'
    bc="$(bc_pg)"
    docker exec "$bc" sh -c 'rm -rf /tmp/bc-cutover && mkdir -m 700 /tmp/bc-cutover'
    docker cp "${CD}/data/." "${bc}:/tmp/bc-cutover/" >/dev/null
    log 'Blockchain DB 에 넣는다(빈 표에만 들어간다)'
    db="$(env_value BLOCKCHAIN_DB_NAME)"
    docker exec -i -w /tmp/bc-cutover -e PGPASSWORD="$(env_value BLOCKCHAIN_DB_OWNER_PASSWORD)" "$bc" \
        psql -U "$(env_value BLOCKCHAIN_DB_OWNER_USERNAME)" -d "${db:-blockchain}" -v ON_ERROR_STOP=1 -q \
        < "${DEPLOY_DIR}/db-scripts/blockchain-import.psql"
    docker exec "$bc" rm -rf /tmp/bc-cutover
    summary_bc > "${CD}/target.txt"
    if diff -u "${CD}/source.txt" "${CD}/target.txt" > "${CD}/diff.txt"; then
        date -Is > "${CD}/verified"
        log '원본과 대상이 같다(건수·최대 id·상태별 건수·진행 중 건수·전체 행 해시):'; show_counts "${CD}/target.txt"
        log "다음: deploy.sh --env ${ENV_NAME} --cutover --tag <태그> --services \"<전체>\""
    else
        cat "${CD}/diff.txt" >&2
        die '원본과 대상이 다르다 — 서비스를 띄우지 않는다. reset-target 뒤 export 부터 다시 한다(모놀리스로 돌아가려면 abort)'
    fi
    ;;

# ------------------------------------------------------------------ 5. 전환 직전 재대조 (deploy.sh --cutover)
verify)
    need verified 'import 대조가 끝나지 않았다'
    writers_stopped
    summary_app > "${CD}/source.now"
    if ! diff -u "${CD}/source.txt" "${CD}/source.now" >&2; then
        die 'export 뒤 공용 DB 의 Blockchain 표가 바뀌었다(쓰기 차단이 새었다) — reset-target 뒤 export 부터 다시 한다'
    fi
    summary_bc > "${CD}/target.now"
    if ! diff -u "${CD}/target.txt" "${CD}/target.now" >&2; then
        die 'import 뒤 Blockchain DB 가 바뀌었다 — reset-target 뒤 export 부터 다시 한다'
    fi
    log '재대조 통과: export 이후 원본·대상 모두 그대로다'
    ;;

# ------------------------------------------------------------------ 실패: 대상 비우기
reset-target)
    [ -f "${CD}/app-migrated" ] && die 'app DB migration 뒤다 — 대상을 비우지 않는다(restore 를 쓴다)'
    service_running blockchain-service && die 'blockchain-service 가 떠 있다'
    psql_bc -c 'TRUNCATE blockchain_transaction_attempts, blockchain_requests, work_registration_confirmation_outbox RESTART IDENTITY CASCADE'
    rm -f "${CD}/verified" "${CD}/target.txt" "${CD}/exported" "${CD}/source.txt" "${CD}/diff.txt"
    log 'Blockchain DB 를 비웠다. 다음: export → import'
    ;;

# ------------------------------------------------------------------ 실패: migration 전 취소
abort)
    [ -d "$CD" ] || die '진행 중인 전환이 없다'
    [ -f "${CD}/app-migrated" ] && die 'app DB migration 이 이미 적용됐다 — abort 가 아니라 restore --yes 로 되돌린다'
    [ "$STACK_MODE" = monolith ] || die ".env 를 먼저 STACK_MODE=monolith 로 되돌린다 (sed -i 's/^STACK_MODE=.*/STACK_MODE=monolith/' ${ENV_FILE})"
    bring_back_monolith
    mv "$CD" "${CD}.aborted-$(date +%Y%m%d%H%M%S)"
    log '취소했다. 공용 DB 는 바뀌지 않았다(migration 전). health-check.sh 로 확인한다'
    log '작업 폴더(cutover.aborted-*)에 이관 CSV 가 있다 — 필요 없으면 지운다'
    ;;

# ------------------------------------------------------------------ 실패: migration 뒤 백업 복원
# 전환 배포 뒤·확정 전에만 쓴다. 확정(.msa-active) 뒤에는 스크립트로 복원하지 않는다 — 전진 수정한다(README 복구 기준).
# 복원이 잃는 것: gateway 가 뜬 뒤 들어온 사용자 쓰기(투표·작품 등)와, blockchain-service 가 이관 뒤 한 일(체인 제출·확정 기록).
# 앞의 것은 창을 짧게 두는 것 말고 막을 방법이 없다. 뒤의 것은 대조값으로 확인해 바뀌었으면 멈춘다.
restore)
    [ "$YES" -eq 1 ] || die '공용 DB 를 freeze 때 백업으로 덮어쓴다. 확인했으면 --yes 를 붙인다'
    msa_active && die '이미 확정했다 — 스크립트로 복원하지 않는다. 전진 수정한다(README 「MSA 전환」 복구 기준)'
    [ -d "$CD" ] || die "전환 작업 기록이 없다: ${CD}"
    [ "$STACK_MODE" = monolith ] || die ".env 를 먼저 STACK_MODE=monolith 로 되돌린다 (sed -i 's/^STACK_MODE=.*/STACK_MODE=monolith/' ${ENV_FILE})"
    backup="$(sed -n 1p "${CD}/backup")"; sum="$(sed -n 2p "${CD}/backup")"
    [ -f "$backup" ] || die "백업 파일이 없다: ${backup}"
    [ "$(sha256sum "$backup" | cut -d' ' -f1)" = "$sum" ] || die "백업 파일이 freeze 때와 다르다: ${backup}"

    # 컨테이너가 멈췄거나 지워졌어도 볼륨이 남아 있으면 다시 띄워 대조·덤프한다(실행 중인 것만 보면 조용히 건너뛰고 지운다)
    if ensure_bc_up; then
        bc="$(bc_pg)"
        # 이관 직후와 지금의 Blockchain DB 를 대조한다. 다르면 blockchain-service 가 이관한 요청을 체인에 제출·확정했을 수 있다.
        # 복원하면 그 기록이 사라지고 모놀리스가 같은 요청을 다시 보낸다(컨트랙트가 중복을 거절해 두 번 지급되지는 않지만
        # DB 는 거절·UNKNOWN, 체인은 성공으로 어긋난다)
        compose_all stop blockchain-service >/dev/null 2>&1 || true
        [ -f "${CD}/target.txt" ] || die '이관 직후 대조값(target.txt)이 없어 Blockchain DB 가 바뀌었는지 알 수 없다 — 복원하지 않는다'
        # 접속 실패를 "바뀌었다"로 잘못 알리지 않게 대조값을 먼저 받는다
        summary_bc > "${CD}/target.at-restore.txt" \
            || die 'Blockchain DB 에 접속하지 못했다(.env 의 BLOCKCHAIN_DB_OWNER_* 확인) — 확인하기 전에는 지우지 않는다'
        if ! diff -u "${CD}/target.txt" "${CD}/target.at-restore.txt" > "${CD}/restore-chain-diff.txt"; then
            cat "${CD}/restore-chain-diff.txt" >&2
            if [ "$DISCARD_CHAIN" -ne 1 ]; then
                die "전환 배포 뒤 Blockchain DB 가 바뀌었다(위 차이) — 전진 수정을 먼저 검토한다. 그래도 복원하면 --discard-chain-progress 를 붙이고, 남겨 둔 덤프로 체인 결과를 맞춘다"
            fi
            warn 'Blockchain DB 변경을 버리고 복원한다. 덤프를 남긴다 — 복원 뒤 체인 결과와 공용 DB 의 요청 상태를 맞춰야 한다'
        fi
        # 어느 쪽이든 지우기 전에 남긴다(조사·대조용, 권한 600)
        db="$(env_value BLOCKCHAIN_DB_NAME)"
        docker exec -e PGPASSWORD="$(env_value BLOCKCHAIN_DB_OWNER_PASSWORD)" "$bc" \
            pg_dump -U "$(env_value BLOCKCHAIN_DB_OWNER_USERNAME)" -d "${db:-blockchain}" --no-owner \
            | gzip > "${CD}/blockchain-db-before-restore.sql.gz"
        chmod 600 "${CD}/blockchain-db-before-restore.sql.gz"
        log "Blockchain DB 를 남겼다: ${CD}/blockchain-db-before-restore.sql.gz"
    fi

    log '앱 컨테이너를 모두 멈춘다(DB 연결을 끊는다)'
    compose_all rm -sf $MONOLITH_APP_SERVICES $MSA_ONLY_CONTAINERS >/dev/null
    db="$(env_value POSTGRES_DB)"; user="$(env_value POSTGRES_USER)"; pg="$(app_pg)"
    log "공용 DB ${db} 를 백업으로 다시 만든다: ${backup}"
    docker exec -e PGPASSWORD="$(env_value POSTGRES_PASSWORD)" "$pg" psql -U "$user" -d postgres -v ON_ERROR_STOP=1 -q \
        -c "DROP DATABASE IF EXISTS \"${db}\" WITH (FORCE)" -c "CREATE DATABASE \"${db}\" OWNER \"${user}\""
    gunzip -c "$backup" | psql_app > /dev/null
    log "복원한 DB 의 migration 버전: V$(psql_app -At -c 'SELECT version FROM flyway_schema_history WHERE success ORDER BY installed_rank DESC LIMIT 1')"
    bring_back_monolith
    mv "$CD" "${CD}.restored-$(date +%Y%m%d%H%M%S)"
    log '복원했다. health-check.sh 로 확인한다. 전환을 다시 하려면 원인을 고친 뒤 freeze 부터'
    log '작업 폴더(cutover.restored-*)에 이관 CSV·Blockchain DB 덤프가 있다 — 조사가 끝나면 지운다'
    ;;
esac
