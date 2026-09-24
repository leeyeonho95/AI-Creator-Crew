#!/usr/bin/env bash
# 배포 스크립트 공통 함수. 단독 실행하지 않고 source 한다.
#
# 서비스 이름 ↔ 소스 디렉터리 ↔ 이미지 태그 변수의 대응은 여기 한 곳에만 둔다.
# 여러 군데 흩어지면 서비스를 추가할 때 반드시 한 곳을 빠뜨린다.

set -euo pipefail

# Git Bash(MSYS)는 인자로 넘긴 유닉스 경로를 윈도우 경로로 바꿔버린다.
#   docker run -v vol:/cache ...  →  -v vol:C:/Program Files/Git/cache
# 서버(리눅스)에서는 이 변수가 아무 영향이 없고, 윈도우에서 로컬 검증할 때만 효과가 있다.
# 팀이 윈도우에서 개발하므로 여기서 한 번 꺼둔다.
export MSYS_NO_PATHCONV=1

# 이 파일 기준으로 06_Infra 와 저장소 루트를 찾는다. 호출 위치와 무관하게 동작한다.
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
INFRA_DIR="$(dirname "$SCRIPT_DIR")"
REPO_ROOT="$(dirname "$INFRA_DIR")"

# 서버 고정 경로. 워크스페이스는 빌드마다 지워지므로 .env 와 배포 산출물은 여기 둔다.
DEPLOY_ROOT="${DEPLOY_ROOT:-/srv/a302}"

# 배포 대상 애플리케이션 서비스 (이미지를 굽고 컨테이너로 띄운다)
#
# ml 이 2026-09-21 에 들어왔다. 「AI 서버는 별도 호스트」 결정은 **생성(SD)** 에 대한
# 것이었고, CLIP 태깅은 GPU 가 필요 없다 — 실측 RSS 412MB · CPU 추론 0.8초다.
# GPU 서버는 하루마다 idle-culler 로 죽는데, 업로드 태깅이 거기 묶여 있을 이유가 없다.
# 자세한 근거는 docs/태깅_EC2_전환_계획.md.
APP_SERVICES="frontend backend chain-listener ml test"

# MSA 스택(6단계)에서만 빌드·배포하는 업무 서비스와 migration 이미지. .env 의 STACK_MODE=msa 일 때
# resolve_env 가 APP_SERVICES 에 붙인다. 모두 02_Backend 에서 만든다(Dockerfile.service·Dockerfile.migrator).
MSA_BACKEND_SERVICES="identity-service artwork-service evaluation-service blockchain-service studio-service mentoring-service"
MSA_EXTRA_SERVICES="db-migrator"
# 서비스를 바꾸는 순서. 의존이 적은 것부터 — app(backend)은 조각을 받으므로 뒤에, gateway 는 맨 끝에 다시 올린다
MSA_DEPLOY_ORDER="db-migrator blockchain-service identity-service artwork-service evaluation-service studio-service mentoring-service backend frontend chain-listener ml test"

# dev 스택에만 올리는 서비스.
#
# test 는 API 를 실제로 호출해 DB 에 행을 남기는 도구다. 운영 스택에 두면
# 누구든 열어서 운영 데이터를 만들 수 있다. 이미지는 dev·prod 모두 구워지지만
# (빌드는 환경과 무관하다) 배포는 dev 에서만 한다.
DEV_ONLY_SERVICES="test"

# 배포하지 않고 테스트만 돌리는 대상.
#
# 03_Chain/contracts 는 컨테이너가 아니라 온체인에 배포되는 코드다.
# Dockerfile 을 만들면 안 된다. 대신 변경될 때마다 hardhat test 를 돌려
# "컨트랙트 변경은 반드시 테스트를 함께 작성한다"는 규칙을 CI 가 강제한다.
# 배포는 사람이 hardhat 으로 직접 한다 (가스비가 든다).
#
# 05_ML 은 2026-09-21 에 APP_SERVICES 로 옮겼다. 태깅은 이 서버에서 돈다.
# 생성(SD)·VLM 은 여전히 GPU 서버이고, 그쪽은 큐로 붙는다(gpu_queue).
# 03_Chain/verify 는 봉인된 시즌을 재계산해 대조하는 CLI 다. 배포물이 아니라
# 심사위원이 손으로 받아 돌리는 코드라 이미지를 굽지 않는다. 테스트만 돌린다.
CHECK_SERVICES="contracts verify"
# 앱보다 먼저 떠 있어야 하는 서비스. 배포 때 재시작하지 않는다.
BASE_SERVICES="postgres redis minio rabbitmq"

