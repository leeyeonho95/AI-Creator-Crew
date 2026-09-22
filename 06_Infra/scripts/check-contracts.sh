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

# ── ⑥ 프론트가 부르는 API 경로가 백엔드에 있는가
#
# 이 고장은 **배포된 뒤 화면을 눌러봐야** 드러난다. 컴파일도 되고 테스트도 통과하고
# 컨테이너도 healthy 하다. 프론트는 MSW 목을 쓰므로 로컬에서는 전부 동작한다 —
# 목은 import.meta.env.DEV 에서만 뜨고 배포 빌드에는 아예 없다(01_Frontend/src/main.tsx).
#
# 2026-09-21 에 dev 에서 「내 프로필」이 안 열렸다. 원인은 GET /api/me/profile 이
# 백엔드에 없는 것이었는데, 그때까지 아무 검사도 이걸 몰랐다.
#
# **아직 안 만든 것이 많으므로 전부 실패로 보지 않는다.** 기준 목록에 적힌 것은
# 「알고 있는 미구현」으로 넘기고, 거기 없는 것이 새로 생기면 그때 막는다.
# 그래야 이 검사가 빌드를 멈추는 일 없이, 새로 어긋나는 것만 잡는다.
FE_SRC='01_Frontend/src'
BASELINE='06_Infra/api-contract-baseline.txt'

# 프론트가 부르는 경로. shared/api/client.ts 의 request() 한 군데로 모여 있다.
#   request('/users/me', …)  →  /api/users/me
# 템플릿 리터럴의 ${...} 는 {} 로 바꿔 백엔드의 {id} 와 같은 모양으로 맞춘다.
fe_api_paths() {
    grep -rhoE "request[A-Za-z0-9_<>, ]*\([[:space:]]*[\`'\"]/[^\`'\"]*" "$FE_SRC" \
            --include='*.ts' --include='*.tsx' \
            --exclude-dir=mocks --exclude-dir=__tests__ \
            --exclude='*.test.ts' --exclude='*.test.tsx' --exclude='*.spec.ts' 2>/dev/null \
        | sed -E "s/.*[\`'\"]//" \
        | sed -E 's/\$\{[^}]*\}/{}/g' \
        | grep -v '\$' \
        | sed -E 's#/+$##' \
        | sed -E 's#^#/api#' \
        | sort -u
}

# 백엔드가 가진 경로. 클래스의 @RequestMapping 을 접두어로 삼아 메서드 매핑에 붙인다.
# @Profile("local") 인 컨트롤러는 뺀다 — 배포 스택은 prod 프로파일이라 거기 없다.
#
# 줄 맨 앞에 붙은 것만 본다. 본문 아무 데나 찾으면 javadoc 에 적힌
# {@code @Profile("local")} 까지 걸려 멀쩡한 컨트롤러가 통째로 빠진다 —
# LocalAccountController 가 실제로 그래서 /api/auth/signup·login 이 없는 것으로 보였다.
be_api_paths() {
    find 02_Backend -name '*.java' -path '*/src/main/*' -print0 2>/dev/null \
    | xargs -0 awk '
        FNR == 1 { base = ""; ctrl = 0; skip = 0 }
        /^[[:space:]]*@Profile\(["\x27]local["\x27]\)/ { skip = 1 }
        /@RestController|@Controller$|@Controller[^A-Za-z]/ { ctrl = 1 }
        /@RequestMapping\(/ {
            if (base == "" && index($0, "\"") > 0) { n = split($0, a, "\""); if (n >= 2) base = a[2] }
        }
        /@(Get|Post|Put|Patch|Delete)Mapping/ {
            if (ctrl == 1 && skip == 0) {
                leaf = ""
                if (index($0, "\"") > 0) { n = split($0, a, "\""); if (n >= 2) leaf = a[2] }
                print base leaf
            }
        }' \
    | sed -E 's/\{[^}]*\}/{}/g' \
    | sed -E 's#/+$##' \
    | sort -u
}

if [ -d "$FE_SRC" ] && [ -d 02_Backend ]; then
    api_missing="$(comm -23 <(fe_api_paths) <(be_api_paths))"

    # 관리자 화면은 뺀다. 운영 콘솔은 데모 범위 밖이라 통째로 미구현이고,
    # 매번 같은 여덟 줄을 흘리면 진짜 새 어긋남이 그 사이에 묻힌다.
    api_missing="$(printf '%s\n' "$api_missing" | grep -v '^/api/admin/' || true)"

    if [ -f "$BASELINE" ]; then
        known="$(sed 's/#.*//; s/[[:space:]]//g' "$BASELINE" | grep -v '^$' | sort -u)"
        new_missing="$(comm -23 <(printf '%s\n' "$api_missing" | grep -v '^$' | sort -u) \
                                <(printf '%s\n' "$known"))"
        # 기준 목록에 남았는데 이제는 있는 것 — 백엔드가 만들었다는 뜻이다.
        # 지우지 않으면 목록이 사실과 멀어져 다음 사람이 믿지 않게 된다.
        done_now="$(comm -13 <(printf '%s\n' "$api_missing" | grep -v '^$' | sort -u) \
                             <(printf '%s\n' "$known"))"
        if [ -n "$done_now" ]; then
            log "⑥ 백엔드가 새로 만든 것 — ${BASELINE} 에서 지울 것"
            printf '%s\n' "$done_now" | sed 's/^/      /'
        fi
        pending="$(printf '%s\n' "$api_missing" | grep -v '^$' | wc -l | tr -d ' ')"
        log "⑥ 알려진 미구현 ${pending}종 (기준: ${BASELINE})"
    else
        new_missing="$api_missing"
    fi

    report '⑥ 프론트가 부르는 API' \
        "백엔드에 만들거나, 아직 안 만들 것이면 ${BASELINE} 에 한 줄 추가한다" \
        "$new_missing"
fi


if [ "$failed" -ne 0 ]; then
    die '이름 계약이 어긋났다. 위 목록을 맞추고 다시 실행할 것'
fi

log '이름 계약 이상 없음'
