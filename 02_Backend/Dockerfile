# 06_Infra 규격
#   - 8080 포트로 리스닝한다
#   - GET /actuator/health 가 200 을 반환한다 (health-check.sh 가 이 경로를 본다)
# 이 파일이 생기는 순간 Jenkins 파이프라인에 편입된다. 06_Infra/README.md 참조.
#
# build.gradle 이 toolchain 21 을 요구하므로 빌드 스테이지도 JDK 21 이어야 한다.
# 17 로 낮추면 "Cannot find a Java installation matching languageVersion=21" 로 죽는다.

# ---------------------------------------------------------------- build
FROM eclipse-temurin:21-jdk-alpine AS build
WORKDIR /build

# 의존성 레이어를 먼저 굳힌다.
# 소스만 바뀌었을 때 Gradle 의존성(수백 MB)을 다시 받지 않게 하려는 것이다.
# 빌드 스크립트만 먼저 복사하고 의존성을 해석한 뒤, 그다음에 소스를 넣는다.
COPY gradlew ./
COPY gradle/ gradle/
# ⚠️ settings.gradle 의 include 와 **개수가 같아야 한다.**
#    의존성만 먼저 받아 레이어를 캐시하려고 소스 없이 build.gradle 만 넣는데,
#    빠진 모듈이 있으면 gradle 이 "projectDirectory does not exist" 로 죽는다.
#    모듈을 추가하면 여기도 한 줄 늘려야 한다 —
#    06_Infra/scripts/check-contracts.sh 가 그걸 검사한다.
COPY settings.gradle build.gradle ./
COPY app/build.gradle                app/build.gradle
COPY shared/common/build.gradle      shared/common/build.gradle
COPY modules/identity/build.gradle   modules/identity/build.gradle
COPY modules/artwork/build.gradle    modules/artwork/build.gradle
COPY modules/evaluation/build.gradle modules/evaluation/build.gradle
COPY modules/blockchain/build.gradle modules/blockchain/build.gradle
COPY modules/studio/build.gradle     modules/studio/build.gradle
COPY modules/mentoring/build.gradle  modules/mentoring/build.gradle
COPY services/identity-service/build.gradle   services/identity-service/build.gradle
COPY services/artwork-service/build.gradle    services/artwork-service/build.gradle
COPY services/evaluation-service/build.gradle services/evaluation-service/build.gradle
COPY services/blockchain-service/build.gradle services/blockchain-service/build.gradle
COPY services/studio-service/build.gradle     services/studio-service/build.gradle
COPY services/mentoring-service/build.gradle  services/mentoring-service/build.gradle
COPY tools/db-migrator/build.gradle           tools/db-migrator/build.gradle

RUN chmod +x gradlew \
    && ./gradlew :app:dependencies --no-daemon --console=plain > /dev/null

COPY . .

# chmod 를 여기서 한 번 더 한다.
# 위 의존성 단계에서 실행권한을 줬지만 COPY . . 가 원본 모드로 덮어쓴다.
# gradlew 는 윈도우에서 커밋돼 저장소에 100644 로 들어가 있었고,
# 리눅스에서 빌드하면 여기서 "/bin/sh: ./gradlew: Permission denied" 가 났다.
# git 쪽도 100755 로 고쳤지만, 누가 다시 644 로 올려도 빌드가 깨지지 않게 둔다.
#
# 테스트는 파이프라인의 Test 단계가 따로 돌린다. 여기서 또 돌리면 빌드가 두 배로 길어진다.
RUN chmod +x gradlew && ./gradlew :app:bootJar --no-daemon --console=plain -x test

# ---------------------------------------------------------------- runtime
# JRE 만 남긴다. 컴파일러와 Gradle 캐시는 런타임에 필요 없다.
FROM eclipse-temurin:21-jre-alpine

# root 로 돌리지 않는다. 컨테이너가 뚫렸을 때 피해 범위를 줄인다.
RUN addgroup -S app && adduser -S -G app app

WORKDIR /app
COPY --from=build --chown=app:app /build/app/build/libs/*.jar app.jar

USER app
EXPOSE 8080

# docker ps 에 health 상태가 뜨게 한다. alpine 이라 curl 대신 busybox wget 을 쓴다.
# 기동에 5초 남짓 걸리므로 start-period 를 넉넉히 준다.
HEALTHCHECK --interval=15s --timeout=3s --start-period=40s --retries=5 \
    CMD wget -q -O /dev/null http://127.0.0.1:8080/actuator/health || exit 1

# exec 형식이어야 SIGTERM 이 자바 프로세스에 직접 전달된다.
# shell 형식으로 쓰면 sh 가 PID 1 이 되어 시그널을 삼키고,
# application.yml 의 server.shutdown=graceful 이 동작하지 않는다.
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
