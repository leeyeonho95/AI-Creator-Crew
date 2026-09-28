# DB 덤프

**S15P21A302 · 아크크(AICC)**

운영 데이터베이스 덤프와 복원 절차다.

---

## 1. 덤프 파일

| 파일 | 대상 DB | 내용 | 크기 |
| --- | --- | --- | --- |
| `a302_app_20260928.sql.gz` | `a302` | 업무 데이터 전체 (6개 schema) | 9.5 MB (압축 해제 31.7 MB) |
| `a302_blockchain_20260928.sql.gz` | `blockchain` | 체인 요청·트랜잭션 시도 | 33 KB (압축 해제 117 KB) |

> **⚠ 파일 배치 상태를 확인하세요.**
> 이 두 파일은 개인정보(소셜 로그인 식별자·지갑 주소 등)를 포함하고 있어
> 자동 반입이 차단되었습니다. 아래 2절의 명령으로 직접 내려받아 이 폴더에 두십시오.

---

## 2. 덤프 생성 · 내려받기

운영 서버(EC2)에서 생성한 뒤 로컬로 가져온다. 생성된 파일은 서버의 `~/dump/` 에 있다.

### 2-1. 생성 (서버에서)

```bash
U=$(sudo grep -m1 -oP '^POSTGRES_USER=\K.*' /srv/a302/prod/.env)
D=$(sudo grep -m1 -oP '^POSTGRES_DB=\K.*' /srv/a302/prod/.env)
BU=$(sudo grep -m1 -oP '^BLOCKCHAIN_DB_OWNER_USERNAME=\K.*' /srv/a302/prod/.env)
BD=$(sudo grep -m1 -oP '^BLOCKCHAIN_DB_NAME=\K.*' /srv/a302/prod/.env)
TS=$(date +%Y%m%d)
mkdir -p ~/dump

sudo docker exec a302-prod-postgres-1 \
  pg_dump -U "$U" -d "$D" --no-owner --no-privileges --clean --if-exists \
  | gzip -9 > ~/dump/a302_app_${TS}.sql.gz

sudo docker exec a302-prod-blockchain-postgres-1 \
  pg_dump -U "$BU" -d "$BD" --no-owner --no-privileges --clean --if-exists \
  | gzip -9 > ~/dump/a302_blockchain_${TS}.sql.gz

ls -la ~/dump/
```

### 2-2. 내려받기 (로컬에서)

```bash
scp -i <키파일>.pem ubuntu@j15a302.p.ssafy.io:'~/dump/*.gz' exec/db/
```

---

## 3. 복원

### 3-1. 순서

**app DB 를 먼저, Blockchain DB 를 나중에** 복원한다. 두 DB 는 서로 참조하지 않지만
서비스 기동 순서가 그렇다.

### 3-2. app DB

```bash
# 1. 데이터 계층만 띄운다
bash 06_Infra/scripts/deploy.sh --env prod --base

# 2. 복원
gunzip -c exec/db/a302_app_20260928.sql.gz \
  | sudo docker exec -i a302-prod-postgres-1 psql -U a302 -d a302

# 3. 확인 — flyway 가 V56 이어야 한다
sudo docker exec a302-prod-postgres-1 psql -U a302 -d a302 -tAc \
  "select max(version) from flyway_schema_history where success;"
```

### 3-3. Blockchain DB

Blockchain 전용 DB 컨테이너가 떠 있어야 한다.

```bash
gunzip -c exec/db/a302_blockchain_20260928.sql.gz \
  | sudo docker exec -i a302-prod-blockchain-postgres-1 psql -U <owner> -d blockchain
```

### 3-4. 서비스 계정 생성

**덤프에는 계정과 권한이 들어 있지 않다** (`--no-owner --no-privileges`).
복원 뒤 마이그레이션의 계정 단계를 돌려야 서비스가 붙을 수 있다.

```bash
# 배포 절차가 db-accounts 단계에서 자동으로 만든다
bash 06_Infra/scripts/deploy.sh --env prod --tag <태그> --services "db-migrator ..."
```

계정 구조는 `exec/01_빌드_및_배포_가이드.md` 5-5 절을 참고한다.

---

## 4. 덤프 내용

### 4-1. app DB (`a302`)

schema 6개로 나뉘어 있다. 서비스마다 자기 schema 만 접근한다.

| schema | 주요 표 |
| --- | --- |
| `identity` | 사용자 · 소셜 인증 정보 · 제재 · 멘토 설정 |
| `artwork` | 작품 · 태그 · 검수 결정 · AI 분석 작업 · 프롬프트 열람권 |
| `evaluation` | 투표 · 레이팅 · 레이팅 이력 · 플레이 세션 · 보상 |
| `studio` | 생성 작업 · 모델 목록 |
| `mentoring` | 멘토링 스레드 · 체인 재처리 감사 |
| `public` | `user_profiles` · `identity_event_inbox` (backend 가 읽는 읽기 모델) |

작성 시점 규모:

```
users         60
artworks     622
votes     80,109
studio_models  4
mentoring_threads 2
flyway 버전  V56
```

### 4-2. Blockchain DB (`blockchain`)

```
blockchain_requests             119  (CONFIRMED 76 · REJECTED 43 · 진행 중 0)
blockchain_transaction_attempts 134
flyway 버전                      V5
```

MSA 전환 때 공용 DB 에서 CSV 로 이관하고 건수·최대 id·상태별 건수·전체 행 해시를
한 글자씩 대조해 옮긴 데이터다.

---

## 5. 포함되지 않는 것

| 항목 | 이유 | 대체 |
| --- | --- | --- |
| **이미지 원본** | MinIO(오브젝트 스토리지)에 있다. DB 에는 object key 만 | `mc mirror` 로 별도 이관 |
| **환경변수·계정 비밀번호** | 커밋 금지 대상 | `06_Infra/.env.example` 템플릿 |
| **DB 계정·권한** | `--no-owner --no-privileges` 로 제외 | 배포의 `db-accounts` 단계가 생성 |
| **온체인 데이터** | 체인에 있다 | `https://rpc.ssafy-blockchain.com` |

### MinIO 이관

**볼륨(`/data`)을 그대로 복사하면 안 된다.** `.minio.sys` 가 인스턴스에 묶여 있어 깨진다.
반드시 S3 API 를 쓴다.

```bash
sudo docker run --rm --network a302-prod_default --entrypoint sh \
  quay.io/minio/mc:RELEASE.2025-08-13T08-35-41Z -c '
    mc alias set src http://minio:9000 <USER> <PASSWORD> &&
    mc alias set dst http://<대상>:9000 <USER> <PASSWORD> &&
    mc mirror src/aicc-artworks dst/aicc-artworks'
```

`minio/mc` 이미지는 `mc` 가 ENTRYPOINT 라 `--entrypoint sh` 가 필요하다.

---

## 6. 개인정보 주의

이 덤프에는 다음이 들어 있다.

- 소셜 로그인 제공자 식별자 (SSAFY · Google · Kakao)
- 사용자 닉네임 · 프로필 이미지 경로
- **지갑 주소** (온체인 활동과 연결된다)
- 멘토링 질문·답변 본문

**평가 제출 외의 목적으로 복제·배포하지 않는다.**
공개 저장소나 외부 서비스에 올리지 않는다.
