#!/usr/bin/env bash
# 빌드된 이미지를 해당 환경 스택에 반영한다.
#
#   deploy.sh --env dev --tag dev-42 --services "backend frontend" --sha a1b2c3d
#   deploy.sh --env dev --base        # 데이터 계층(postgres/redis/minio)만 기동
#   deploy.sh --env dev --rollback    # 직전 태그로 되돌린다
#   deploy.sh --env dev --commit      # 배포 성공 확정 (롤백 지점 폐기)
#   deploy.sh --env dev --cutover --tag t1 --services "..."   # MSA 첫 전환(사람이 한다. msa-cutover.sh 절차 안에서)
#
# MSA 첫 전환과 그 뒤의 일반 배포는 실패했을 때 되돌리는 방법이 다르다(README 「MSA 전환」).
#   · 첫 전환(--cutover): app DB migration 이 표를 schema 로 옮긴다. 전환 전 이미지는 그 DB 에서 뜨지 않으므로 이미지 롤백을
#     하지 않는다. 전진 수정 후 --cutover 를 다시 돌리거나, msa-cutover.sh restore 로 전환 전 백업을 복원한다.
#   · 일반 배포: 직전 태그로 이미지를 되돌린다. migration 은 앞으로만 가고 이전 이미지도 새 schema 에서 떠야 한다(확장만 허용).
#
# 배포 상태는 /srv/a302/<env>/ 에 남는다. 워크스페이스가 지워져도 살아있다.
#   .env           시크릿 (사람이 만든다. 저장소에 없다)
#   .tags          현재 서비스별 이미지 태그
#   .deploy-state  진행 중인 배포의 롤백 지점. 성공하면 사라진다
#
# CLAUDE.md 규칙: `--no-deps` 를 빼면 PostgreSQL이 함께 재시작된다.

set -euo pipefail
source "$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)/lib.sh"

ENV_ARG=''; TAG=''; SERVICES=''; SHA=''
MODE='deploy'; CUTOVER=0

while [ $# -gt 0 ]; do
    case "$1" in
        --env)      ENV_ARG="${2:-}"; shift 2 ;;
        --tag)      TAG="${2:-}"; shift 2 ;;
        --services) SERVICES="${2:-}"; shift 2 ;;
        --sha)      SHA="${2:-}"; shift 2 ;;
        --base)     MODE='base'; shift ;;
        --rollback) MODE='rollback'; shift ;;
        --commit)   MODE='commit'; shift ;;
        --cutover)  CUTOVER=1; shift ;;
        *) die "알 수 없는 인자: $1" ;;
    esac
done

require_docker
resolve_env "$ENV_ARG"
[ -d "$DEPLOY_DIR" ] || die "배포 디렉터리가 없다: ${DEPLOY_DIR} — scripts/bootstrap.sh 를 먼저 실행할 것"
[ -f "$ENV_FILE" ]   || die "환경 파일이 없다: ${ENV_FILE}"

# 이 배포가 MSA 첫 전환인지. 롤백 지점 파일에 적어 두고 확정·롤백이 읽는다
state_is_cutover() { [ -f "$STATE_FILE" ] && grep -q '^# cutover=1$' "$STATE_FILE"; }

# app DB 에 마지막으로 적용된 migration 버전. 일반 배포 롤백 때 schema 가 바뀌었는지 알리는 데 쓴다
app_schema_version() {
    local pg
    pg="$(compose_deploy ps -q postgres 2>/dev/null || true)"
    [ -n "$pg" ] || { echo unknown; return 0; }
    docker exec -e PGPASSWORD="$(env_value POSTGRES_PASSWORD)" "$pg" \
        psql -U "$(env_value POSTGRES_USER)" -d "$(env_value POSTGRES_DB)" -Atq \
        -c 'SELECT version FROM flyway_schema_history WHERE success ORDER BY installed_rank DESC LIMIT 1' 2>/dev/null \
        || echo unknown
}

# ---------------------------------------------------------------- 확정
if [ "$MODE" = commit ]; then
    if [ -f "$STATE_FILE" ]; then
        if state_is_cutover; then
            # 첫 전환 확정. 이제부터 이 환경은 MSA 로 일반 배포(Jenkins)를 받는다
            { echo "committed_at=$(date -Is)"; sed -n 's/^# sha=/sha=/p' "$STATE_FILE"; } > "${DEPLOY_DIR}/${MSA_ACTIVE_MARK}"
            if [ -d "$(cutover_dir)" ]; then
                mv "$(cutover_dir)" "$(cutover_dir).done-$(date +%Y%m%d%H%M%S)"
            fi
            log "MSA 첫 전환 확정: ${DEPLOY_DIR}/${MSA_ACTIVE_MARK}. 이관 CSV 는 cutover.done-* 에 남았다 — 안정화 뒤 지운다"
        fi
        rm -f "$STATE_FILE"
        log "배포 확정. 롤백 지점을 지웠다"
    else
        log '확정할 배포가 없다'
    fi
    exit 0