log()  { printf '\033[1;34m▶\033[0m %s\n' "$*"; }
warn() { printf '\033[1;33m!\033[0m %s\n' "$*" >&2; }
die()  { printf '\033[1;31m✖\033[0m %s\n' "$*" >&2; exit 1; }

# 도커 데몬에 붙을 수 있는지 먼저 확인한다.
#
# 이걸 안 하면 뒤쪽 `docker ...` 호출이 각자 실패하는데,
# 상당수가 2>/dev/null 로 에러를 삼키고 있어 "볼륨이 없다" 같은
# 엉뚱한 진단으로 이어진다. 실제로 그래서 한참 헤맸다.
require_docker() {
    docker info >/dev/null 2>&1 && return 0
    die "도커 데몬에 연결할 수 없다.
    · 로컬(Windows/Mac)이면 Docker Desktop 이 켜져 있는지 확인한다
    · 서버면  systemctl status docker
    · Jenkins 안이면 docker exec a302-jenkins docker ps 로 소켓 권한을 본다"
}

# 서비스 → 소스 디렉터리 (저장소 루트 기준 상대 경로)
service_dir() {
    case "$1" in
        frontend)       echo '01_Frontend' ;;
        backend)        echo '02_Backend' ;;
        ml)             echo '05_ML' ;;
        test)           echo '04_Test' ;;
        chain-listener) echo '03_Chain/listener' ;;
        identity-service|artwork-service|evaluation-service|blockchain-service|studio-service|mentoring-service|db-migrator)
                        echo '02_Backend' ;;
        contracts)      echo '03_Chain/contracts' ;;
        verify)         echo '03_Chain/verify' ;;
        *) die "알 수 없는 서비스: $1" ;;
    esac
}

# 서비스 → 자기 디렉터리 밖인데도 이 서비스를 다시 테스트해야 하는 경로.
#
# verify 는 계산 코드를 스스로 갖고 있지 않다. 머클은 listener, Elo 는 contracts
# 것을 상대경로로 그대로 가져다 쓴다 — 사본을 두면 원본이 바뀌어도 테스트가
# 통과해버리므로 의도적으로 그렇게 짰다.
#
#   verify/lib/recompute.js  →  ../../listener/src/merkle
#                               ../../contracts/elo/lib/elo
#   verify/test/recompute.test.js → ../../contracts/elo/fixtures/elo-golden.json
#
# 그래서 merkle.js 나 elo 규칙이 바뀌면 verify 가 깨질 수 있는데, 디렉터리만
# 보면 chain-listener 나 contracts 만 선택되고 verify 는 조용히 건너뛰어진다.
# 이미 봉인된 시즌은 되돌릴 수 없으므로 그 조용함이 제일 비싸다.
service_extra_paths() {
    case "$1" in
        verify) echo '03_Chain/listener/src/merkle.js 03_Chain/contracts/elo/' ;;
        *)      echo '' ;;
    esac
}

# 서비스 → docker-compose.yml 이 참조하는 태그 환경변수 이름
service_tagvar() {
    case "$1" in
        frontend)       echo 'FRONTEND_TAG' ;;
        backend)        echo 'BACKEND_TAG' ;;
        ml)             echo 'ML_TAG' ;;
        test)           echo 'TEST_TAG' ;;
        chain-listener) echo 'LISTENER_TAG' ;;
        identity-service)   echo 'IDENTITY_SERVICE_TAG' ;;
        artwork-service)    echo 'ARTWORK_SERVICE_TAG' ;;
        evaluation-service) echo 'EVALUATION_SERVICE_TAG' ;;
        blockchain-service) echo 'BLOCKCHAIN_SERVICE_TAG' ;;
        studio-service)     echo 'STUDIO_SERVICE_TAG' ;;
        mentoring-service)  echo 'MENTORING_SERVICE_TAG' ;;
        db-migrator)        echo 'MIGRATOR_TAG' ;;
        *) die "알 수 없는 서비스: $1" ;;
    esac
}

