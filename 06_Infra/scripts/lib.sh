#!/usr/bin/env bash
# 배포 스크립트 공통 함수. 단독 실행하지 않고 source 한다.
#
# 서비스 이름 ↔ 소스 디렉터리 ↔ 이미지 태그 변수의 대응은 여기 한 곳에만 둔다.
# 여러 군데 흩어지면 서비스를 추가할 때 반드시 한 곳을 빠뜨린다.

set -euo pipefail

# 이 파일 기준으로 06_Infra 와 저장소 루트를 찾는다. 호출 위치와 무관하게 동작한다.
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
INFRA_DIR="$(dirname "$SCRIPT_DIR")"
REPO_ROOT="$(dirname "$INFRA_DIR")"

# 서버 고정 경로. 워크스페이스는 빌드마다 지워지므로 .env 와 배포 산출물은 여기 둔다.
DEPLOY_ROOT="${DEPLOY_ROOT:-/srv/a302}"

# 배포 대상 애플리케이션 서비스
APP_SERVICES="frontend backend ml chain-listener"
# 앱보다 먼저 떠 있어야 하는 서비스. 배포 때 재시작하지 않는다.
BASE_SERVICES="postgres redis minio"

log()  { printf '\033[1;34m▶\033[0m %s\n' "$*"; }
warn() { printf '\033[1;33m!\033[0m %s\n' "$*" >&2; }
die()  { printf '\033[1;31m✖\033[0m %s\n' "$*" >&2; exit 1; }

# 서비스 → 소스 디렉터리 (저장소 루트 기준 상대 경로)
service_dir() {
    case "$1" in
        frontend)       echo '01_Frontend' ;;
        backend)        echo '02_Backend' ;;
        ml)             echo '05_ML' ;;
        chain-listener) echo '03_Chain/listener' ;;
        *) die "알 수 없는 서비스: $1" ;;
    esac
}

# 서비스 → docker-compose.yml 이 참조하는 태그 환경변수 이름
service_tagvar() {
    case "$1" in
        frontend)       echo 'FRONTEND_TAG' ;;
        backend)        echo 'BACKEND_TAG' ;;
        ml)             echo 'ML_TAG' ;;
        chain-listener) echo 'LISTENER_TAG' ;;
        *) die "알 수 없는 서비스: $1" ;;
    esac
}

# 소스 디렉터리와 Dockerfile 이 실제로 있는지. 아직 구현되지 않은 서비스를 걸러낸다.
service_exists() {
    local dir; dir="$(service_dir "$1")"
    [ -f "${REPO_ROOT}/${dir}/Dockerfile" ]
}

# ENV_NAME(dev|prod)을 받아 배포에 필요한 경로/이름을 전역으로 세팅한다.
resolve_env() {
    ENV_NAME="${1:-}"
    case "$ENV_NAME" in
        dev|prod) ;;
        *) die "--env 는 dev 또는 prod 여야 한다 (받은 값: '${ENV_NAME}')" ;;
    esac

    COMPOSE_PROJECT="a302-${ENV_NAME}"
    DEPLOY_DIR="${DEPLOY_ROOT}/${ENV_NAME}"
    ENV_FILE="${DEPLOY_DIR}/.env"
    TAGS_FILE="${DEPLOY_DIR}/.tags"
    STATE_FILE="${DEPLOY_DIR}/.deploy-state"
    OVERRIDE="docker-compose.${ENV_NAME}.yml"
}

# .tags 가 없으면 전 서비스를 current 로 채워 만든다.
# compose 는 정의되지 않은 변수를 빈 문자열로 치환해 `image: a302/backend:` 같은
# 깨진 참조를 만들기 때문에, 파일이 항상 존재하도록 보장한다.
ensure_tags_file() {
    [ -f "$TAGS_FILE" ] && return 0
    log "태그 파일을 새로 만든다: ${TAGS_FILE}"
    : > "$TAGS_FILE"
    local svc
    for svc in $APP_SERVICES; do
        echo "$(service_tagvar "$svc")=current" >> "$TAGS_FILE"
    done
}

# .tags 안의 한 변수를 갱신한다 (없으면 추가).
set_tag() {
    local var="$1" val="$2"
    if grep -q "^${var}=" "$TAGS_FILE" 2>/dev/null; then
        sed -i "s|^${var}=.*|${var}=${val}|" "$TAGS_FILE"
    else
        echo "${var}=${val}" >> "$TAGS_FILE"
    fi
}

# 배포용 compose. /srv/a302/<env> 에서 실행한다.
# --env-file 을 두 번 준다. 뒤에 오는 .tags 가 .env 를 덮어쓴다.
compose_deploy() {
    ( cd "$DEPLOY_DIR" && \
      docker compose \
        --env-file .env --env-file .tags \
        -p "$COMPOSE_PROJECT" \
        -f docker-compose.yml -f "$OVERRIDE" "$@" )
}

# 빌드용 compose. 워크스페이스(06_Infra)에서 실행한다.
# 여기서만 build 컨텍스트(../01_Frontend 등)가 존재한다.
compose_build() {
    ( cd "$INFRA_DIR" && \
      docker compose \
        --env-file "$ENV_FILE" \
        -p "$COMPOSE_PROJECT" \
        -f docker-compose.yml -f "$OVERRIDE" "$@" )
}

# 환경별 공개 포트. nginx 설정과 반드시 같은 값이어야 한다.
frontend_port() { [ "$ENV_NAME" = prod ] && echo 3000 || echo 3010; }
backend_port()  { [ "$ENV_NAME" = prod ] && echo 8080 || echo 8081; }