fi

# ---------------------------------------------------------------- 롤백
if [ "$MODE" = rollback ]; then
    [ -f "$STATE_FILE" ] || die '롤백 지점이 없다. 배포가 시작되지 않았거나 이미 확정됐다'

    # 첫 전환은 이미지로 되돌리지 않는다. app DB migration 이 표를 schema 로 옮긴 뒤라 전환 전 backend 가 뜨지 않는다.
    # 롤백 지점은 남겨 둔다(다시 --cutover 를 돌리거나 restore 가 읽는다). Jenkins 는 --cutover 를 부르지 않는다
    if state_is_cutover; then
        warn 'MSA 첫 전환 배포는 이미지 롤백을 하지 않는다 — 전환 전 이미지는 옮겨진 schema 에서 기동하지 못한다'
        warn '  · 설정·이미지 문제로 서비스만 못 뜬 것이면: 고친 뒤 deploy.sh --cutover 를 같은 순서로 다시 돌린다(전진 수정)'
        warn "  · 되돌려야 하면: .env 를 STACK_MODE=monolith 로 바꾸고 msa-cutover.sh --env ${ENV_NAME} restore --yes"
        warn '    (restore 는 전환 배포 뒤 Blockchain DB 가 바뀌었으면 멈춘다. gateway 가 뜬 뒤의 사용자 쓰기는 복원으로 사라진다 — README 복구 기준)'
        exit 1
    fi

    schema_before="$(sed -n 's/^# schema_before=//p' "$STATE_FILE")"
    schema_now="$(app_schema_version)"
    if [ -n "$schema_before" ] && [ "$schema_before" != "$schema_now" ]; then
        warn "이번 배포에서 app DB migration 이 V${schema_before} → V${schema_now} 로 올라갔다. 이미지만 되돌리고 schema 는 그대로 둔다"
        warn '  이전 이미지가 새 schema 에서 뜨지 않으면 health-check 가 다시 실패한다 — 그때는 전진 수정한다(확장만 허용 규칙 위반)'
    fi

    ROLLBACK_SERVICES="$(sed -n 's/^# services=//p' "$STATE_FILE")"
    log "롤백 대상: ${ROLLBACK_SERVICES:-(없음)}"

    rolled=''
    for svc in $ROLLBACK_SERVICES; do
        tagvar="$(service_tagvar "$svc")"
        prev="$(sed -n "s/^${tagvar}=//p" "$STATE_FILE" | head -1)"

        # 최초 배포였다면 이전 태그가 'current' 이고 그런 이미지는 존재하지 않는다.
        # 없는 이미지로 되돌리려 하면 compose 가 레지스트리에서 pull 을 시도하다 실패하고,
        # 롤백 자체가 죽어서 .deploy-state 도 남는다. 실제로 프론트 최초 배포에서 그랬다.
        # 되돌릴 곳이 없으면 그냥 두는 편이 낫다. 새 컨테이너는 최소한 떠 있다.
        if [ -z "$prev" ] || ! docker image inspect "a302/${svc}:${prev}" >/dev/null 2>&1; then
            warn "${svc}: 되돌릴 이미지가 없다 (a302/${svc}:${prev:-없음}) — 최초 배포로 보인다. 현재 상태를 유지한다"
            continue
        fi

        set_tag "$tagvar" "$prev"
        log "롤백 기동 ${svc} → ${prev}"
        # migration 이미지는 떠 있는 컨테이너가 없다. 태그만 되돌린다(적용된 migration 은 되돌리지 않는다 — 앞으로만 간다)
        [ "$svc" = db-migrator ] || compose_deploy up -d --no-deps "$svc"
        rolled="${rolled}${rolled:+ }${svc}"
    done

    # 되돌렸든 못 되돌렸든 롤백 지점은 소비됐다. 남겨두면 다음 실패 때 오판한다.
    rm -f "$STATE_FILE"

    if [ -n "$rolled" ]; then
        log "롤백 완료: ${rolled}"
    else
        log '되돌릴 수 있는 서비스가 없었다. 배포된 상태를 그대로 둔다'
    fi
    exit 0
fi

