#!/usr/bin/env bash
# 배포된 스택이 실제로 응답하는지 확인한다.
#
#   health-check.sh --env dev [--retries 20] [--interval 3]
#
# 아직 배포되지 않은 서비스는 실패로 보지 않는다.
# 앱 코드가 들어오기 전에도 파이프라인이 통과해야 하기 때문이다.
# 반대로 "컨테이너는 있는데 응답하지 않는" 경우는 실패로 처리한다.

set -euo pipefail
source "$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)/lib.sh"

ENV_ARG=''; RETRIES=20; INTERVAL=3

while [ $# -gt 0 ]; do
    case "$1" in
        --env)      ENV_ARG="${2:-}"; shift 2 ;;
        --retries)  RETRIES="${2:-}"; shift 2 ;;
        --interval) INTERVAL="${2:-}"; shift 2 ;;
        *) die "알 수 없는 인자: $1" ;;
    esac
done

resolve_env "$ENV_ARG"

# Jenkins 컨테이너 안에서는 호스트의 127.0.0.1 에 닿을 수 없다.
# docker-compose.infra.yml 이 host.docker.internal 을 host-gateway 로 매핑해 둔다.
if [ -f /.dockerenv ]; then
    HOST='host.docker.internal'
else
    HOST='127.0.0.1'
fi
log "검사 대상 호스트: ${HOST}"

failed=0

# 컨테이너가 이 프로젝트에 존재하는지
container_present() {
    [ -n "$(compose_deploy ps -q "$1" 2>/dev/null || true)" ]
}

# 컨테이너가 재시작 루프에 빠졌는지 — 502의 가장 흔한 원인
check_running() {
    local svc="$1" cid state
    cid="$(compose_deploy ps -q "$svc" 2>/dev/null || true)"
    [ -n "$cid" ] || return 0
    state="$(docker inspect -f '{{.State.Status}}' "$cid")"
    if [ "$state" != running ]; then
        warn "${svc}: 컨테이너 상태가 '${state}' 다"
        docker logs --tail 40 "$cid" 2>&1 | sed 's/^/    /' >&2
        return 1
    fi
    return 0
}

# HTTP 응답을 기다린다
wait_http() {
    local label="$1" url="$2" i
    for (( i = 1; i <= RETRIES; i++ )); do
        if curl -fsS -m 5 -o /dev/null "$url"; then
            log "${label} OK — ${url} (${i}회째)"
            return 0
        fi
        sleep "$INTERVAL"
    done
    warn "${label} 실패 — ${url} 에서 ${RETRIES}회 응답 없음"
    return 1
}

log "── 데이터 계층 ──"
for svc in $BASE_SERVICES; do
    if container_present "$svc"; then
        check_running "$svc" || failed=1
    else
        warn "${svc}: 컨테이너 없음"
        failed=1
    fi
done

log "── 애플리케이션 ──"
for svc in $APP_SERVICES; do
    if ! container_present "$svc"; then
        warn "${svc}: 아직 배포되지 않음 — 건너뜀"
        continue
    fi
    check_running "$svc" || { failed=1; continue; }

    case "$svc" in
        frontend)
            wait_http 'frontend' "http://${HOST}:$(frontend_port)/" || failed=1
            ;;
        backend)
            wait_http 'backend' "http://${HOST}:$(backend_port)/api/health" || failed=1
            ;;
        *)
            # ml 과 chain-listener 는 호스트 포트를 열지 않는다.
            # 컨테이너가 살아 있는지까지만 본다.
            log "${svc} 실행 중 (포트 미노출 — 상태만 확인)"
            ;;
    esac
done

if [ "$failed" -ne 0 ]; then
    die '헬스체크 실패'
fi

log '헬스체크 통과'
