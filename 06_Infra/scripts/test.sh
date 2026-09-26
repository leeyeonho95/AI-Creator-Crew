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

# 팀 간 이름 계약을 먼저 본다.
#
# 변경된 서비스와 무관하게 **항상** 돈다. 이 고장은 한쪽만 바뀌어서 생기는데,
# 바뀐 쪽만 검사하면 정작 안 바뀐 쪽이 어긋난 것을 놓친다. 실제로 05_ML/config.py
# 사고는 05_ML 이 변경 대상일 때 났지만, compose 가 MINIO 이름을 바꿨을 때는
# 06_Infra 만 바뀌어서 백엔드 테스트가 돌지도 않았다.
#
# grep 만 쓰므로 1초도 안 걸린다. **require_docker 보다 앞이다** — 도커가 필요 없고,
# 이름이 어긋난 채로 컨테이너를 띄워봐야 시간만 버린다.
bash "${SCRIPT_DIR}/check-contracts.sh"

require_docker
cd "$REPO_ROOT"

if [ -z "${SERVICES// /}" ]; then
    log '테스트할 서비스가 없다'
    exit 0
fi

# 서비스 디렉터리의 .nvmrc 를 읽어 테스트용 node 이미지를 정한다.
#
# 버전을 이 스크립트에 적어두면 반드시 갈라진다.
# 실제로 01_Frontend 는 Node 24 를 요구하는데(engines, .nvmrc, Dockerfile)
# 여기만 node:20 을 써서 어긋나 있었고, Test 단계가 그 상태로 dev 에 나갔다.
node_image() {
    local dir="$1" ver='24'
    if [ -f "${REPO_ROOT}/${dir}/.nvmrc" ]; then
        ver="$(tr -dc '0-9.' < "${REPO_ROOT}/${dir}/.nvmrc" | cut -d. -f1)"
        [ -n "$ver" ] || ver='24'
    fi
    echo "node:${ver}-alpine"
}

# 패키지 캐시와 node_modules 를 도커 volume 으로 빌드 간에 공유한다.
#
# Jenkins 워크스페이스는 빌드마다 지워진다(cleanWs). node_modules 도 같이 사라진다.
#
# 중요한 건 네트워크가 아니라 I/O 다. node_modules 는 파일이 수만 개라
# 바인드 마운트에 직접 설치하면 그 자체가 병목이 된다. 같은 npm 캐시 상태로 재보면
#   바인드 마운트에 설치 → 253초
#   도커 볼륨에 설치     → 16초
# (Docker Desktop/Windows 기준. 리눅스 호스트는 격차가 더 작지만 방향은 같다.)
#
# 그래서 캐시 볼륨과 node_modules 볼륨을 둘 다 쓴다.
# 소스만 바인드 마운트로 넘기고, 쓰기가 많은 경로는 볼륨으로 뺀다.
NPM_CACHE_VOL='a302-npm-cache'
PIP_CACHE_VOL='a302-pip-cache'
# hardhat 은 solc 컴파일러를 HOME/.cache 아래 받는다 (0.8.24, 약 15MB).
# HOME 이 매번 새로 생기면 빌드마다 다시 받는다.
HOME_CACHE_VOL='a302-home-cache'
# Gradle 의존성은 수백 MB다. 워크스페이스가 매번 지워지므로 볼륨에 둔다.
GRADLE_CACHE_VOL='a302-gradle-cache'

# 볼륨은 root 소유로 만들어지는데 컨테이너는 실행 uid(jenkins)로 돌린다.
# 그냥 붙이면 npm 이 캐시에 못 쓰고 조용히 느려지기만 한다. 생성 시 한 번 넘겨준다.
ensure_cache_volume() {
    local vol="$1"
    docker volume inspect "$vol" >/dev/null 2>&1 && return 0
    log "캐시 볼륨 생성: ${vol}"
    docker volume create "$vol" >/dev/null
    docker run --rm -v "${vol}:/cache" alpine chown "$(id -u):$(id -g)" /cache
}

# 서비스마다 node_modules 볼륨을 따로 둔다.
# 한 볼륨을 공유하면 프론트와 리스너의 의존성이 섞인다.
node_modules_volume() { echo "a302-node-modules-$1"; }