# MSA 첫 전환은 사람이 --cutover 로만 한다(--base 도 막는다). .env 를 STACK_MODE=msa 로 바꾼 뒤 첫 전환 전에 Jenkins 가 돌면
# 아래 apply_env_to_stale 가 떠 있는 모놀리스 backend 를 MSA 설정으로 다시 만들고, 첫 전환을 자동으로 돌리면 실패했을 때
# 이미지 롤백이 돈다. 여기서 멈추면 아무것도 바뀌지 않고 롤백 지점도 없어 Jenkins 가 되돌릴 것도 없다
if [ "$STACK_MODE" = msa ] && ! msa_active && [ "$CUTOVER" -eq 0 ]; then
    die "${ENV_NAME} 은 아직 MSA 첫 전환 전이다(${DEPLOY_DIR}/${MSA_ACTIVE_MARK} 없음). 자동 배포하지 않는다 — msa-cutover.sh 절차로 --cutover 를 돌린다"
fi

# 이 코드(02_Backend/services 가 있는 MSA 코드)의 앱은 모놀리스로 배포하지 않는다(--base 는 데이터 계층만이라 허용).
# backend 가 app 안의 체인 경로를 지웠고(BLOCKCHAIN_ENABLED=true 면 기동을 멈춘다) 모놀리스 설정으로는 기동할 때 migration 을
# 돌려 표를 schema 로 옮길 수 있다 — 그러면 Jenkins 가 되돌린 옛 이미지도 뜨지 않는다. 전환은 msa-cutover.sh 로 한다
if [ "$MODE" = deploy ] && [ "$STACK_MODE" = monolith ] && [ -d "${REPO_ROOT}/02_Backend/services" ]; then
    die "이 코드는 STACK_MODE=monolith 로 배포하지 않는다 — MSA 첫 전환 절차(06_Infra/README.md 「MSA 전환」, msa-cutover.sh)를 따른다"
fi

# 첫 전환 전용 검사. 아무것도 바꾸기 전에(파일 동기화·데이터 계층·.env 반영보다 먼저) 한다
if [ "$CUTOVER" -eq 1 ]; then
    [ "$MODE" = deploy ] || die '--cutover 는 --base·--rollback·--commit 과 함께 쓰지 않는다'
    [ -n "${SERVICES// /}" ] && [ -n "$TAG" ] || die '--cutover 에는 --tag 와 전체 --services 가 필요하다'
    # 목록이 빠지면 migration 을 시작한 뒤(되돌리려면 restore 만 가능) 일부 서비스만 뜬다. 필수 목록이 다 있는지 먼저 본다
    for need_svc in db-migrator backend chain-listener $MSA_BACKEND_SERVICES; do
        case " ${SERVICES} " in *" ${need_svc} "*) ;; *) die "--cutover 서비스 목록에 ${need_svc} 가 없다 — 전체 목록을 준다(README 「MSA 전환」 9)" ;; esac
    done
    [ "$STACK_MODE" = msa ] || die '--cutover 는 STACK_MODE=msa 에서만 한다'
    msa_active && die "이미 MSA 로 전환했다(${DEPLOY_DIR}/${MSA_ACTIVE_MARK}). 일반 배포를 쓴다"
    [ -f "$(cutover_dir)/verified" ] || die 'Blockchain 이관 대조가 끝나지 않았다 — msa-cutover.sh 의 freeze·export·prepare·import 를 먼저 한다'
    if [ -f "$(cutover_dir)/app-migrated" ]; then
        log '같은 첫 전환을 다시 돌린다(app DB migration 을 이미 시작했다 — 전진 수정). 이관 재대조는 건너뛴다'
    else
        service_running backend && die '모놀리스 backend 가 떠 있다 — Blockchain 쓰기를 막으려면 msa-cutover.sh freeze 부터 한다'
        service_running chain-listener && die 'chain-listener 가 떠 있다 — msa-cutover.sh freeze 부터 한다'
        # export 뒤에 원본에 쓰기가 들어왔는지, 대상이 바뀌었는지 마지막으로 본다. 다르면 여기서 멈춘다(아직 아무것도 안 바뀜)
        bash "${SCRIPT_DIR}/msa-cutover.sh" --env "$ENV_NAME" verify
    fi
fi

# ---------------------------------------------------------------- 배포 준비
sync_deploy_files

ensure_tags_file

# 컨테이너를 올리기 전에 .env 를 검증한다.
# 잘못된 값으로 올리면 compose 는 성공했다고 보고하고
# 컨테이너만 재시작 루프에 빠진다. 여기서 멈춰야 원인이 보인다.
validate_env