# 소스 디렉터리와 Dockerfile 이 실제로 있는지. 아직 구현되지 않은 서비스를 걸러낸다.
service_exists() {
    local dir; dir="$(service_dir "$1")"
    [ -f "${REPO_ROOT}/${dir}/Dockerfile" ]
}

# 검사 전용 대상은 Dockerfile 로 판정하지 않는다.
#
# contracts 는 Dockerfile 이 있으면 안 되는 쪽이고(온체인 코드),
# ml 은 Dockerfile 이 있는데도 배포하지 않는 쪽이다. 판정 기준이 같을 수 없다.
# 각 언어의 의존성 선언 파일을 본다.
check_service_exists() {
    local dir; dir="$(service_dir "$1")"
    [ -f "${REPO_ROOT}/${dir}/package.json" ] || [ -f "${REPO_ROOT}/${dir}/requirements.txt" ]
}

# 이 환경에 배포해도 되는 서비스인가.
#
# service_exists() 와 분리해 둔다. 그쪽은 "구현됐는가"를 보고 이쪽은
# "여기 올려도 되는가"를 본다. 하나로 합치면 prod 빌드에서 "Dockerfile 없음"
# 이라는 틀린 메시지가 나와 한참 헤매게 된다.
#
# ENV_NAME 이 아직 정해지지 않았으면(changed-services.sh) 통과시킨다.
# 실제 차단은 build.sh·deploy.sh 가 resolve_env 이후에 한다.
deployable_here() {
    case " ${DEV_ONLY_SERVICES} " in
        *" $1 "*) [ "${ENV_NAME:-dev}" != prod ] ;;
        *) return 0 ;;
    esac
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
    # 마지막 배포가 본 .env 의 해시. 값이 바뀌었는지 판단하는 데 쓴다.
    ENV_HASH_FILE="${DEPLOY_DIR}/.env-hash"
    OVERRIDE="docker-compose.${ENV_NAME}.yml"

    # 모놀리스(backend 하나)인지 MSA 스택(gateway·업무 서비스 6개·migration 단계)인지. 기본은 지금까지의 모놀리스다.
    # msa 로 바꾸기 전에 README.md 「MSA 전환」 절차(Blockchain 표 이관·계정 비밀번호)를 먼저 끝낸다.
    STACK_MODE=''
    if [ -f "$ENV_FILE" ]; then
        STACK_MODE="$(sed -n 's/^STACK_MODE=//p' "$ENV_FILE" | head -1)"
    fi
    STACK_MODE="${STACK_MODE:-monolith}"
    case "$STACK_MODE" in
        monolith)
            MSA_FILES=''
            ;;
        msa)
            MSA_FILES="-f docker-compose.msa.yml -f docker-compose.msa.${ENV_NAME}.yml"
            APP_SERVICES="${APP_SERVICES} ${MSA_BACKEND_SERVICES} ${MSA_EXTRA_SERVICES}"
            BASE_SERVICES="${BASE_SERVICES} blockchain-postgres"
            ;;
        *) die "${ENV_FILE}: STACK_MODE 는 monolith 또는 msa 여야 한다 (받은 값: '${STACK_MODE}')" ;;
    esac
}

# compose 가 쓰는 서비스 이름. db-migrator 이미지는 migration 작업(app-migrator)이 만든다
compose_service() {
    case "$1" in
        db-migrator) echo 'app-migrator' ;;
        *)           echo "$1" ;;
    esac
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
        -f docker-compose.yml -f "$OVERRIDE" ${MSA_FILES:-} "$@" )
}

# STACK_MODE 와 상관없이 MSA 오버레이까지 붙인 compose. 첫 전환(msa-cutover.sh)을 취소·복원할 때 쓴다 —
# 그때는 .env 를 monolith 로 되돌린 뒤라 compose_deploy 로는 gateway·업무 서비스·blockchain-postgres 를 찾지 못한다.
compose_all() {
    ( cd "$DEPLOY_DIR" && \
      docker compose \
        --env-file .env --env-file .tags \
        -p "$COMPOSE_PROJECT" \
        -f docker-compose.yml -f "$OVERRIDE" \
        -f docker-compose.msa.yml -f "docker-compose.msa.${ENV_NAME}.yml" "$@" )
}

