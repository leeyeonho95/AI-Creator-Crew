#!/usr/bin/env bash
# 다시 빌드해야 할 서비스 이름을 공백으로 구분해 stdout 으로 출력한다.
# 그 외 모든 메시지는 stderr 로 보낸다. 호출부가 결과를 그대로 파싱한다.
#
#   changed-services.sh                 # HEAD~1..HEAD 비교
#   changed-services.sh --since <sha>   # <sha>..HEAD 비교 (웹훅의 before)
#   changed-services.sh --all           # 존재하는 서비스 전부
#   changed-services.sh --kind check    # 배포하지 않고 테스트만 할 대상 (03_Chain/contracts)
#
# Dockerfile 이 아직 없는 서비스는 결과에서 제외한다.
# 앱 코드가 저장소에 들어오기 전에도 파이프라인이 초록불로 돌게 하려는 것이다.

set -euo pipefail
source "$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)/lib.sh"

SINCE=''
ALL=0
KIND='build'

while [ $# -gt 0 ]; do
    case "$1" in
        --since) SINCE="${2:-}"; shift 2 ;;
        --all)   ALL=1; shift ;;
        --kind)  KIND="${2:-}"; shift 2 ;;
        # 배포 환경. 주면 그 환경의 STACK_MODE 를 읽어 MSA 업무 서비스까지 고른다(없으면 모놀리스 목록)
        --env)   resolve_env "${2:-}"; shift 2 ;;
        *) die "알 수 없는 인자: $1" ;;
    esac
done

case "$KIND" in
    build) TARGETS="$APP_SERVICES";   EXISTS=service_exists ;;
    check) TARGETS="$CHECK_SERVICES"; EXISTS=check_service_exists ;;
    *) die "--kind 는 build 또는 check 여야 한다 (받은 값: '${KIND}')" ;;
esac

cd "$REPO_ROOT"

emit() {
    local out='' svc
    for svc in "$@"; do
        if "$EXISTS" "$svc"; then
            out="${out}${out:+ }${svc}"
        else
            warn "$svc: $(service_dir "$svc") 가 아직 구현되지 않았다 — 건너뜀"
        fi
    done
    echo "$out"
}

if [ "$ALL" -eq 1 ]; then
    warn '전체 재빌드 모드'
    emit $TARGETS
    exit 0
fi

# 비교 기준을 정한다. 웹훅이 준 before 가 로컬에 없을 수도 있다(force push, 얕은 클론).
BASE=''
if [ -n "$SINCE" ] && git cat-file -e "${SINCE}^{commit}" 2>/dev/null; then
    BASE="$SINCE"
elif git rev-parse -q --verify 'HEAD~1' >/dev/null 2>&1; then
    warn "기준 커밋 '${SINCE:-없음}' 을 찾을 수 없다. HEAD~1 로 대체한다"
    BASE='HEAD~1'
else
    warn '비교할 이전 커밋이 없다. 전체를 빌드한다'
    emit $TARGETS
    exit 0
fi

CHANGED="$(git diff --name-only "${BASE}" HEAD)"
warn "변경 파일 $(printf '%s\n' "$CHANGED" | grep -c . || true) 개 (${BASE}..HEAD)"

selected=''
for svc in $TARGETS; do
    dir="$(service_dir "$svc")"
    # 자기 디렉터리에 더해, 밖에 있는 의존 경로도 본다. 둘 중 하나만 걸려도 선택한다.
    # service_extra_paths 는 대부분 빈 문자열이라 안쪽 for 가 아예 돌지 않는다.
    hit=0
    if printf '%s\n' "$CHANGED" | grep -q "^${dir}/"; then
        hit=1
    else
        for extra in $(service_extra_paths "$svc"); do
            if printf '%s\n' "$CHANGED" | grep -q "^${extra}"; then
                warn "${svc}: ${extra} 가 바뀌었다 — 의존 경로라 함께 테스트한다"
                hit=1
                break
            fi
        done
    fi
    if [ "$hit" -eq 1 ]; then
        selected="${selected}${selected:+ }${svc}"
    fi
done

# 06_Infra 의 compose / Dockerfile 이 바뀌면 이미지 구성이 달라진 것이다.
# 어느 서비스가 영향받는지 알 수 없으므로 전부 다시 빌드한다.
#
# APP_SERVICES 가 아니라 TARGETS 다. --kind check 로 불렀을 때도 APP_SERVICES 를
# 넣으면 contracts 가 빠지고 프론트·리스너가 대신 들어간다. Jenkinsfile 이
# BUILD_SERVICES 와 CHECK_SERVICES 를 합쳐 test.sh 에 넘기므로 그 둘은 테스트가
# 두 번 돌고, 컨트랙트 테스트는 조용히 건너뛰어진다.
if printf '%s\n' "$CHANGED" | grep -qE '^06_Infra/(docker-compose|Jenkinsfile)'; then
    warn '인프라 정의가 바뀌었다. 전체를 다시 빌드한다'
    selected="$TARGETS"
fi

emit $selected
