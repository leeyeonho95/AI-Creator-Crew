# Jenkins LTS + 호스트 도커 소켓을 쓰기 위한 최소 도구.
#
# DooD(Docker-outside-of-Docker) 방식이다. dind가 아니다.
# 컨테이너 안에 도커 데몬을 띄우지 않고 호스트 데몬을 CLI로 조종한다.
# 그래서 필요한 것은 도커 "데몬"이 아니라 도커 "CLI + compose 플러그인"뿐이다.
FROM jenkins/jenkins:2.479.3-lts-jdk21

USER root

# 호스트 docker 그룹 GID. compose가 build arg로 넘긴다.
ARG DOCKER_GID

RUN set -eux; \
    apt-get update; \
    apt-get install -y --no-install-recommends \
        ca-certificates curl gnupg git jq rsync netcat-openbsd; \
    install -m 0755 -d /etc/apt/keyrings; \
    curl -fsSL https://download.docker.com/linux/debian/gpg \
        | gpg --dearmor -o /etc/apt/keyrings/docker.gpg; \
    chmod a+r /etc/apt/keyrings/docker.gpg; \
    echo "deb [arch=$(dpkg --print-architecture) signed-by=/etc/apt/keyrings/docker.gpg] \
          https://download.docker.com/linux/debian $(. /etc/os-release && echo "$VERSION_CODENAME") stable" \
        > /etc/apt/sources.list.d/docker.list; \
    apt-get update; \
    # 데몬(docker-ce)은 설치하지 않는다. CLI와 플러그인만.
    apt-get install -y --no-install-recommends docker-ce-cli docker-compose-plugin docker-buildx-plugin; \
    rm -rf /var/lib/apt/lists/*

# jenkins 사용자를 호스트 docker 그룹에 넣는다.
# GID가 이미 다른 이름으로 쓰이고 있으면 그 그룹에 그냥 합류시킨다.
# (여기서 실패하면 컨테이너는 뜨지만 모든 docker 명령이 permission denied 로 죽는다)
RUN set -eux; \
    if [ -z "${DOCKER_GID}" ]; then \
        echo "DOCKER_GID build-arg is required"; exit 1; \
    fi; \
    if getent group "${DOCKER_GID}" >/dev/null; then \
        existing="$(getent group "${DOCKER_GID}" | cut -d: -f1)"; \
        echo "GID ${DOCKER_GID} already owned by group '${existing}' — reusing"; \
    else \
        groupadd -g "${DOCKER_GID}" docker-host; \
        existing=docker-host; \
    fi; \
    usermod -aG "${existing}" jenkins

USER jenkins

# 플러그인을 이미지에 굽는다. UI에서 설치하면 컨테이너 재생성 시 재현이 안 된다.
COPY --chown=jenkins:jenkins plugins.txt /usr/share/jenkins/ref/plugins.txt
RUN jenkins-plugin-cli --plugin-file /usr/share/jenkins/ref/plugins.txt --latest false
