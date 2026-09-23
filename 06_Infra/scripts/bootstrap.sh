#!/usr/bin/env bash
# 서버 최초 1회 세팅. 호스트에서 직접 실행한다 (Jenkins 안에서 돌리지 않는다).
#
#   sudo bash 06_Infra/scripts/bootstrap.sh
#
# 하는 일
#   1. /srv/a302/{dev,prod} 와 .env 뼈대 생성
#   2. /var/jenkins_home 생성 + 소유권 설정 (동일 경로 마운트용)
#   3. JCasC 설정 배치
#   4. DOCKER_GID 확인
#
# 하지 않는 일 — 일부러 뺐다
#   · ufw 조작        : 잘못 만지면 SSH가 끊기고 복구 수단이 없다
#   · nginx 설정 반영 : 아래에 출력되는 명령을 눈으로 확인하고 직접 실행할 것
#   · Jenkins 기동    : DOCKER_GID 를 확인한 뒤 사람이 올린다

set -euo pipefail
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
INFRA_DIR="$(dirname "$SCRIPT_DIR")"

DEPLOY_ROOT="${DEPLOY_ROOT:-/srv/a302}"
JENKINS_HOME='/var/jenkins_home'
JENKINS_UID=1000   # jenkins/jenkins 공식 이미지의 jenkins 사용자

log()  { printf '\033[1;34m▶\033[0m %s\n' "$*"; }
warn() { printf '\033[1;33m!\033[0m %s\n' "$*" >&2; }
die()  { printf '\033[1;31m✖\033[0m %s\n' "$*" >&2; exit 1; }

[ "$(id -u)" -eq 0 ] || die 'root 권한이 필요하다. sudo 로 실행할 것'
command -v docker >/dev/null || die 'docker 가 설치돼 있지 않다'
docker compose version >/dev/null 2>&1 || die 'docker compose 플러그인이 없다'

# ---------------------------------------------------------------- 1. 배포 디렉터리
for env_name in dev prod; do
    dir="${DEPLOY_ROOT}/${env_name}"
    log "배포 디렉터리 준비: ${dir}"
    mkdir -p "${dir}/postgres/init"

    if [ ! -f "${dir}/.env" ]; then
        cp "${INFRA_DIR}/.env.example" "${dir}/.env"
        chmod 600 "${dir}/.env"
        warn "${dir}/.env 를 예시에서 만들었다. 실제 값으로 반드시 채울 것"
    else
        log "${dir}/.env 이미 있음 — 건드리지 않는다"
    fi

    # 태그 파일 초기값
    if [ ! -f "${dir}/.tags" ]; then
        printf 'FRONTEND_TAG=current\nBACKEND_TAG=current\nML_TAG=current\nLISTENER_TAG=current\n' \
            > "${dir}/.tags"
    fi
done

# Jenkins 컨테이너의 jenkins 사용자가 읽고 쓸 수 있어야 한다.
chown -R "${JENKINS_UID}:${JENKINS_UID}" "$DEPLOY_ROOT"
chmod 750 "$DEPLOY_ROOT"

# ---------------------------------------------------------------- 2. jenkins_home
# 익명 볼륨이 아니라 호스트 바인드로 둔다. 그래야 컨테이너 안 워크스페이스 경로가
# 호스트 도커 데몬에게도 같은 경로로 보인다. DooD 빌드의 전제 조건이다.
log "jenkins_home 준비: ${JENKINS_HOME}"
mkdir -p "${JENKINS_HOME}/casc"
cp "${INFRA_DIR}/jenkins/casc/jenkins.yaml" "${JENKINS_HOME}/casc/jenkins.yaml"
chown -R "${JENKINS_UID}:${JENKINS_UID}" "$JENKINS_HOME"

# ---------------------------------------------------------------- 3. DOCKER_GID
DOCKER_GID="$(getent group docker | cut -d: -f3 || true)"
[ -n "$DOCKER_GID" ] || die 'docker 그룹을 찾을 수 없다'
log "호스트 docker 그룹 GID = ${DOCKER_GID}"

INFRA_ENV="${INFRA_DIR}/.env"
if grep -q '^DOCKER_GID=' "$INFRA_ENV" 2>/dev/null; then
    sed -i "s/^DOCKER_GID=.*/DOCKER_GID=${DOCKER_GID}/" "$INFRA_ENV"
else
    echo "DOCKER_GID=${DOCKER_GID}" >> "$INFRA_ENV"
fi
log "${INFRA_ENV} 에 DOCKER_GID 를 기록했다"

# ---------------------------------------------------------------- 안내
cat <<EOF

────────────────────────────────────────────────────────────────
준비 완료. 남은 것은 사람이 확인하고 실행한다.

1) 시크릿 채우기 — 예시 값 그대로 두면 배포가 실패한다
     sudo -e ${DEPLOY_ROOT}/dev/.env
     sudo -e ${DEPLOY_ROOT}/prod/.env

2) Jenkins 기동 (06_Infra 에서)
     docker compose -f docker-compose.infra.yml -p a302-infra up -d --build
     docker exec a302-jenkins cat /var/jenkins_home/secrets/initialAdminPassword

3) nginx 설정 — 내용을 먼저 눈으로 확인할 것
     sudo cp ${INFRA_DIR}/nginx/conf.d/app.conf /etc/nginx/conf.d/app.conf
     sudo nginx -t && sudo systemctl reload nginx

4) 데이터 계층 먼저 올려서 .env 가 맞는지 확인
     bash ${INFRA_DIR}/scripts/deploy.sh --env dev  --base
     bash ${INFRA_DIR}/scripts/deploy.sh --env prod --base

5) Jenkins Job / GitLab 웹훅 설정
     jenkins/README.md 참고

방화벽은 건드리지 않았다. 22/80/443 외에 열 포트는 없다.
────────────────────────────────────────────────────────────────
EOF
