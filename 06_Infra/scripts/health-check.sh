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

require_docker
resolve_env "$ENV_ARG"

failed=0

# 컨테이너가 이 프로젝트에 존재하는지
# 멈춘(exited) 컨테이너도 "있다"로 본다(-a). 빼면 죽은 서비스가 "아직 배포되지 않음"으로 건너뛰어진다 —
# Gateway 뒤에 없는 blockchain-service 는 그러면 아무 데서도 잡히지 않는다(MSA 첫 전환 리허설에서 드러났다)
container_present() {
    [ -n "$(compose_deploy ps -a -q "$1" 2>/dev/null || true)" ]
}

# 컨테이너가 재시작 루프에 빠졌는지 — 502의 가장 흔한 원인
check_running() {
    local svc="$1" cid state
    cid="$(compose_deploy ps -a -q "$svc" 2>/dev/null || true)"
    [ -n "$cid" ] || return 0
    state="$(docker inspect -f '{{.State.Status}}' "$cid")"
    if [ "$state" != running ]; then
        warn "${svc}: 컨테이너 상태가 '${state}' 다"
        docker logs --tail 40 "$cid" 2>&1 | sed 's/^/    /' >&2
        return 1
    fi
    return 0
}

# 호스트에 게시된 포트로 HTTP 응답을 기다린다.
#
# 검사 컨테이너를 `--network host` 로 띄우는 것이 핵심이다.
# 서비스 포트는 CLAUDE.md 규칙 4 에 따라 127.0.0.1 에만 게시된다.
# Jenkins 컨테이너에서 host.docker.internal(=브리지 게이트웨이 172.17.0.1)로
# 부르면 루프백 리스너에 닿지 못하고, ufw 가 DROP 해서 "거부"가 아니라
# "타임아웃"이 난다. 실제로 이것 때문에 Verify 가 통과하지 못했다.
#
# --network host 로 호스트 네트워크 네임스페이스에 들어가면
# 127.0.0.1 이 호스트의 진짜 루프백이 된다. nginx 가 쓰는 경로와 동일하다.
# docker run 은 호스트 데몬이 실행하므로, 이 스크립트가 Jenkins 안에서 돌든
# 호스트에서 직접 돌든 결과가 같다.
wait_http() {
    local svc="$1" port="$2" path="$3" cid
    local url="http://127.0.0.1:${port}${path}"
    log "${svc} 응답 확인 — ${url}"

    if docker run --rm --network host alpine sh -c "
            for i in \$(seq 1 ${RETRIES}); do
                if wget -q -O /dev/null -T 5 '${url}'; then
                    echo \"    응답 OK (\${i}회째)\"
                    exit 0
                fi
                sleep ${INTERVAL}
            done
            exit 1
        "; then
        return 0
    fi

    warn "${svc} 실패 — ${url} 에서 ${RETRIES}회 응답 없음"
    cid="$(compose_deploy ps -q "$svc" 2>/dev/null || true)"
    if [ -n "$cid" ]; then
        warn "${svc} 최근 로그:"
        docker logs --tail 40 "$cid" 2>&1 | sed 's/^/    /' >&2
    fi
    return 1
}

# 호스트 포트가 없는 서비스(MSA 업무 서비스)는 컨테이너 안에서 readiness 를 본다. 이미지에 wget 이 있다(Dockerfile.service)
wait_exec_http() {
    local svc="$1" port="$2" cid i
    cid="$(compose_deploy ps -q "$svc" 2>/dev/null || true)"
    log "${svc} 준비 상태 확인 — 컨테이너 안 127.0.0.1:${port}/actuator/health/readiness"
    for i in $(seq 1 "${RETRIES}"); do
        if docker exec "$cid" wget -q -O /dev/null -T 5 "http://127.0.0.1:${port}/actuator/health/readiness" 2>/dev/null; then
            echo "    준비됨 (${i}회째)"
            return 0
        fi
        sleep "${INTERVAL}"
    done
    warn "${svc} 실패 — ${RETRIES}회 준비되지 않음"
    docker logs --tail 40 "$cid" 2>&1 | sed 's/^/    /' >&2
    return 1
}

service_port() {
    case "$1" in
        identity-service) echo 8081 ;; artwork-service) echo 8082 ;; evaluation-service) echo 8083 ;;
        blockchain-service) echo 8084 ;; studio-service) echo 8085 ;; mentoring-service) echo 8086 ;;
    esac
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
    # migration 이미지는 한 번 돌고 끝난다. 성공 여부는 deploy.sh 가 이미 봤다
    [ "$svc" = db-migrator ] && continue
    if ! container_present "$svc"; then
        warn "${svc}: 아직 배포되지 않음 — 건너뜀"
        continue
    fi
    check_running "$svc" || { failed=1; continue; }

    case "$svc" in
        frontend)
            wait_http 'frontend' "$(frontend_port)" '/' || failed=1
            ;;
        backend)
            # 백엔드는 /actuator/health 만 노출한다 (application.yml 의
            # management.endpoints.web.exposure.include: health,info).
            # actuator 를 nginx 로 외부에 열지는 않는다. 여기서만 본다.
            if [ "$STACK_MODE" = msa ]; then
                # MSA 스택의 backend 는 호스트 포트를 gateway 에 넘겼다. gateway 를 거쳐 app 준비 상태를 본다
                wait_http 'backend' "$(backend_port)" '/actuator/health/ready/legacy-app' || failed=1
            else
                wait_http 'backend' "$(backend_port)" '/actuator/health' || failed=1
            fi
            ;;
        identity-service|artwork-service|evaluation-service|blockchain-service|studio-service|mentoring-service)
            wait_exec_http "$svc" "$(service_port "$svc")" || failed=1
            ;;
        test)
            # prod 에는 애초에 배포되지 않으므로 여기까지 오지 않는다
            # (container_present 가 먼저 걸러낸다).
            wait_http 'test' "$(test_port)" '/' || failed=1
            ;;
        *)
            # ml 과 chain-listener 는 호스트 포트를 열지 않는다.
            # 컨테이너가 살아 있는지까지만 본다.
            log "${svc} 실행 중 (포트 미노출 — 상태만 확인)"
            ;;
    esac
done

if [ "$STACK_MODE" = msa ]; then
    log "── Gateway ──"
    if container_present gateway && check_running gateway; then
        # 사용자 요청이 실제로 지나는 길. 서비스별 준비 상태를 gateway 를 거쳐 본다(02_Backend/infra/nginx/msa.conf)
        for ready in identity artwork evaluation studio mentoring legacy-app; do
            wait_http "gateway→${ready}" "$(backend_port)" "/actuator/health/ready/${ready}" || failed=1
        done
    else
        warn 'gateway: 컨테이너가 없거나 멈춰 있다'
        failed=1
    fi
fi

if [ "$failed" -ne 0 ]; then
    die '헬스체크 실패'
fi

log '헬스체크 통과'
