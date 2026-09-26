#!/usr/bin/env bash
# 지정한 서비스의 이미지를 빌드번호 태그로 굽는다.
#
#   build.sh --env dev --tag dev-42 --services "backend frontend"
#
# 반드시 워크스페이스(체크아웃된 저장소)에서 실행해야 한다.
# build 컨텍스트(../01_Frontend 등)는 여기에만 있다.
#
# Jenkins 컨테이너에서 돌 때 이 경로들이 호스트 도커 데몬에게도 유효한 이유는
# docker-compose.infra.yml 이 /var/jenkins_home 을 동일 경로로 마운트하기 때문이다.

set -euo pipefail
source "$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)/lib.sh"

ENV_ARG=''; TAG=''; SERVICES=''

while [ $# -gt 0 ]; do
    case "$1" in
        --env)      ENV_ARG="${2:-}"; shift 2 ;;
        --tag)      TAG="${2:-}"; shift 2 ;;
        --services) SERVICES="${2:-}"; shift 2 ;;
        *) die "알 수 없는 인자: $1" ;;
    esac
done

require_docker
resolve_env "$ENV_ARG"
[ -n "$TAG" ] || die '--tag 이 필요하다'
[ -f "$ENV_FILE" ] || die "환경 파일이 없다: ${ENV_FILE} — scripts/bootstrap.sh 를 먼저 실행할 것"

if [ -z "${SERVICES// /}" ]; then
    log '빌드할 서비스가 없다'
    exit 0
fi

for svc in $SERVICES; do
    service_exists "$svc" || { warn "$svc: Dockerfile 없음 — 건너뜀"; continue; }
    deployable_here "$svc" || { warn "$svc: ${ENV_NAME} 스택에는 배포하지 않는 서비스다 — 건너뜀"; continue; }
    tagvar="$(service_tagvar "$svc")"

    log "빌드 ${svc} → a302/${svc}:${TAG}"
    # 태그 변수만 셸 환경에 넣는다. compose 는 셸 환경을 --env-file 보다 우선한다.
    # --pull 로 베이스 이미지를 매번 최신으로 당긴다.
    export "${tagvar}=${TAG}"
    # db-migrator 이미지는 migration 작업(app-migrator) 정의로 만든다(STACK_MODE=msa)
    compose_build build --pull "$(compose_service "$svc")"
    unset "${tagvar}"
done

log "빌드 완료: ${SERVICES}"