# compose 정의·DB 초기화 스크립트·(msa 면) Gateway 설정과 DB 스크립트를 /srv/a302/<env> 로 복사한다.
# 배포는 항상 거기서 실행한다. 워크스페이스에서 실행하면 다음 빌드에서 디렉터리가 지워졌을 때 스택을 손댈 수 없다.
sync_deploy_files() {
    log "compose 정의 동기화 → ${DEPLOY_DIR}"
    rsync -a --delete \
        "${INFRA_DIR}/postgres/init/" "${DEPLOY_DIR}/postgres/init/"
    cp "${INFRA_DIR}/docker-compose.yml" "${DEPLOY_DIR}/docker-compose.yml"
    cp "${INFRA_DIR}/${OVERRIDE}"        "${DEPLOY_DIR}/${OVERRIDE}"
    if [ "$STACK_MODE" = msa ]; then
        # MSA 오버레이, Gateway 경로(정본 02_Backend/infra/nginx), DB 계정·Blockchain 이관 스크립트(정본 02_Backend/scripts)
        cp "${INFRA_DIR}/docker-compose.msa.yml"             "${DEPLOY_DIR}/docker-compose.msa.yml"
        cp "${INFRA_DIR}/docker-compose.msa.${ENV_NAME}.yml" "${DEPLOY_DIR}/docker-compose.msa.${ENV_NAME}.yml"
        mkdir -p "${DEPLOY_DIR}/gateway" "${DEPLOY_DIR}/db-scripts"
        cp "${REPO_ROOT}/02_Backend/infra/nginx/msa.conf"          "${DEPLOY_DIR}/gateway/msa.conf"
        cp "${REPO_ROOT}/02_Backend/infra/nginx/proxy-common.inc"  "${DEPLOY_DIR}/gateway/proxy-common.inc"
        rsync -a --delete \
            --include='*-db-account.psql' --include='blockchain-export.psql' --include='blockchain-import.psql' \
            --include='blockchain-cutover-summary.sql' --exclude='*' \
            "${REPO_ROOT}/02_Backend/scripts/" "${DEPLOY_DIR}/db-scripts/"
    fi
}

# MSA 첫 전환이 끝났는지(deploy.sh --cutover 뒤 --commit). 없으면 이 환경은 아직 모놀리스에서 넘어오는 중이다
MSA_ACTIVE_MARK='.msa-active'
msa_active() { [ -f "${DEPLOY_DIR}/${MSA_ACTIVE_MARK}" ]; }
# 첫 전환 작업 폴더(msa-cutover.sh). 백업 경로·전환 전 태그·이관 CSV·대조 결과가 들어 있다
cutover_dir() { echo "${DEPLOY_DIR}/cutover"; }

# 이 프로젝트에서 지금 돌고 있는 컨테이너가 있는 compose 서비스인가
service_running() {
    [ -n "$(docker ps -q --filter "label=com.docker.compose.project=${COMPOSE_PROJECT}" \
        --filter "label=com.docker.compose.service=$1" --filter status=running)" ]
}

# 빌드용 compose. 워크스페이스(06_Infra)에서 실행한다.
# 여기서만 build 컨텍스트(../01_Frontend 등)가 존재한다.
compose_build() {
    ( cd "$INFRA_DIR" && \
      docker compose \
        --env-file "$ENV_FILE" \
        -p "$COMPOSE_PROJECT" \
        -f docker-compose.yml -f "$OVERRIDE" ${MSA_FILES:-} --profile migrate "$@" )
}

# .env 에서 키 하나의 값을 꺼낸다.
# source 를 쓰지 않는다 — 값에 든 백틱이나 $() 를 실행해버린다.
env_value() {
    sed -n "s/^$1=//p" "$ENV_FILE" | head -1
}

