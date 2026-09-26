#!/usr/bin/env bash
# 가입 보상이 제때 전달되는지 본다(MSA 6단계 정책 10).
#
#   signup-reward-check.sh --env dev
#
# 지갑을 연결하면 가입 보상 이벤트가 Identity outbox 에 PENDING 으로 쌓이고, relay 가 Blockchain Service 로 넘긴다.
# 10분이 지나도 PENDING 이면 relay·Blockchain Service·RPC 중 하나가 막힌 것이다. 사용자는 보상을 못 받은 채 기다리고,
# health-check.sh 로는 이 고장이 안 잡힌다 — 컨테이너는 모두 healthy 다.
#
# identity-service 의 감시 API(GET /internal/v1/ops/signup-rewards/overdue)를 컨테이너 안에서 부른다. 내부 API 는
# Gateway 를 지나지 않으므로 바깥에서 부를 수 없고, 키는 컨테이너의 환경변수를 쓴다(여기에 적지 않는다).
#
# 종료 코드로 상태를 알린다 — Jenkins(Jenkinsfile.signup-reward-watch)가 상태가 바뀔 때만 알린다.
#   0 정상 · 1 10분 넘게 PENDING 인 가입 보상이 있다 · 3 확인할 수 없다(서비스가 없거나 응답 없음)

set -euo pipefail
source "$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)/lib.sh"

ENV_ARG=''

while [ $# -gt 0 ]; do
    case "$1" in
        --env) ENV_ARG="${2:-}"; shift 2 ;;
        *) die "알 수 없는 인자: $1" ;;
    esac
done

require_docker
resolve_env "$ENV_ARG"

IDENTITY_CID="$(compose_deploy ps -q identity-service 2>/dev/null || true)"
if [ -z "$IDENTITY_CID" ]; then
    warn "identity-service 컨테이너가 없다 (${ENV_NAME}) — 가입 보상 감시를 할 수 없다"
    exit 3
fi

# 포트·키는 컨테이너 환경변수가 정본이다. 작은따옴표로 넘겨 호스트 셸이 펼치지 않게 한다
if ! body="$(docker exec "$IDENTITY_CID" sh -c 'wget -qO- -T 5 --header "X-Internal-Api-Key: ${AICC_SERVICE_INTERNAL_KEY}" "http://127.0.0.1:${SERVER_PORT:-8081}/internal/v1/ops/signup-rewards/overdue"' 2>&1)"; then
    warn "감시 API 가 응답하지 않았다: ${body}"
    exit 3
fi

overdue="$(printf '%s' "$body" | sed -n 's/.*"overdue":\([0-9][0-9]*\).*/\1/p')"
failed="$(printf '%s' "$body" | sed -n 's/.*"failed":\([0-9][0-9]*\).*/\1/p')"
oldest="$(printf '%s' "$body" | sed -n 's/.*"oldestOccurredAt":"\([^"]*\)".*/\1/p')"
threshold="$(printf '%s' "$body" | sed -n 's/.*"thresholdMinutes":\([0-9][0-9]*\).*/\1/p')"

if [ -z "$overdue" ]; then
    warn "감시 API 응답을 읽지 못했다: ${body}"
    exit 3
fi

log "── 가입 보상 전달 (${ENV_NAME}) ──"
log "${threshold:-10}분 넘게 PENDING ${overdue}  (가장 오래된 것 ${oldest:-없음})  ·  멈춘 것(FAILED) ${failed:-0}"

if [ "$overdue" -gt 0 ]; then
    warn '가입 보상이 전달되지 않고 있다. identity-service 로그의 SIGNUP_REWARD_PENDING_OVERDUE 와'
    warn '    blockchain-service 상태(health, RPC·listener 연결)를 먼저 본다. 복구되면 relay 가 같은 이벤트를 다시 보낸다(멱등)'
    exit 1
fi
log '가입 보상 전달 정상'
