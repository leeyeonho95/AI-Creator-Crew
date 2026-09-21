#!/usr/bin/env bash
# 팀 간 "이름 계약"이 어긋나지 않았는지 본다.
#
#   check-contracts.sh
#
# 한 팀이 설정 이름을 바꾸거나 추가했는데 다른 팀이 못 따라간 경우를 잡는다.
# 이 종류는 **컴파일도 되고 테스트도 통과하고 컨테이너도 healthy 하다.**
# 기능을 실제로 써봐야 드러나서 배포 뒤에 발견된다.
#
# 실제로 세 번 겪었다.
#   2026-09-17  compose 가 MINIO_USER 를 주는데 백엔드는 MINIO_ACCESS_KEY 를 읽었다
#               → 기동 성공, 업로드만 실패
#   2026-09-17  compose 가 OAuth CLIENT_ID 를 아예 안 줬다
#               → 기동 성공, 로그인만 500
#   2026-09-20  머지가 05_ML/config.py 를 옛 버전으로 덮어 TAG_ENGINE·VLM_MODEL 이 사라졌다
#               → /analyze 가 AttributeError, 테스트 10건 실패
#
# 셋 다 이 검사로 배포 전에 잡혔을 것이다.
#
# 파이썬·도커가 필요 없다. grep 과 comm 만 쓴다 — Jenkins 컨테이너에서 바로 돈다.

set -euo pipefail
source "$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)/lib.sh"

cd "$REPO_ROOT"
failed=0

# compose·yml 의 주석을 걷어낸다.
#
# 주석 안에도 ${VAR} 가 자주 등장한다 — 왜 그 이름을 쓰는지 설명하는 자리라서다.
# 걷어내지 않으면 "compose 가 DB_HOST 를 요구한다"는 오탐이 난다 (실제로 났다).
strip_comments() { sed 's/#.*//' "$@"; }

# 기본값이 없는 ${VAR} 만 고른다. ${VAR:-x} 와 ${VAR:x} 는 없어도 도니까 제외한다.
required_vars() {
    strip_comments "$@" | grep -hoE '\$\{[A-Z][A-Z0-9_]*\}' | tr -d '${}' | sort -u
}

# 결과를 **파이프가 아니라 인자로** 받는다.
#
# `comm ... | report` 로 쓰면 report 가 서브셸에서 돌아 failed=1 이 바깥에 남지 않는다.
# 경고는 찍히는데 종료코드가 0 이라 빌드를 못 멈춘다. 처음에 그렇게 짰다가
# 사고 재현 시험에서 "탐지했는데 종료코드 0" 으로 드러났다.
report() {
    local title="$1" hint="$2" missing="$3"
    if [ -z "$missing" ]; then
        log "${title} — 이상 없음"
        return
    fi
    warn "${title} — 맞지 않는 이름이 있다"
    printf '%s\n' "$missing" | sed 's/^/      /' >&2
    warn "    ${hint}"
    failed=1
}

# ── ① 05_ML — 코드가 참조하는 config 상수가 실제로 정의돼 있나
#
# config.py 만 옛 버전으로 덮이면 vlm.py·router.py 는 그대로 남아
# 런타임에 AttributeError 가 난다. import 로는 안 잡힌다 — 모듈 속성 접근은
# 그 줄이 실행될 때 평가되기 때문이다.
if [ -f 05_ML/config.py ]; then
    ml_missing="$(comm -23 \
        <(grep -rhoE '\bconfig\.[A-Z][A-Z0-9_]*' 05_ML --include=*.py \
            | sed 's/^config\.//' | sort -u) \
        <(grep -hoE '^[A-Z][A-Z0-9_]*[[:space:]]*=' 05_ML/config.py \
            | tr -d ' =' | sort -u))"
    report '① 05_ML config 상수' \
        '05_ML/config.py 에 정의를 추가한다. git log -S <이름> 으로 원본을 찾을 수 있다' \
        "$ml_missing"
fi

# ── ② 백엔드가 기본값 없이 요구하는 환경변수를 compose 가 주는가
#
# application-local.yml 은 보지 않는다. 배포 스택은 prod 프로파일로 뜬다.
# 기본값이 있는 것도 보지 않는다 — 없어도 기동한다.
#
# ⚠️ 기본값이 있다고 안전한 것은 아니다. MinIO 사고가 그랬다.
#    ArtworkStorageConfiguration 이 localhost:9000 을 기본값으로 갖고 있어
#    기동은 성공하고 업로드만 실패했다. 그건 이 검사로 못 잡는다.
BE_MAIN='02_Backend/app/src/main/resources/application.yml'
BE_PROD='02_Backend/app/src/main/resources/application-prod.yml'
if [ -f "$BE_MAIN" ] && [ -f "$BE_PROD" ] && [ -f 06_Infra/docker-compose.yml ]; then
    be_missing="$(comm -23 \
        <(required_vars "$BE_MAIN" "$BE_PROD") \
        <(sed -n '/^  backend:/,/^  [a-z-]*:$/p' 06_Infra/docker-compose.yml \
            | sed 's/#.*//' \
            | grep -oE '^      [A-Z][A-Z0-9_]*:' | tr -d ' :' | sort -u))"
    report '② 백엔드 필수 환경변수' \
        'docker-compose.yml 의 backend environment 에 추가한다' \
        "$be_missing"
