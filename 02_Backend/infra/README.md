# 로컬 인프라

이 Compose 구성은 AICC 로컬 개발에 사용하는 PostgreSQL, Redis와 MinIO를 실행한다. 애플리케이션 자동화 테스트가 만드는 임시 Testcontainers와 별개이며, named volume을 사용하므로 컨테이너를 다시 만들어도 로컬 데이터가 유지된다.

## MSA 서비스 골격 실행

`compose.msa.yml`은 MSA 전환 중인 다섯 Spring Boot 서비스를 각각 별도 이미지와 컨테이너로 실행한다. Blockchain Service는 전용 PostgreSQL과 Flyway migration을 사용한다. Identity Service는 인증(`/api/auth/**`)과 `/api/users/me`, 지갑 연결(`PATCH /api/users/me/wallet`)을 처리하며, 전환기에는 `compose.yml`의 PostgreSQL·Redis를 `app`과 같이 쓴다. 나머지 서비스는 아직 업무 Controller가 없는 골격이며, 이 Compose만으로 Frontend 업무 API를 사용할 수 없다. 기존 업무 API는 별도 실행한 `app`에서 계속 확인한다.

```powershell
cd C:\workspace\S15P21A302\02_Backend\infra
Copy-Item .env.example .env
# .env의 BLOCKCHAIN_DB_USERNAME/PASSWORD, AICC_SERVICE_INTERNAL_KEY,
# CONTRACT_TOKEN_ADDRESS, CHAIN_LISTENER_BASE_URL, INTERNAL_KEY, CHAIN_RPC_URL,
# JWT_SECRET_BASE64(호스트 app과 같은 값)를 채운다. compose.yml(PostgreSQL·Redis)이 먼저 떠 있어야 한다.
docker compose -f compose.msa.yml up -d --build
docker compose -f compose.msa.yml ps
```

| 서비스 | 로컬 주소 | 컨테이너 내부 포트 |
| --- | --- | --- |
| Gateway | `http://localhost:8080/actuator/health` | `8080` |
| Identity | `http://localhost:8081/actuator/health` | `8081` |
| Artwork | `http://localhost:8082/actuator/health` | `8082` |
| Evaluation | `http://localhost:8083/actuator/health` | `8083` |
| Blockchain | `http://localhost:8084/actuator/health` | `8084` |
| Studio | `http://localhost:8085/actuator/health` | `8085` |

로컬 host port가 이미 사용 중이면 `.env`의 `*_HOST_PORT`만 바꾼다. 8081~8085는 `127.0.0.1`에만 게시되므로 다른 PC에서는 직접 접근할 수 없다. Blockchain PostgreSQL은 호스트 포트를 게시하지 않는다. 컨테이너 내부 포트와 Infra에 전달할 서비스 포트는 바꾸지 않는다.

종료할 때는 다음 명령을 사용한다.

```powershell
docker compose -f compose.msa.yml down
```

`compose.msa.yml`은 현재 서비스 실행 경계 검증용이다. Blockchain 전용 PostgreSQL은 이 파일에서 실행한다. 기존 `app`용 PostgreSQL·Redis·MinIO는 `compose.yml`로 별도 실행하며, 다른 업무 모듈을 서비스로 옮길 때 필요한 데이터 계층 환경변수와 내부 network를 단계별로 연결한다. 두 Compose의 PostgreSQL은 서로 다른 데이터 볼륨이다.

identity-service는 `02_Backend/.env`(호스트 `app`이 읽는 파일)를 `env_file`로 선택적으로 읽어 OAuth 키·리다이렉트 주소·JWT issuer/TTL·쿠키 이름을 `app`과 똑같이 받는다. 컨테이너에서 달라야 하는 DB·Redis 주소 등만 `environment`로 덮는다.

Gateway는 Identity 경로만 identity-service로 보내고, 나머지 `/api/**`는 호스트 18080 포트의 `app`으로 보낸다. `app`을 띄우지 않으면 그 경로는 502다. 호스트 `app`은 identity-service와 같은 `JWT_SECRET_BASE64`, `BLOCKCHAIN_REMOTE_ENABLED=true`로 띄우고 `IDENTITY_OUTBOX_RELAY_ENABLED`는 끈 채로 둔다(가입 보상 전달은 identity-service가 맡는다). 로컬에서는 `8081~8085`의 health를 직접 확인할 수 있지만, 배포 환경에서는 Gateway만 외부에 연결해야 한다.