# .env 가 컨테이너가 요구하는 조건을 만족하는지 본다.
#
# 이걸 안 하면 컨테이너가 조용히 재시작 루프에 빠진다.
# compose 는 값이 비어있어도 불평하지 않고, docker ps 에는
# Restarting 이라고만 나와서 원인을 찾는 데 한참 걸린다.
#
# 실제로 MinIO 가 이 조건 때문에 반나절 동안 재시작했다.
#   FATAL Unable to validate credentials inherited from the shell environment
validate_env() {
    local errors=0 v key

    # 비어 있으면 안 되는 것들
    # MINIO_BUCKET 이 비면 compose 가 빈 문자열로 치환하고 minio-init 이
    # "local/" 을 만들려다 실패한다. MINIO_PUBLIC_ENDPOINT 는 아래에서 형식까지 본다.
    for key in POSTGRES_USER POSTGRES_PASSWORD POSTGRES_DB MINIO_USER MINIO_PASSWORD                MINIO_BUCKET MINIO_PUBLIC_ENDPOINT REDIS_PASSWORD JWT_SECRET_BASE64 PUBLIC_BASE_URL                RABBITMQ_USER RABBITMQ_PASSWORD RABBITMQ_ERLANG_COOKIE                GPU_WORKER_USER GPU_WORKER_PASSWORD; do
        if [ -z "$(env_value "$key")" ]; then
            warn "${ENV_FILE}: ${key} 가 비어 있다"
            errors=$((errors + 1))
        fi
    done

    # MinIO 는 길이 제약이 하드코딩돼 있다. 못 맞추면 기동 자체가 안 된다.
    v="$(env_value MINIO_USER)"
    if [ -n "$v" ] && [ "${#v}" -lt 3 ]; then
        warn "${ENV_FILE}: MINIO_USER 는 3자 이상이어야 한다 (현재 ${#v}자)"
        errors=$((errors + 1))
    fi
    v="$(env_value MINIO_PASSWORD)"
    if [ -n "$v" ] && [ "${#v}" -lt 8 ]; then
        warn "${ENV_FILE}: MINIO_PASSWORD 는 8자 이상이어야 한다 (현재 ${#v}자)"
        errors=$((errors + 1))
    fi

    # HS256 서명 키. 백엔드가 Base64 로 디코딩한 뒤 32바이트 이상인지 본다.
    # 32바이트를 Base64 로 담으려면 44자가 필요하다. hex 를 그냥 넣으면 여기서 걸린다.
    #   openssl rand -base64 48
    v="$(env_value JWT_SECRET_BASE64)"
    if [ -n "$v" ] && [ "${#v}" -lt 44 ]; then
        warn "${ENV_FILE}: JWT_SECRET_BASE64 는 Base64 44자 이상이어야 한다 (현재 ${#v}자). openssl rand -base64 48"
        errors=$((errors + 1))
    fi

    # 얼랭 쿠키가 짧으면 노드 간 인증이 약해진다. rabbitmq-init 이 같은 값으로 붙는다.
    v="$(env_value RABBITMQ_ERLANG_COOKIE)"
    if [ -n "$v" ] && [ "${#v}" -lt 20 ]; then
        warn "${ENV_FILE}: RABBITMQ_ERLANG_COOKIE 는 20자 이상이어야 한다 (현재 ${#v}자)"
        errors=$((errors + 1))
    fi

    # GPU 워커 계정을 관리자와 같은 값으로 두면 최소권한이 의미가 없어진다.
    if [ -n "$(env_value GPU_WORKER_USER)" ]        && [ "$(env_value GPU_WORKER_USER)" = "$(env_value RABBITMQ_USER)" ]; then
        warn "${ENV_FILE}: GPU_WORKER_USER 가 RABBITMQ_USER 와 같다 — 워커가 관리자 권한을 갖는다"
        errors=$((errors + 1))
    fi

    # presigned URL 은 브라우저가 직접 친다. 컨테이너 이름이나 루프백을 넣으면
    # 이미지가 전부 깨지는데, 백엔드도 MinIO 도 에러를 내지 않아
    # "이미지만 안 보인다"로 끝나서 원인을 찾기가 매우 어렵다.
    v="$(env_value MINIO_PUBLIC_ENDPOINT)"
    case "$v" in
        ''|http://*|https://*) ;;
        *)  warn "${ENV_FILE}: MINIO_PUBLIC_ENDPOINT 는 http(s):// 로 시작해야 한다 (현재 '${v}')"
            errors=$((errors + 1)) ;;
    esac
    case "$v" in
        *//minio*|*localhost*|*127.0.0.1*)
            warn "${ENV_FILE}: MINIO_PUBLIC_ENDPOINT 가 '${v}' 다 — 브라우저가 닿는 주소여야 한다"
            errors=$((errors + 1)) ;;
    esac
    case "$v" in
        */) warn "${ENV_FILE}: MINIO_PUBLIC_ENDPOINT 끝의 / 를 빼야 한다 (현재 '${v}')"
            errors=$((errors + 1)) ;;
    esac

    # 끝에 슬래시가 있으면 compose 가 "//" 나 "//login" 을 만든다.
    v="$(env_value PUBLIC_BASE_URL)"
    case "$v" in
        */) warn "${ENV_FILE}: PUBLIC_BASE_URL 끝의 / 를 빼야 한다 (현재 '${v}')"
            errors=$((errors + 1)) ;;
    esac

    # OAuth 자격증명. 배포를 막지는 않는다 — 제공자를 하나만 쓰는 구성도 정상이다.
    # 다만 셋 다 비면 로그인이 아예 불가능하고, 그 상태로도 컨테이너는 healthy 하며
    # 다른 API 도 멀쩡해서 "왜 로그인만 안 되지"로 한참 헤매게 된다.
    # 그 경우는 반드시 눈에 띄게 알린다.
    if [ -z "$(env_value SSAFY_CLIENT_ID)$(env_value GOOGLE_CLIENT_ID)$(env_value KAKAO_CLIENT_ID)" ]; then
        warn "${ENV_FILE}: OAuth CLIENT_ID 가 셋 다 비어 있다 — 로그인이 동작하지 않는다"
        warn "    GET /api/auth/<제공자>/login 이 500 으로 끝난다 (requireConfigured)"
    fi

    # chain-listener 가 요구하는 값들.
    #
    # 2026-09-16 에 이것 때문에 리스너를 배포에서 뺐다. ADMIN_PRIVATE_KEY 가
    # 0xchange-me 였고, 리스너는 형식이 틀리면 **기동 중에** 죽는다
    # (03_Chain/listener/src/config.js 의 privateKey()).
    # 그러면 Verify 가 실패하고 **이 서비스 하나 때문에 전체가 롤백**된다.
    # 실제로 그랬고, 되돌릴 이미지가 없어 죽은 컨테이너가 남아 이후 배포까지 막혔다.
    #
    # 여기서 막으면 컨테이너가 뜨기 전에 끝난다. 롤백도 없다.
    v="$(env_value ADMIN_PRIVATE_KEY)"
    case "$v" in
        ''|0x[0-9a-fA-F]*)
            if [ -n "$v" ] && [ "${#v}" -ne 66 ]; then
                warn "${ENV_FILE}: ADMIN_PRIVATE_KEY 는 0x + 64자리 hex 여야 한다 (현재 ${#v}자)"
                errors=$((errors + 1))
            fi ;;
        *)  warn "${ENV_FILE}: ADMIN_PRIVATE_KEY 가 0x 로 시작하지 않는다"
            errors=$((errors + 1)) ;;
    esac

    # WSS 와 HTTP 는 호스트가 다르다. 헷갈리기 쉽고, 틀리면 이벤트를 아예 못 받는다.
    #   wss://rpc.ssafy-blockchain.com  → 201 만 돌려주고 업그레이드하지 않는다
    #   wss://ws.ssafy-blockchain.com   → 정상
    # 리스너는 뜨고 헬스체크도 통과해서, 이벤트가 안 오는 것으로만 드러난다.
    v="$(env_value CHAIN_RPC_WS)"
    case "$v" in
        ''|wss://ws.*|ws://*) ;;
        wss://rpc.*)
            warn "${ENV_FILE}: CHAIN_RPC_WS 호스트가 rpc. 다 — ws. 여야 한다 (현재 '${v}')"
            errors=$((errors + 1)) ;;
        *)  warn "${ENV_FILE}: CHAIN_RPC_WS 는 wss:// 로 시작해야 한다 (현재 '${v}')"
            errors=$((errors + 1)) ;;
    esac

    # 예시 값이 남아있으면 경고만 한다.
    # 아직 구현되지 않은 서비스의 키는 그대로 둘 수 있어야 한다.
    # MSA 스택에서만 필요한 값. 서비스별 DB 계정 비밀번호·내부 API 키·Blockchain 전용 DB
    if [ "${STACK_MODE:-monolith}" = msa ]; then
        for key in AICC_SERVICE_INTERNAL_KEY IDENTITY_DB_PASSWORD ARTWORK_DB_PASSWORD EVALUATION_DB_PASSWORD                    STUDIO_DB_PASSWORD MENTORING_DB_PASSWORD APP_RUNTIME_DB_PASSWORD                    BLOCKCHAIN_DB_OWNER_USERNAME BLOCKCHAIN_DB_OWNER_PASSWORD BLOCKCHAIN_RUNTIME_DB_PASSWORD                    CHAIN_ID CONTRACT_TOKEN_ADDRESS CONTRACT_ESCROW_ADDRESS INTERNAL_KEY; do
            if [ -z "$(env_value "$key")" ]; then
                warn "${ENV_FILE}: ${key} 가 비어 있다 (STACK_MODE=msa)"
                errors=$((errors + 1))
            fi
        done
        v="$(env_value AICC_SERVICE_INTERNAL_KEY)"
        if [ -n "$v" ] && [ "${#v}" -lt 32 ]; then
            warn "${ENV_FILE}: AICC_SERVICE_INTERNAL_KEY 는 32자 이상이어야 한다 (현재 ${#v}자). openssl rand -hex 32"
            errors=$((errors + 1))
        fi
        # 런타임 계정은 schema 소유자와 달라야 한다 — 같으면 제한 계정을 둔 의미가 없다
        for key in IDENTITY_DB_PASSWORD ARTWORK_DB_PASSWORD EVALUATION_DB_PASSWORD STUDIO_DB_PASSWORD                    MENTORING_DB_PASSWORD APP_RUNTIME_DB_PASSWORD; do
            if [ -n "$(env_value "$key")" ] && [ "$(env_value "$key")" = "$(env_value POSTGRES_PASSWORD)" ]; then
                warn "${ENV_FILE}: ${key} 가 POSTGRES_PASSWORD 와 같다 — 런타임 계정 비밀번호는 따로 만든다"
                errors=$((errors + 1))
            fi
        done
    fi

    if grep -q 'change-me' "$ENV_FILE" 2>/dev/null; then
        warn "${ENV_FILE}: 아직 change-me 가 남아있는 키가 있다"
        grep -n 'change-me' "$ENV_FILE" | cut -d: -f1,2 | sed 's/=.*/=.../' | sed 's/^/    /' >&2
    fi

    [ "$errors" -eq 0 ] || die "${ENV_FILE} 을 고치고 다시 실행할 것 (문제 ${errors}건)"
}