# .env 가 지난 배포 이후 바뀌었는지 본다.
#
# compose 는 서비스별 설정 해시로 재생성 여부를 정하는데, 애초에 그 서비스에
# compose 를 실행하지 않으면 판단 기회조차 없다. deploy.sh 는 변경된 서비스만
# up 하므로, .env 만 고치고 재배포하면 나머지 컨테이너는 옛 값을 계속 들고 돈다.
ENV_CHANGED=0
CUR_ENV_HASH="$(sha256sum "$ENV_FILE" | cut -d' ' -f1)"
if [ "$CUR_ENV_HASH" != "$(cat "$ENV_HASH_FILE" 2>/dev/null || true)" ]; then
    ENV_CHANGED=1
    log '.env 가 지난 배포 이후 바뀌었다. 떠 있는 컨테이너를 모두 새 값으로 다시 만든다'
fi

# 데이터 계층은 항상 떠 있어야 한다. 이미 떠 있으면 compose 가 아무것도 하지 않는다.
log "데이터 계층 확인 (${BASE_SERVICES})"
compose_deploy up -d --no-deps $BASE_SERVICES

# MinIO 버킷이 없으면 업로드가 NoSuchBucket 으로 실패한다.
# 컨테이너는 정상이고 헬스체크도 통과하므로 기능을 써보기 전까지 드러나지 않는다.
#
# minio-init 은 profiles: ["init"] 이라 위 `up` 으로는 뜨지 않는다.
# 일회성 작업이라 BASE_SERVICES 에 넣으면 health-check 가 "exited" 를 장애로 본다.
# -T 는 TTY 할당을 끈다 — Jenkins 에는 TTY 가 없어 빼면 실패한다.
log 'MinIO 버킷 확인'
compose_deploy --profile init run --rm -T minio-init

# GPU 워커 계정과 권한. minio-init 과 같은 이유로 profiles 에 묶여 있다.
# add_user 는 이미 있으면 실패하므로 change_password 로 떨어진다 — 여러 번 돌려도 안전하다.
log 'GPU 워커 계정 확인'
compose_deploy --profile init run --rm -T rabbitmq-init

# .env 가 바뀌었을 때, 이번에 교체하지 않은 앱 컨테이너도 새 값으로 다시 만든다.
# 인자로 "방금 교체한 서비스 목록"을 받아 중복 재생성을 피한다.
apply_env_to_stale() {
    local already="${1:-}" svc
    [ "$ENV_CHANGED" -eq 1 ] || return 0
    for svc in $(running_app_services); do
        case " ${already} " in
            *" ${svc} "*) continue ;;
        esac
        log ".env 변경 반영 ${svc}"
        compose_deploy up -d --no-deps --force-recreate "$svc"
    done
}

if [ "$MODE" = base ]; then
    apply_env_to_stale
    echo "$CUR_ENV_HASH" > "$ENV_HASH_FILE"
    log '데이터 계층만 기동했다'
    exit 0
fi

# ---------------------------------------------------------------- 앱 배포
if [ -z "${SERVICES// /}" ]; then
    log '배포할 애플리케이션 서비스가 없다 (인프라 변경만)'
    apply_env_to_stale
    echo "$CUR_ENV_HASH" > "$ENV_HASH_FILE"
    exit 0
fi

[ -n "$TAG" ] || die '--tag 이 필요하다'


# 롤백 지점을 먼저 기록한다. 이 파일이 있으면 "배포가 진행 중"이라는 뜻이다.
{
    echo "# deployed_at=$(date -Is)"
    echo "# sha=${SHA:-unknown}"
    echo "# services=${SERVICES}"
    [ "$CUTOVER" -eq 1 ] && echo '# cutover=1'
    [ "$STACK_MODE" = msa ] && echo "# schema_before=$(app_schema_version)"
    cat "$TAGS_FILE"
} > "$STATE_FILE"
log "롤백 지점 기록: ${STATE_FILE}"

deployed=''
for svc in $SERVICES; do
    service_exists "$svc" || { warn "$svc: Dockerfile 없음 — 건너뜀"; continue; }
    deployable_here "$svc" || { warn "$svc: ${ENV_NAME} 스택에는 배포하지 않는 서비스다 — 건너뜀"; continue; }

    # 빌드가 실제로 이미지를 만들었는지 확인한다.
    # 없는 이미지를 태그에 적으면 compose 가 레지스트리에서 pull 을 시도하다 실패한다.
    if ! docker image inspect "a302/${svc}:${TAG}" >/dev/null 2>&1; then
        die "이미지가 없다: a302/${svc}:${TAG} — Build 단계가 실패했는지 확인할 것"
    fi

    set_tag "$(service_tagvar "$svc")" "$TAG"
    deployed="${deployed}${deployed:+ }${svc}"
