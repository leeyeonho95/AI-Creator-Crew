#!/usr/bin/env bash
# GPU 작업 큐가 실제로 연결돼 있는지 본다.
#
#   queue-check.sh --env dev [--max-depth 50]
#
# health-check.sh 로는 이 고장이 잡히지 않는다. 브로커 컨테이너는 running 이고
# 백엔드도 healthy 인데 **소비자가 0이면 작업이 쌓이기만 한다.**
# 2026-09-19 에 GPU 서버가 컬링으로 죽은 것을 약 24시간 동안 아무도 몰랐다.
# 큐는 durable 이라 유실은 없었지만, 그동안 사용자 요청은 전부 응답이 없었다.
#
# 보는 것은 두 가지다.
#   소비자 수  0 이면 반대쪽이 죽었다
#   적체       쌓이고 있으면 소비가 못 따라가거나 방금 끊겼다
#
# 종료 코드로 상태를 알린다 — cron 이나 Jenkins 에서 쓰기 위함이다.
#   0 정상 · 1 끊김(소비자 0) · 2 적체

set -euo pipefail
source "$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)/lib.sh"

ENV_ARG=''; MAX_DEPTH=50

while [ $# -gt 0 ]; do
    case "$1" in
        --env)       ENV_ARG="${2:-}"; shift 2 ;;
        --max-depth) MAX_DEPTH="${2:-}"; shift 2 ;;
        *) die "알 수 없는 인자: $1" ;;
    esac
done

require_docker
resolve_env "$ENV_ARG"

# 큐 이름은 compose 오버라이드가 정한다. 백엔드 컨테이너의 환경변수가 정본이다 —
# 여기에 따로 적으면 반드시 갈라진다.
queue_name() {
    local var="$1" cid
    cid="$(compose_deploy ps -q backend 2>/dev/null || true)"
    [ -n "$cid" ] || return 1
    docker exec "$cid" printenv "$var" 2>/dev/null || true
}

JOB_QUEUE="$(queue_name GPU_JOB_QUEUE || true)"
RESULT_QUEUE="$(queue_name GPU_RESULT_QUEUE || true)"

# 백엔드가 아직 안 떴으면 환경 기본값으로 떨어진다.
#
# 이름을 문자열로 깎아 만들지 않는다. prod 는 gpu_queue_prod / gpu_result_queue_prod 라
# 접미사가 뒤에 붙는데, gpu_queue_prod 에서 _queue 앞을 잘라 _result_queue 를 이어붙이면
# gpu_result_queue 가 나온다 — 접미사가 사라져 "큐가 없다"는 오진이 났다.
# 두 이름을 각각 적는다. 정본은 docker-compose.{dev,prod}.yml 이다.
if [ -z "$JOB_QUEUE" ] || [ -z "$RESULT_QUEUE" ]; then
    if [ "$ENV_NAME" = prod ]; then
        : "${JOB_QUEUE:=gpu_queue_prod}"
        : "${RESULT_QUEUE:=gpu_result_queue_prod}"
    else
        : "${JOB_QUEUE:=gpu_queue}"
        : "${RESULT_QUEUE:=gpu_result_queue}"
    fi
    warn "백엔드 컨테이너에서 큐 이름을 읽지 못했다 — 기본값 ${JOB_QUEUE} / ${RESULT_QUEUE} 로 본다"
fi

RABBIT_CID="$(compose_deploy ps -q rabbitmq 2>/dev/null || true)"
[ -n "$RABBIT_CID" ] || die "rabbitmq 컨테이너가 없다 — deploy.sh --env ${ENV_NAME} --base 를 먼저 실행할 것"

# rabbitmqctl 은 큐를 만들지 않는다. 없는 큐는 목록에 안 나올 뿐이다.
# (queue_declare 로 확인하면 인자가 다를 때 406 이 나고 워커가 재접속 루프에 빠진다)
# 출력이 비는 것과 명령이 실패하는 것은 **다르다.**
#
# 큐가 하나도 없으면 rabbitmqctl 은 성공하면서 아무것도 안 찍는다.
# 그걸 읽기 실패로 보면 "브로커가 고장났다"는 오진이 나온다 — 실제로 그랬다.
# 새 볼륨으로 띄운 직후가 정확히 이 상태다.
if ! snapshot="$(docker exec "$RABBIT_CID"         rabbitmqctl -q list_queues name messages consumers 2>&1)"; then
    warn "$snapshot"
    die '큐 목록을 읽지 못했다 — 브로커가 기동 중이거나 권한 문제다'
fi

if [ -z "$snapshot" ]; then
    warn '큐가 하나도 없다'
    warn '    Spring 이 아직 선언하지 않았다. 백엔드에 AMQP 가 들어오기 전이면 정상이다'
    warn '    GPU 워커는 큐를 만들지 않는다(DECLARE_QUEUES=0) — 붙을 곳이 없어 재접속만 반복한다'
fi

status=0

report() {
    local queue="$1" role="$2" line depth consumers
    line="$(printf '%s\n' "$snapshot" | awk -v q="$queue" '$1 == q')"

    if [ -z "$line" ]; then
        warn "${queue}: 큐가 없다 (${role})"
        warn "    Spring 이 아직 선언하지 않았다. 백엔드가 떴는지 본다"
        status=1
        return
    fi

    depth="$(printf '%s' "$line" | awk '{print $2}')"
    consumers="$(printf '%s' "$line" | awk '{print $3}')"
    log "${queue}  적체 ${depth}  소비자 ${consumers}  (${role})"

    if [ "$consumers" -eq 0 ]; then
        warn "    소비자가 없다 — 반대쪽이 죽었다"
        status=1
    fi
    if [ "$depth" -gt "$MAX_DEPTH" ]; then
        warn "    적체가 ${MAX_DEPTH} 를 넘었다"
        [ "$status" -eq 0 ] && status=2
    fi
}

log "── GPU 작업 큐 (${ENV_NAME}) ──"
report "$JOB_QUEUE"    "GPU 워커가 소비"
report "$RESULT_QUEUE" "Spring 이 소비"

case "$status" in
    0) log '큐 연결 정상' ;;
    1) warn '큐가 끊겼다. GPU 서버의 tmux 세션과 터널을 먼저 본다 (gpu-worker-context.md 의 복구 절차)' ;;
    2) warn '적체가 쌓이고 있다. 소비는 되는데 못 따라가는 상태다' ;;
esac

exit "$status"