Blockchain Service가 healthy여도 listener·RPC에 실제로 연결됐다는 뜻은 아니다. 로컬 기본값은 receipt polling과 작품 등록 worker를 끄지만 내부 보상 API는 켜진다. 실지갑·운영 컨트랙트 주소를 넣거나 요청을 보내기 전에 테스트 환경인지 확인한다. 작품 등록 worker를 켤 때는 `CONTRACT_WORK_ADDRESS`, confirmation relay 및 Artwork 수신부를 별도로 준비해야 한다.

Gateway는 `/internal/**`를 외부 서비스로 전달하지 않는다. 서비스 간 내부 호출은 `http://blockchain-service:8084/internal/**`처럼 Docker 서비스 이름으로 직접 호출한다.

## 최초 실행

PowerShell에서 예시 환경 파일을 복사한 뒤 필요한 로컬 값으로 변경한다.

```powershell
cd C:\workspace\S15P21A302\02_Backend\infra
Copy-Item .env.example .env
docker compose up -d
docker compose ps
```

이후 실행부터는 같은 디렉터리에서 `docker compose up -d`만 실행하면 된다. Compose가 `.env`를 자동으로 읽고 기존 named volume을 재사용한다. 이미지나 설정이 바뀌면 필요한 컨테이너만 다시 생성한다.

기본 접속 정보는 다음과 같다.

| 서비스 | 주소 |
| --- | --- |
| PostgreSQL | `localhost:5432`, database/user `aicc` |
| Redis | `localhost:6379` |
| MinIO S3 API | `http://localhost:9000` |
| MinIO Console | `http://localhost:9001` |
| MinIO bucket | `aicc-artworks` |

`minio-init`은 MinIO가 healthy가 된 뒤 bucket을 멱등 생성하고 정상 종료한다.

## 종료와 데이터 초기화

컨테이너를 종료하되 데이터는 보존한다.

```powershell
docker compose down
```

로컬 데이터를 포함한 named volume까지 삭제하려는 경우에만 다음 명령을 사용한다.

```powershell
docker compose down --volumes
```

`.env`는 Git에 포함하지 않는다. `.env.example`은 모든 환경에서 사용하는 변수 이름의 단일 기준이며, 들어 있는 값은 로컬 개발 예시다. 운영에서는 같은 키에 운영 값을 주입한다.

## EC2 배포 준비 경계

현재 `compose.yml`은 로컬 개발 전용이다. `.env.example`의 변수명은 향후 `compose.prod.yml`과 `application-prod.yml`에서도 동일하게 사용하고 실행 환경에 따라 값만 바꾼다. 아직 EC2 배포 구성을 완성한 것은 아니다.

EC2 배포 시 애플리케이션 업무 코드는 유지하고 다음 설정을 배포 파일에서 교체한다.

| 구분 | 로컬 | EC2 배포 |
| --- | --- | --- |
| Spring profile | 이후 `local` | `prod` |
| PostgreSQL | `localhost:5432` | Compose의 `postgres` 또는 RDS endpoint |
| Redis | `localhost:6379` | Compose의 `redis` 또는 ElastiCache endpoint |
| MinIO 내부 주소 | `http://localhost:9000` | `http://minio:9000` 등 내부 주소 |
| Presigned URL 주소 | `http://localhost:9000` | 브라우저가 접근 가능한 HTTPS storage domain |
| 데이터 | Docker named volume | EBS mount 또는 관리형 서비스 |
| 비밀 값 | 로컬 `.env` | EC2 환경변수 또는 AWS 비밀 값 저장소 |

향후 배포 단계에서 다음 파일을 추가해야 한다.

```text
app/Dockerfile
infra/compose.prod.yml
app/src/main/resources/application-prod.yml
reverse proxy 및 HTTPS 설정
```

실제 DB 비밀번호, Redis 비밀번호, MinIO Secret과 TLS 키 경로 값은 커밋하지 않고 실행 환경에서 주입한다. 특히 브라우저 직접 업로드용 Presigned URL은 Docker 내부 주소가 아니라 `MINIO_PUBLIC_ENDPOINT`를 사용해야 한다.

로컬에서는 다음 값을 사용한다.

```text
DB_HOST=localhost
REDIS_HOST=localhost
MINIO_INTERNAL_ENDPOINT=http://localhost:9000
MINIO_PUBLIC_ENDPOINT=http://localhost:9000
```

EC2에서 모든 컨테이너를 함께 실행한다면 같은 키의 값만 바꾼다.

```text
DB_HOST=postgres
REDIS_HOST=redis
MINIO_INTERNAL_ENDPOINT=http://minio:9000
MINIO_PUBLIC_ENDPOINT=https://<storage-domain>
```
