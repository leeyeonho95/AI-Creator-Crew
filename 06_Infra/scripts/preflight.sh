#!/usr/bin/env bash
# 머지하기 전에 Jenkins 가 할 일을 그대로 해본다.
#
#   preflight.sh                      # origin/dev..HEAD 변경분
#   preflight.sh --services backend   # 특정 서비스만
#   preflight.sh --all                # 전부
#
# **Jenkins 에서 처음 실패하는 것을 막는 게 목적이다.**
# 지금까지 배포가 막힌 일곱 번 중 여섯 번은 로컬에서 한 번만 돌려봤으면
# 머지 전에 잡혔을 것들이었다 — gradle 모듈 누락, config 상수 증발,
# 환경변수 이름 불일치, 스타일 개수 변경, 투표 규칙 변경.
#
# Jenkinsfile 의 Detect → Build → Test 와 **같은 스크립트를 같은 순서로** 부른다.
# 여기가 통과하면 Jenkins 도 통과한다. 다르게 동작하면 그건 이 스크립트의 버그다.
#
# ⚠️ 도커가 필요하다. 백엔드 테스트는 Testcontainers 를 쓰므로
#    /var/run/docker.sock 이 있어야 한다 — **Windows 에서는 돌지 않는다.**
#    서버에서 돌리거나, 리눅스 개발 환경에서 돌린다.

set -euo pipefail
source "$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)/lib.sh"

ENV_ARG='dev'; SERVICES=''; ALL=0; SKIP_BUILD=0
BASE_REF="${PREFLIGHT_BASE:-origin/dev}"

while [ $# -gt 0 ]; do
    case "$1" in
        --env)        ENV_ARG="${2:-}"; shift 2 ;;
        --services)   SERVICES="${2:-}"; shift 2 ;;
        --all)        ALL=1; shift ;;
        --skip-build) SKIP_BUILD=1; shift ;;
        --base)       BASE_REF="${2:-}"; shift 2 ;;
        *) die "알 수 없는 인자: $1" ;;
    esac
done

cd "$REPO_ROOT"

# ── ① 이름 계약 — 도커가 없어도 돈다. 가장 싸고 가장 많이 잡는다
log '── ① 이름 계약 ──'
bash "${SCRIPT_DIR}/check-contracts.sh"

require_docker
resolve_env "$ENV_ARG"

# ── ② 무엇이 바뀌었나
log '── ② 변경 감지 ──'
if [ "$ALL" -eq 1 ]; then
    SERVICES="$(bash "${SCRIPT_DIR}/changed-services.sh" --all 2>/dev/null)"
    CHECKS="$(bash "${SCRIPT_DIR}/changed-services.sh" --all --kind check 2>/dev/null)"
elif [ -n "${SERVICES// /}" ]; then
    CHECKS=''
else
    if ! git rev-parse -q --verify "$BASE_REF" >/dev/null 2>&1; then
        die "기준 ref 를 찾을 수 없다: ${BASE_REF} — git fetch 를 먼저 하거나 --base 로 지정할 것"
    fi
    SERVICES="$(bash "${SCRIPT_DIR}/changed-services.sh" --since "$BASE_REF" 2>/dev/null)"
    CHECKS="$(bash "${SCRIPT_DIR}/changed-services.sh" --since "$BASE_REF" --kind check 2>/dev/null)"
fi
log "빌드 대상: ${SERVICES:-(없음)}"
log "검사 대상: ${CHECKS:-(없음)}"

# ── ③ 이미지 빌드
#
# 태그에 preflight 를 쓴다. .tags 를 건드리지 않으므로 **배포에 영향이 없다.**
# 실수로 이 이미지가 배포되는 일도 없다 — deploy.sh 는 .tags 만 본다.
if [ "$SKIP_BUILD" -eq 0 ] && [ -n "${SERVICES// /}" ]; then
    log '── ③ 이미지 빌드 ──'
    bash "${SCRIPT_DIR}/build.sh" --env "$ENV_NAME" \
        --tag "preflight-$(date +%H%M%S)" --services "$SERVICES"
else
    log '── ③ 이미지 빌드 — 건너뜀 ──'
fi

# ── ④ 테스트
log '── ④ 테스트 ──'
if bash "${SCRIPT_DIR}/test.sh" --services "$SERVICES $CHECKS"; then
    log ''
    log '프리플라이트 통과. 머지해도 Jenkins 가 같은 결과를 낸다'
    exit 0
fi

# 여기부터는 실패 분석이다.
#
# 백엔드 테스트가 깨지면 콘솔이 수백 줄이 되는데 대부분은 쓸모가 없다.
# DefaultCacheAwareContextLoaderDelegate:157 은 "앞에서 실패한 컨텍스트라 건너뛴다"는
# 표시일 뿐이고, 진짜 원인은 :195 하나에만 있다. 실제로 244개 중 243개가 그랬다.
# 사람이 그걸 가려내느라 매번 시간을 쓴다 — 여기서 대신 뽑아준다.
warn ''
warn '── 실패 원인 ──'

RESULTS='02_Backend/app/build/test-results/test'
if [ -d "$RESULTS" ]; then
    root="$(grep -rhoE 'Caused by: [^&<]{0,240}' "$RESULTS"/*.xml 2>/dev/null | sort -u || true)"
    if [ -n "$root" ]; then
        printf '%s\n' "$root" | sed 's/^/    /' >&2
    fi
    msg="$(grep -rhoE 'message="[^"]{0,240}"' "$RESULTS"/*.xml 2>/dev/null \
        | grep -v 'DefaultCacheAwareContextLoaderDelegate' | sort -u | head -5 || true)"
    if [ -n "$msg" ]; then
        warn '── 단정 실패 ──'
        printf '%s\n' "$msg" | sed 's/^/    /' >&2
    fi
    warn "전체 리포트: ${RESULTS%/test-results/test}/reports/tests/test/index.html"
else
    warn '백엔드 테스트 결과가 없다 — 프론트나 ML 에서 실패했을 수 있다'
fi

die '프리플라이트 실패. 이대로 머지하면 Jenkins 도 같은 곳에서 멈춘다'