# 컨테이너 안에서 돌릴 때는 호스트 절대경로를 넘겨야 한다.
# Jenkins 컨테이너에서 실행되더라도 /var/jenkins_home 이 동일 경로로
# 마운트돼 있어 호스트 도커 데몬이 같은 경로를 찾는다.
# 서비스 디렉터리가 아니라 저장소 전체를 마운트한다.
#
# 01_Frontend 만 넣으면 서비스 경계를 넘는 import 가 해석되지 않는다.
# merkle.crosscheck.test.ts 가 03_Chain 의 픽스처를 상대경로로 직접 가져온다
# (사본을 두면 원본이 바뀌어도 테스트가 통과해버리므로 의도적으로 그렇게 짰다).
#   import vectorJson from '../../../../03_Chain/listener/test/fixtures/merkle-vector.json'
# 작업 디렉터리만 서비스 쪽으로 옮기고 경로 구조는 저장소와 같게 둔다.
# run_in 의 5번째 인자는 "볼륨이름:컨테이너경로" 한 벌을 더 붙인다.
#
# verify 가 이걸 쓴다. verify 는 자기 node_modules 만으로는 못 돈다 —
# listener/src/merkle.js 를 상대경로로 가져오는데 그 파일이 ethers 를 require 한다.
# Node 는 merkle.js 위치에서 위로만 올라가며 찾으므로 verify/node_modules 는
# 쳐다보지도 않는다. 두 곳 다 깔려 있어야 한다.
run_in() {
    local image="$1" dir="$2" cmd="$3" nm_vol="${4:-}" extra_vol="${5:-}"
    local extra=()
    if [ -n "$nm_vol" ]; then
        ensure_cache_volume "$nm_vol"
        extra=(-v "${nm_vol}:/repo/${dir}/node_modules")
    fi
    if [ -n "$extra_vol" ]; then
        ensure_cache_volume "${extra_vol%%:*}"
        extra+=(-v "$extra_vol")
    fi
    docker run --rm \
        -v "${REPO_ROOT}:/repo" -w "/repo/${dir}" \
        -v "${NPM_CACHE_VOL}:/npm-cache" \
        -v "${PIP_CACHE_VOL}:/pip-cache" \
        -v "${HOME_CACHE_VOL}:/home/ci" \
        "${extra[@]}" \
        -u "$(id -u):$(id -g)" \
        -e HOME=/home/ci \
        -e npm_config_cache=/npm-cache \
        -e PIP_CACHE_DIR=/pip-cache \
        "$image" sh -euc "$cmd"
}

ensure_cache_volume "$NPM_CACHE_VOL"
ensure_cache_volume "$PIP_CACHE_VOL"
ensure_cache_volume "$HOME_CACHE_VOL"
ensure_cache_volume "$GRADLE_CACHE_VOL"

# MSA 업무 서비스·migration 이미지는 모두 02_Backend 에서 나온다. backend 테스트 한 번으로 모은다
normalized=''
for svc in $SERVICES; do
    case "$svc" in
        identity-service|artwork-service|evaluation-service|blockchain-service|studio-service|mentoring-service|db-migrator)
            svc=backend ;;
    esac
    case " ${normalized} " in *" ${svc} "*) ;; *) normalized="${normalized}${normalized:+ }${svc}" ;; esac
done
SERVICES="$normalized"

