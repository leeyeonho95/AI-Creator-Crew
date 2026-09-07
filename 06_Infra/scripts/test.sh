#!/usr/bin/env bash
# 변경된 서비스의 테스트를 돌린다.
#
#   test.sh --services "backend frontend"
#
# 테스트 설정이 아직 없는 서비스는 조용히 건너뛴다.
# 각 팀이 테스트를 붙이는 순간 여기가 자동으로 켜진다.
#
# 프론트/ML/리스너는 호스트를 오염시키지 않으려고 컨테이너 안에서 돌린다.
# 백엔드는 gradle 캐시 재사용이 커서 워크스페이스에서 그대로 돌린다.

set -euo pipefail
source "$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)/lib.sh"

SERVICES=''
while [ $# -gt 0 ]; do
    case "$1" in
        --services) SERVICES="${2:-}"; shift 2 ;;
        *) die "알 수 없는 인자: $1" ;;
    esac
done

cd "$REPO_ROOT"

if [ -z "${SERVICES// /}" ]; then
    log '테스트할 서비스가 없다'
    exit 0
fi

# 컨테이너 안에서 돌릴 때는 호스트 절대경로를 넘겨야 한다.
# Jenkins 컨테이너에서 실행되더라도 /var/jenkins_home 이 동일 경로로
# 마운트돼 있어 호스트 도커 데몬이 같은 경로를 찾는다.
run_in() {
    local image="$1" dir="$2" cmd="$3"
    docker run --rm \
        -v "${REPO_ROOT}/${dir}:/app" -w /app \
        -u "$(id -u):$(id -g)" \
        -e HOME=/tmp \
        "$image" sh -euc "$cmd"
}

for svc in $SERVICES; do
    case "$svc" in
        backend)
            if [ -x 02_Backend/gradlew ]; then
                log '02_Backend — gradle test'
                ( cd 02_Backend && ./gradlew --no-daemon test )
            else
                warn '02_Backend/gradlew 없음 — 건너뜀'
            fi
            ;;
        frontend)
            if [ -f 01_Frontend/package.json ] && grep -q '"test"' 01_Frontend/package.json; then
                log '01_Frontend — npm test'
                run_in node:20-alpine 01_Frontend \
                    'npm ci --no-audit --no-fund && npm test'
            else
                warn '01_Frontend 테스트 스크립트 없음 — 건너뜀'
            fi
            ;;
        ml)
            if [ -d 05_ML/tests ] && [ -f 05_ML/requirements.txt ]; then
                log '05_ML — pytest'
                run_in python:3.11-slim 05_ML \
                    'pip install -q --no-cache-dir -r requirements.txt pytest && python -m pytest -q'
            else
                warn '05_ML 테스트 없음 — 건너뜀'
            fi
            ;;
        chain-listener)
            if [ -f 03_Chain/listener/package.json ] && grep -q '"test"' 03_Chain/listener/package.json; then
                log '03_Chain/listener — npm test'
                run_in node:20-alpine 03_Chain/listener \
                    'npm ci --no-audit --no-fund && npm test'
            else
                warn '03_Chain/listener 테스트 없음 — 건너뜀'
            fi
            ;;
        *) warn "알 수 없는 서비스: ${svc}" ;;
    esac
done

log '테스트 단계 종료'