# 이번 배포에서 교체되지 않는데 이미 떠 있는 앱 서비스를 찾는다.
#
# deploy.sh 는 변경된 서비스만 up 한다. 그런데 .env 가 바뀌면 교체 대상이
# 아닌 컨테이너도 옛 환경변수를 그대로 들고 계속 돈다.
# health-check.sh 는 배포 여부와 무관하게 전부 검사하므로,
# 낡은 컨테이너 하나 때문에 Verify 가 실패하고 전체가 롤백된다.
#
# 실제로 backend 가 이 상황이었다. .env 에 JWT_SECRET_BASE64 를 넣었는데
# 그 빌드에서 backend 가 교체 대상이 아니어서 옛 컨테이너가 남았고,
# "JWT_SECRET_BASE64 is required in prod" 가 반복됐다.
running_app_services() {
    local svc out=''
    for svc in $APP_SERVICES; do
        [ -n "$(compose_deploy ps -q "$svc" 2>/dev/null || true)" ] || continue
        out="${out}${out:+ }${svc}"
    done
    echo "$out"
}

# 환경별 공개 포트. nginx 설정과 반드시 같은 값이어야 한다.
frontend_port() { [ "$ENV_NAME" = prod ] && echo 3000 || echo 3010; }
# test 는 dev 전용이라 환경 분기가 없다 (DEV_ONLY_SERVICES).
test_port()     { echo 3020; }
backend_port()  { [ "$ENV_NAME" = prod ] && echo 8080 || echo 8081; }