done

# migration 단계(6단계 정책 5, STACK_MODE=msa). 서비스를 바꾸기 전에 소유자 계정으로 적용하고, 계정 권한을 다시 붙인다.
# 순서: app DB(V1~) → 서비스별 계정 → Blockchain DB(V1~) → Blockchain 런타임 계정. 하나라도 실패하면 여기서 멈추고
# 서비스는 바뀌지 않는다(Jenkins 가 롤백한다). migration 은 앞으로만 간다 — 이전 코드도 새 schema 에서 돌도록 만든다.
run_migrations() {
    local tag
    tag="$(sed -n 's/^MIGRATOR_TAG=//p' "$TAGS_FILE" | head -1)"
    docker image inspect "a302/db-migrator:${tag:-current}" >/dev/null 2>&1 \
        || die "migration 이미지가 없다: a302/db-migrator:${tag:-current} — db-migrator 를 빌드할 것(--services 에 넣는다)"
    # 첫 전환이면 migration 을 시작하는 순간부터 전환 전 이미지로는 돌아갈 수 없다(복원만 가능). migration 은 파일마다
    # 트랜잭션이라 중간에 실패해도 앞쪽은 적용된다 — 그래서 실행 **전에** 표시한다. abort·재실행·restore 가 이 표시를 본다
    [ "$CUTOVER" -eq 1 ] && date -Is > "$(cutover_dir)/app-migrated"
    log "migration 1/4 app DB (a302/db-migrator:${tag:-current})"
    compose_deploy --profile migrate run --rm -T app-migrator
    log 'migration 2/4 서비스별 DB 계정·권한'
    compose_deploy --profile migrate run --rm -T db-accounts
    log 'migration 3/4 Blockchain DB'
    compose_deploy up -d --no-deps blockchain-postgres
    compose_deploy --profile migrate run --rm -T blockchain-migrator
    log 'migration 4/4 Blockchain 런타임 계정'
    compose_deploy --profile migrate run --rm -T blockchain-db-account
}

if [ -z "$deployed" ]; then
    rm -f "$STATE_FILE"
    apply_env_to_stale
    echo "$CUR_ENV_HASH" > "$ENV_HASH_FILE"
    log '실제로 배포할 서비스가 없었다'
    exit 0
fi

if [ "$STACK_MODE" = msa ]; then
    run_migrations
    # 의존이 적은 것부터 바꾼다(MSA_DEPLOY_ORDER). 목록에 없는 것은 뒤에 붙인다
    ordered=''
    for svc in $MSA_DEPLOY_ORDER; do
        case " ${deployed} " in *" ${svc} "*) ordered="${ordered}${ordered:+ }${svc}" ;; esac
    done
    for svc in $deployed; do
        case " ${ordered} " in *" ${svc} "*) ;; *) ordered="${ordered}${ordered:+ }${svc}" ;; esac
    done
    deployed="$ordered"
fi

for svc in $deployed; do
    # migration 이미지는 위 run_migrations 가 썼다. 떠 있는 컨테이너가 없다
    [ "$svc" = db-migrator ] && continue
    log "교체 ${svc} → ${TAG}"
    # --no-deps: 이 서비스만 갈아끼운다. 빼면 postgres 까지 재시작된다.
    compose_deploy up -d --no-deps "$svc"
done

if [ "$STACK_MODE" = msa ]; then
    # Gateway 는 이미지가 아니라 설정(./gateway)이 바뀐다. 매번 다시 만들어 새 경로 규칙을 읽게 한다
    log 'Gateway 재기동'
    compose_deploy up -d --no-deps --force-recreate gateway
fi

# .env 가 바뀌었는데 이번에 교체하지 않은 서비스가 있으면 그것도 새로 만든다.
# 안 하면 옛 환경변수를 든 컨테이너가 남아 health-check 에서 걸리고,
# 멀쩡히 배포된 나머지까지 롤백된다.
apply_env_to_stale "$deployed"

# 여기까지 왔으면 모든 컨테이너가 현재 .env 를 반영한다.
echo "$CUR_ENV_HASH" > "$ENV_HASH_FILE"

log '컨테이너 상태:'
compose_deploy ps

log "배포 반영 완료 (${deployed}). 확정은 health-check 통과 후 --commit 으로 한다"