for svc in $SERVICES; do
    case "$svc" in
        backend)
            # Jenkins 컨테이너 안에서 gradlew 를 그대로 돌리면 안 된다.
            #
            # 테스트가 Testcontainers 로 postgres/redis 를 띄운다. Testcontainers 는
            # 컨테이너를 호스트 데몬에 만들고, 테스트 JVM 은 localhost:<랜덤포트> 로 붙는다.
            # JVM 이 다른 컨테이너 안에 있으면 그 localhost 는 호스트가 아니라 자기 자신이라
            # 연결이 안 된다.
            #
            # --network host 로 호스트 네트워크 네임스페이스에 넣으면
            # 평범한 호스트에서 돌리는 것과 똑같아진다. 우회 설정이 필요 없다.
            # docker.sock 도 넘겨야 Testcontainers 가 컨테이너를 만들 수 있다.
            # -x 가 아니라 -f 로 본다.
            # gradlew 가 100644 로 커밋돼 있으면 -x 가 거짓이 되어
            # 백엔드 테스트가 "없음"으로 조용히 건너뛰어진다. 실패보다 나쁘다.
            if [ -f 02_Backend/gradlew ]; then
                log '02_Backend — gradle test (eclipse-temurin:21-jdk-alpine, --network host)'
                docker run --rm --network host \
                    -v /var/run/docker.sock:/var/run/docker.sock \
                    -v "${REPO_ROOT}/02_Backend:/app" -w /app \
                    -v "${GRADLE_CACHE_VOL}:/home/ci/.gradle" \
                    -u "$(id -u):$(id -g)" \
                    --group-add "$(stat -c '%g' /var/run/docker.sock)" \
                    -e HOME=/home/ci \
                    -e GRADLE_USER_HOME=/home/ci/.gradle \
                    eclipse-temurin:21-jdk-alpine \
                    sh -euc 'sh ./gradlew --no-daemon --console=plain verifyServiceBoundaries test'
            else
                warn '02_Backend/gradlew 없음 — 건너뜀'
            fi
            ;;
        frontend)
            if [ -f 01_Frontend/package.json ] && grep -q '"test"' 01_Frontend/package.json; then
                log '01_Frontend — npm test'
                run_in "$(node_image 01_Frontend)" 01_Frontend \
                    'npm ci --no-audit --no-fund --prefer-offline && npm test' \
                    "$(node_modules_volume frontend)"
            else
                warn '01_Frontend 테스트 스크립트 없음 — 건너뜀'
            fi
            ;;
        ml)
            if [ -d 05_ML/tests ] && [ -f 05_ML/requirements.txt ]; then
                log '05_ML — pytest'
                run_in python:3.11-slim 05_ML \
                    'pip install -q -r requirements.txt pytest && python -m pytest -q'
            else
                warn '05_ML 테스트 없음 — 건너뜀'
            fi
            ;;
        chain-listener)
            if [ -f 03_Chain/listener/package.json ] && grep -q '"test"' 03_Chain/listener/package.json; then
                log '03_Chain/listener — npm test'
                run_in "$(node_image 03_Chain/listener)" 03_Chain/listener \
                    'npm ci --no-audit --no-fund --prefer-offline && npm test' \
                    "$(node_modules_volume chain-listener)"
            else
                warn '03_Chain/listener 테스트 없음 — 건너뜀'
            fi
            ;;
        contracts)
            # 03_Chain/contracts 는 배포하지 않는다. 온체인에 올라가는 코드라
            # 컨테이너로 돌 물건이 아니다. 테스트만 돌린다.
            #
            # 로컬 hardhat 네트워크(인메모리 EVM)에서 돌므로
            # 개인키도 가스비도 필요 없다. hardhat.config.js 가
            # DEPLOYER_PRIVATE_KEY 가 비어있어도 동작하도록 조건부로 넣는다.
            if [ -f 03_Chain/contracts/package.json ]; then
                log "03_Chain/contracts — hardhat test ($(node_image 03_Chain/contracts))"
                run_in "$(node_image 03_Chain/contracts)" 03_Chain/contracts \
                    'npm ci --no-audit --no-fund --prefer-offline && npx hardhat test' \
                    "$(node_modules_volume contracts)"
            else
                warn '03_Chain/contracts 없음 — 건너뜀'
            fi
            ;;
        verify)
            # 03_Chain/verify 는 봉인된 시즌을 재계산해 대조하는 CLI 다.
            # 배포물이 아니라 심사위원이 손으로 받아 돌리는 코드다.
            #
            # listener 에도 npm ci 를 해야 한다. verify 가 merkle 계산을
            # ../../listener/src/merkle 에서 그대로 가져오는데 그 파일이
            # ethers 를 require 하고, Node 는 그 파일 위치에서 위로만 올라가며
            # 찾으므로 verify/node_modules 에 깔린 ethers 를 못 본다.
            # 사람이 손으로 돌릴 때도 같은 순서라 README 에 적혀 있다.
            #
            # 체인을 읽지 않는다. npm test 는 전부 로컬 계산이라
            # RPC 도 개인키도 필요 없다 (verify.js 를 직접 부를 때만 체인을 읽는다).
            if [ -f 03_Chain/verify/package.json ] && grep -q '"test"' 03_Chain/verify/package.json; then
                log '03_Chain/verify — npm test'
                run_in "$(node_image 03_Chain/verify)" 03_Chain/verify \
                    'npm ci --no-audit --no-fund --prefer-offline \
                       && npm ci --no-audit --no-fund --prefer-offline --prefix ../listener \
                       && npm test' \
                    "$(node_modules_volume verify)" \
                    "$(node_modules_volume chain-listener):/repo/03_Chain/listener/node_modules"
            else
                warn '03_Chain/verify 테스트 없음 — 건너뜀'
            fi
            ;;
        *) warn "알 수 없는 서비스: ${svc}" ;;
    esac
done

log '테스트 단계 종료'