fi

# ── ③ compose 가 기본값 없이 요구하는 변수가 .env.example 에 있는가
#
# 여기 빠지면 서버에서 .env 를 채울 때 그 키를 모른다.
# compose 는 없는 변수를 빈 문자열로 조용히 치환하므로 경고도 안 나온다.
if [ -f 06_Infra/.env.example ]; then
    env_missing="$(comm -23 \
        <(required_vars 06_Infra/docker-compose.yml \
                        06_Infra/docker-compose.dev.yml \
                        06_Infra/docker-compose.prod.yml) \
        <(grep -hoE '^[A-Z][A-Z0-9_]*=' 06_Infra/.env.example | tr -d '=' | sort -u))"
    report '③ compose 필수 변수' \
        '06_Infra/.env.example 에 키와 설명을 추가한다. 서버 .env 에도 넣어야 한다' \
        "$env_missing"
fi

# ── ④ settings.gradle 의 모듈이 Dockerfile 에도 있나
#
# 백엔드 Dockerfile 은 의존성 레이어를 캐시하려고 **소스 없이 build.gradle 만** 먼저 넣는다.
# 그래서 모듈 목록을 손으로 나열하는데, 모듈이 하나 늘면 그 줄을 빠뜨리기 쉽다.
# 그러면 gradle 이 이렇게 죽는다:
#   Configuring project ':modules:studio' without an existing directory is not allowed
#
# 2026-09-20 에 modules:studio 가 들어오면서 실제로 배포가 막혔다.
# 테스트는 통과하고 **이미지 빌드에서만** 터져서, 머지한 사람은 원인을 알기 어렵다.
BE_SETTINGS='02_Backend/settings.gradle'
BE_DOCKERFILE='02_Backend/Dockerfile'
if [ -f "$BE_SETTINGS" ] && [ -f "$BE_DOCKERFILE" ]; then
    gradle_missing="$(comm -23         <(sed 's/\/\/.*//' "$BE_SETTINGS"             | grep -oE "^include +'[^']+'" | sed "s/^include *'//; s/'$//"             | tr ':' '/' | sort -u)         <(grep -oE '^COPY +[A-Za-z0-9_/-]+/build\.gradle' "$BE_DOCKERFILE"             | sed 's|^COPY  *||; s|/build\.gradle$||' | sort -u))"
    report '④ 백엔드 gradle 모듈'         '02_Backend/Dockerfile 에 COPY <모듈>/build.gradle 줄을 추가한다'         "$gradle_missing"
fi

# ── ⑤ Flyway 마이그레이션 버전이 겹치지 않나
#
# 브랜치를 따로 파면 양쪽 다 "다음은 11"이라고 판단한다. 머지되면 같은 번호가
# 둘이 되고 **Flyway 가 기동을 거부한다** — EntityManagerFactory 가 만들어지기 전이라
# DB 를 쓰는 테스트가 전부 쓸려나간다. 2026-09-21 에 284개 중 244개가 그렇게 죽었다.
#
# 컴파일도 되고 계약도 맞아서 다른 검사로는 안 잡힌다. 파일 이름만 보면 되는 일이다.
MIGRATION_DIR='02_Backend/app/src/main/resources/db/migration'
if [ -d "$MIGRATION_DIR" ]; then
    dup="$(ls -1 "$MIGRATION_DIR"/V*.sql 2>/dev/null         | sed 's|.*/V||; s|__.*||' | sort | uniq -d)"
    if [ -n "$dup" ]; then
        # 어느 파일들이 겹치는지까지 보여준다. 번호만 알려주면 다시 찾아야 한다
        dup="$(for v in $dup; do
                   printf 'V%s — ' "$v"
                   ls -1 "$MIGRATION_DIR"/V"$v"__*.sql | xargs -n1 basename | tr '
' ' '
                   echo
               done)"
    fi
    report '⑤ Flyway 마이그레이션 버전'         '나중에 머지된 쪽을 다음 번호로 민다. 이미 DB 에 적용된 번호는 바꾸지 않는다 (flyway_schema_history 확인)'         "$dup"
fi

if [ "$failed" -ne 0 ]; then
    die '이름 계약이 어긋났다. 위 목록을 맞추고 다시 실행할 것'
fi

log '이름 계약 이상 없음'
