# 06_Infra — 배포 인프라

GitLab에 머지되면 Jenkins가 빌드·테스트·배포까지 자동으로 수행한다.

```
GitLab (lab.ssafy.com)
   │  push to dev / master
   ▼  webhook
https://j15a302.p.ssafy.io/jenkins   ← 호스트 nginx가 프록시
   │
Jenkins 컨테이너 (a302-infra)
   │  호스트 docker.sock 사용 (DooD)
   ▼
변경 감지 → 빌드 → 테스트 → 배포 → 헬스체크 → (실패 시) 롤백
   │
   ├─ dev    → a302-dev  스택
   └─ master → a302-prod 스택
```

| 브랜치 | 스택 | compose 프로젝트 | 접속 |
| --- | --- | --- | --- |
| `dev` | 개발 | `a302-dev` | <https://j15a302.p.ssafy.io/dev/> |
| `master` | 운영 | `a302-prod` | <https://j15a302.p.ssafy.io/> |

두 스택은 PostgreSQL·Redis·MinIO를 각각 따로 갖는다.
**dev 배포가 운영 DB를 건드릴 일이 구조적으로 없다.**

---

## 파일 구성

```
06_Infra/
├── docker-compose.yml           앱 스택 공통 정의 (단독 사용 금지)
├── docker-compose.dev.yml       dev 오버라이드  — 포트 3010/8081, base path /dev/
├── docker-compose.prod.yml      prod 오버라이드 — 포트 3000/8080
├── docker-compose.infra.yml     Jenkins 전용. 앱과 분리돼 있다
├── docker-compose.msa.yml       MSA 스택 오버레이(STACK_MODE=msa) — gateway·업무 서비스 6개·migration 단계
├── docker-compose.msa.dev.yml   MSA dev 값 — gateway 8081, 쿠키 AICC_DEV_*, 메모리
├── docker-compose.msa.prod.yml  MSA prod 값 — gateway 8080, 메모리
├── Jenkinsfile                  dev·master 공용 파이프라인
├── Jenkinsfile.signup-reward-watch  가입 보상 전달 감시(5분, 상태 바뀔 때만 알림)
├── .env.example                 시크릿 키 목록 (실제 값은 서버에만)
├── jenkins/
│   ├── Dockerfile               Jenkins + docker CLI + compose
│   ├── plugins.txt              이미지에 굽는 플러그인 목록
│   ├── casc/jenkins.yaml        전역 설정 (JCasC)
│   └── README.md                Job·웹훅 설정 절차
├── nginx/conf.d/app.conf        호스트 nginx 설정 사본  (/dev/test/ 포함)
├── postgres/init/README.md      비워둔다. 스키마는 02_Backend 의 Flyway 가 관리
└── scripts/
    ├── lib.sh                   공통 함수. 서비스↔디렉터리 대응의 유일한 출처
    ├── bootstrap.sh             서버 최초 1회 세팅
    ├── changed-services.sh      다시 빌드할 서비스 판별
    ├── build.sh                 이미지 빌드
    ├── test.sh                  서비스별 테스트
    ├── deploy.sh                배포 / 롤백 / 확정 / MSA 첫 전환(--cutover)
    ├── msa-cutover.sh           MSA 첫 전환 단계(쓰기 중지·Blockchain 이관·대조·취소·복원)
    ├── preflight.sh             머지 전 Jenkins 흉내 (Detect→Build→Test)
    ├── check-contracts.sh       팀 간 이름 계약 검사 (Test 맨 앞)
    ├── health-check.sh          응답 확인
    ├── queue-check.sh           GPU 작업 큐 소비자·적체 확인
    ├── signup-reward-check.sh   가입 보상 10분 넘게 PENDING 확인(STACK_MODE=msa)
    └── backup.sh                DB·MinIO 백업
```

### 서버에만 있는 것 (저장소에 없다)

```
/srv/a302/{dev,prod}/
├── .env            시크릿. 사람이 채운다
├── .tags           현재 서비스별 이미지 태그
├── .deploy-state   진행 중인 배포의 롤백 지점. 성공하면 사라진다
├── .msa-active     MSA 첫 전환을 확정했다는 표시. 없으면 STACK_MODE=msa 자동 배포를 거부한다
├── cutover/        진행 중인 MSA 첫 전환 기록(권한 700, 이관 CSV 포함). 끝나면 cutover.done-*·aborted-*·restored-*
├── docker-compose*.yml   배포 시 동기화된 사본
├── postgres/init/  동기화된 사본
└── backups/

/var/jenkins_home/  Jenkins 데이터. 호스트에 동일 경로로 바인드
```

---

## 최초 구축

```bash
ssh -i <키>.pem ubuntu@j15a302.p.ssafy.io
git clone https://lab.ssafy.com/s15-blockchain-pred-sub1/S15P21A302.git
cd S15P21A302

sudo bash 06_Infra/scripts/bootstrap.sh
```

`bootstrap.sh` 가 끝나면 남은 절차를 화면에 출력한다. 요약하면:

1. `/srv/a302/{dev,prod}/.env` 를 실제 값으로 채운다
2. Jenkins 기동 → [jenkins/README.md](jenkins/README.md)
3. nginx 설정 반영
4. 데이터 계층 먼저 올려 `.env` 검증
5. Jenkins Job + GitLab 웹훅 등록

`bootstrap.sh` 는 **ufw를 건드리지 않는다.** 열어야 할 포트가 없다.
모든 서비스는 `127.0.0.1` 에만 바인딩되고 nginx만 외부를 향한다.

---

## 설계 결정

### Jenkins를 앱과 다른 compose 프로젝트에 둔 이유

같은 프로젝트에 있으면 배포 중 `compose up` 이 Jenkins 컨테이너까지 재생성한다.
**배포를 실행 중인 빌드가 자기 자신에 의해 죽는다.** 로그도 남지 않는다.

### `/var/jenkins_home` 을 동일 경로로 바인드한 이유

Jenkins는 컨테이너 안에 있지만 `docker build` 를 실행하는 주체는
**호스트의 도커 데몬**이다. 데몬은 컨테이너의 파일시스템을 모른다.
경로가 양쪽에서 같아야만 빌드 컨텍스트를 찾을 수 있다.

이걸 빼먹으면 `Cannot locate specified Dockerfile` 이 뜬다.

### compose 프로젝트명(`-p`)을 항상 명시하는 이유

`-p` 를 빼면 실행 디렉터리 이름이 프로젝트명이 된다.
워크스페이스에서 한 번, `/srv/a302` 에서 한 번 실행하면
**볼륨이 두 벌 생기고 DB가 비어 보인다.**
배포는 항상 `scripts/deploy.sh` 를 거친다.

### `.env` 를 `/srv/a302` 에 둔 이유

Jenkins 워크스페이스는 빌드마다 지워진다(`cleanWs`).
거기에 `.env` 를 두면 두 번째 빌드부터 배포가 깨진다.

### 이미지를 레지스트리에 올리지 않는 이유

빌드도 실행도 같은 서버, 같은 도커 데몬이다. push/pull이 순수한 낭비다.
롤백은 빌드번호 태그(`prod-42`)로 한다. `.tags` 파일이 현재 태그를 기록한다.

---

## 배포 흐름

| 단계 | 하는 일 | 실패하면 |
| --- | --- | --- |
| Init | 웹훅 `ref` 로 dev/prod 결정 | 빌드 중단. 배포 없음 |
| Checkout | 해당 브랜치 체크아웃 | 위와 동일 |
| Detect changes | `before..HEAD` diff로 빌드 대상 선별 | 위와 동일 |
| Build | 변경된 서비스만 `<env>-<빌드번호>` 태그로 빌드 | 위와 동일 |
| Test | 각 서비스 테스트 (없으면 건너뜀) | 위와 동일 |
| Deploy | 롤백 지점 기록 → `up -d --no-deps` 로 교체 | **자동 롤백** |
| Verify | 컨테이너 상태 + HTTP 응답 확인 | **자동 롤백** |

`--no-deps` 를 쓰므로 앱을 교체해도 PostgreSQL은 재시작되지 않는다.

### 변경 감지 규칙

| 바뀐 경로 | 다시 빌드하는 것 |
| --- | --- |
| `01_Frontend/**` | frontend |
| `02_Backend/**` | backend |
| `03_Chain/listener/**` | chain-listener |
| `04_Test/**` | test — **dev 스택에만 배포된다** |
| **`05_ML/**`** | **테스트만** — 배포하지 않는다 |
| **`03_Chain/contracts/**`** | **테스트만** — 배포하지 않는다 |
| `06_Infra/docker-compose*`, `06_Infra/Jenkinsfile` | 전부 |
| 그 외 (문서 등) | 없음 — 배포도 하지 않는다 |

### 머지 전에 돌려본다 — `preflight.sh`

```bash
bash 06_Infra/scripts/preflight.sh            # origin/dev..HEAD 변경분
bash 06_Infra/scripts/preflight.sh --all      # 전부
```

`Jenkinsfile` 의 Detect → Build → Test 와 **같은 스크립트를 같은 순서로** 부른다.
여기가 통과하면 Jenkins 도 통과한다. 다르면 그건 이 스크립트의 버그다.

배포가 막힌 일곱 번 중 **여섯 번**은 한 번만 돌려봤으면 머지 전에 잡혔다.

| | 무엇이 | 어디서 났어야 |
| --- | --- | --- |
| gradle 모듈 누락 | `settings.gradle` 에 `modules:studio` 추가, Dockerfile 미반영 | ① |
| `config.py` 상수 증발 | 머지가 옛 버전으로 덮음 | ① |
| MinIO 환경변수 이름 | compose 와 백엔드가 서로 다른 이름 | ① |
| OAuth CLIENT_ID 누락 | compose 가 안 넘김 | ① |
| 스타일 8→7 | 마이그레이션만 고치고 테스트 안 고침 | ④ |
| 투표 규칙 변경 | 동작을 바꾸고 테스트 안 고침 | ④ |

**도커가 필요하다.** 백엔드 테스트가 Testcontainers 를 쓰므로 `/var/run/docker.sock` 이 있어야 한다.
**Windows 에서는 ① 까지만 돈다** — 서버나 리눅스에서 돌린다.

```bash
ssh ubuntu@j15a302.p.ssafy.io
cd ~/S15P21A302 && git fetch origin && git checkout <브랜치>
bash 06_Infra/scripts/preflight.sh
```

이미지 태그는 `preflight-<시각>` 이라 `.tags` 를 건드리지 않는다.
**실수로 배포될 일이 없다** — `deploy.sh` 는 `.tags` 만 본다.

#### 실패하면 원인을 대신 뽑아준다

백엔드 테스트가 깨지면 콘솔이 수백 줄이 되는데 대부분 쓸모가 없다.
`DefaultCacheAwareContextLoaderDelegate:157` 은 **"앞에서 실패한 컨텍스트라 건너뛴다"**는
표시일 뿐이고, 진짜 원인은 `:195` 하나에만 있다. 실제로 244개 중 243개가 그랬다.

`preflight.sh` 는 실패 시 테스트 결과 XML 에서 `Caused by` 체인과 단정 실패 메시지를
뽑아 보여준다. 사람이 매번 하던 일이다.

### 이름 계약 검사 — Test 단계 맨 앞

`scripts/check-contracts.sh` 가 **변경된 서비스와 무관하게 항상** 먼저 돈다.
`require_docker` 보다도 앞이다 — grep 만 쓰므로 1초도 안 걸리고, 이름이 어긋난 채로
컨테이너를 띄워봐야 시간만 버린다.

잡는 것은 **한쪽만 바뀌어서 생기는 고장**이다.

| | 검사 |
| --- | --- |
| ① | `05_ML` 코드가 쓰는 `config.*` 가 `config.py` 에 정의돼 있나 |
| ② | 백엔드가 기본값 없이 요구하는 환경변수를 compose 가 주는가 |
| ③ | compose 가 기본값 없이 요구하는 변수가 `.env.example` 에 있는가 |

이 종류는 **컴파일도 되고 테스트도 통과하고 컨테이너도 healthy 하다.**
기능을 실제로 써봐야 드러나서 배포 뒤에 발견된다. 세 번 겪고 만들었다.

| 언제 | 무엇 | 증상 |
| --- | --- | --- |
| 09-17 | compose 는 `MINIO_USER`, 백엔드는 `MINIO_ACCESS_KEY` | 기동 성공, 업로드만 실패 |
| 09-17 | compose 가 OAuth `CLIENT_ID` 를 아예 안 줌 | 기동 성공, 로그인만 500 |
| 09-20 | 머지가 `config.py` 를 옛 버전으로 덮음 | `/analyze` AttributeError, 테스트 10건 실패 |

**변경 감지에 걸지 않은 이유**가 있다. 두 번째 사고는 `06_Infra` 만 바뀌어서
백엔드 테스트가 아예 돌지 않았다. 바뀐 쪽만 검사하면 안 바뀐 쪽이 어긋난 것을 놓친다.

#### 못 잡는 것

**기본값이 있으면 못 잡는다.** MinIO 사고에서 `ArtworkStorageConfiguration` 이
`localhost:9000` 을 기본값으로 갖고 있었다. 이름을 맞춰줘도 값이 틀리면 조용히 실패한다.
그건 `04_Test` 의 점검 페이지로 실제 호출해봐야 드러난다.

두 가지는 역할이 다르다 — 이 검사는 **이름**, 점검 페이지는 **동작**을 본다.

#### 주석 안의 `${VAR}` 는 걷어낸다

왜 그 이름을 쓰는지 설명하는 자리라 주석에 자주 등장한다.
걷어내지 않으면 "compose 가 `DB_HOST` 를 요구한다"는 오탐이 난다(실제로 났다).

```bash
strip_comments() { sed 's/#.*//' "$@"; }
```

### 배포하지 않고 검사만 하는 대상

둘이다. 이유가 서로 다르다.

**`03_Chain/contracts`** 는 컨테이너가 아니라 **온체인에 배포되는 코드**다.
Dockerfile 을 만들면 안 된다. 대신 변경될 때마다 `hardhat test` 를 돌려
"컨트랙트 변경은 반드시 테스트를 함께 작성한다"는 규칙을 CI 가 강제한다.

로컬 hardhat 네트워크(인메모리 EVM)에서 돌므로 개인키도 가스비도 필요 없다.
실제 배포는 사람이 `03_Chain/contracts` 에서 직접 한다.

**`05_ML`** 은 반대다. Dockerfile 이 **있는데도** 배포하지 않는다.
AI 서버는 이 서버가 아니라 별도 호스트에 둔다는 설계이기 때문이다 (2026-09-17).
그냥 두면 Dockerfile 이 있다는 이유만으로 파이프라인이 자동으로 집어가므로
명시적으로 `CHECK_SERVICES` 에 넣어 막는다. `pytest` 는 그대로 돈다.

> 별도 호스트 계획에는 아직 **확인되지 않은 전제**가 있다. 교육망 GPU 서버는
> EC2 에서 `Connection timed out` 으로 실측됐다 (`05_ML/README.md`).
> 배포처가 이 서버로 정해지면 `CHECK_SERVICES` 에서 `APP_SERVICES` 로 옮긴다.

`scripts/lib.sh` 의 `CHECK_SERVICES` 가 이 목록이다.
판정 기준도 다르다 — 배포 대상은 `Dockerfile`, 검사 대상은
`package.json` 또는 `requirements.txt` 다.

`Dockerfile` 이 없는 서비스는 자동으로 제외된다.
그래서 앱 코드가 저장소에 들어오기 전에도 파이프라인이 초록불로 돈다.
각 팀이 `0X_.../Dockerfile` 을 추가하는 순간 그 서비스가 파이프라인에 편입된다.

---

## 저장소를 고쳤을 때 — 서버에 반영이 필요한가

대부분은 push 만 하면 끝난다. 하지만 **파이프라인이 절대 건드리지 않는 것이 넷 있다.**
그것들은 사람이 서버에서 직접 반영해야 하고, 잊으면 저장소와 서버가 조용히 어긋난다.

### 서버에는 저장소 사본이 두 개 있다

```
/var/jenkins_home/workspace/a302-deploy   ← 파이프라인이 쓰는 것. 매 빌드 새로 체크아웃된다
~/S15P21A302                               ← 사람이 수동 명령 쓸 때만. 자동 갱신되지 않는다
```

`Jenkinsfile` 은 `skipDefaultCheckout(true)` 후 Checkout 단계에서 직접 클론하고,
끝나면 `cleanWs` 로 워크스페이스를 통째로 지운다. 그래서 파이프라인이 실행하는
`scripts/*.sh` 와 `Jenkinsfile` 은 **항상 dev 최신이다.**

### 자동 / 수동 구분

| 대상 | 갱신 주체 |
| --- | --- |
| `Jenkinsfile`, `scripts/*.sh` | Jenkins 체크아웃 (매 빌드) |
| `/srv/a302/<env>/docker-compose*.yml` | `deploy.sh` 가 `cp` |
| `/srv/a302/<env>/postgres/init/` | `deploy.sh` 가 `rsync` (비어 있다) |
| `~/S15P21A302` | **사람** |
| `/etc/nginx/conf.d/app.conf` | **사람** |
| Jenkins 이미지 `a302/jenkins:local` | **사람** |
| `/srv/a302/<env>/.env` | **사람** |

넷이 수동인 데는 각각 이유가 있다.
nginx 는 호스트에 설치돼 있어 컨테이너 배포 대상이 아니고,
Jenkins 이미지를 파이프라인이 다시 만들면 배포 중 자기 자신을 죽이며,
`.env` 는 애초에 저장소에 없다.

### 고친 파일별 서버 작업

| 고친 것 | 서버에서 할 일 |
| --- | --- |
| `scripts/*.sh`, `Jenkinsfile`, `docker-compose*.yml` | 없음 — push 로 끝 |
| `nginx/conf.d/app.conf` | `sudo cp` 후 `sudo nginx -t && sudo systemctl reload nginx` |
| `jenkins/Dockerfile`, `jenkins/plugins.txt` | `docker compose -f docker-compose.infra.yml -p a302-infra up -d --build` |
| `jenkins/casc/jenkins.yaml` | `/var/jenkins_home/casc/` 로 복사 후 `docker restart a302-jenkins` |
| `.env.example` 에 키 추가 | `/srv/a302/{dev,prod}/.env` 에 손으로 추가 |

`jenkins/Dockerfile` 은 **재시작이 아니라 재빌드**여야 한다.
`DOCKER_GID` 같은 값은 build arg 라 컨테이너를 다시 띄우는 것만으로는 바뀌지 않는다.

### MinIO — 이미지 저장소

브라우저가 MinIO 와 **직접** 이미지를 주고받는다. 파일 바이트가 백엔드를 거치지 않는다
(`02_Backend/docs/decisions.md` 2026-09-15). 백엔드는 presigned URL 만 발급한다.

```
업로드   브라우저 ──presigned PUT──▶ nginx ──▶ MinIO
조회     브라우저 ──presigned GET──▶ nginx ──▶ MinIO
발급     브라우저 ──▶ 백엔드 (URL 만 받는다)
```

그래서 주소가 **두 개**다. 헷갈리면 이미지가 통째로 안 보인다.

| | 값 | 누가 쓰나 |
| --- | --- | --- |
| `MINIO_INTERNAL_ENDPOINT` | `http://minio:9000` | 백엔드 → MinIO. 컨테이너 네트워크 |
| `MINIO_PUBLIC_ENDPOINT` | `https://j15a302.p.ssafy.io` | **브라우저.** presigned URL 에 박혀 나간다 |

`MINIO_PUBLIC_ENDPOINT` 에 `http://minio:9000` 을 넣으면 백엔드도 MinIO 도 에러를
내지 않는다. 브라우저만 호스트를 못 찾고 이미지가 전부 깨진다.
`validate_env` 가 이 값을 검사한다.

#### 버킷 이름이 곧 경로다

path-style 접근이라 URL 이 `https://<도메인>/<버킷>/<키>` 형태다.
nginx 는 그 경로로 어느 스택의 MinIO 인지 가른다.

| 스택 | 버킷 | nginx location | 호스트 포트 |
| --- | --- | --- | --- |
| prod | `aicc-artworks` | `/aicc-artworks/` | `127.0.0.1:9000` |
| dev | `aicc-artworks-dev` | `/aicc-artworks-dev/` | `127.0.0.1:9010` |

**dev 와 prod 의 `MINIO_BUCKET` 이 같으면 한쪽으로만 라우팅된다.**
이름을 바꾸면 `nginx/conf.d/app.conf` 의 `location` 도 같이 고쳐야 한다.

`proxy_pass` 뒤에 URI 를 붙이지 않는 것이 중요하다. SigV4 presigned 서명은
**경로와 Host 를 함께 서명**하므로, 접두사를 떼거나 Host 를 바꾸면
MinIO 가 `SignatureDoesNotMatch` 로 403 을 돌려준다.

객체는 private 이다. 서명 없는 요청은 MinIO 가 거절하므로 경로가 열려 있어도
버킷이 공개되는 것은 아니다.

#### 버킷은 `deploy.sh` 가 만든다

없으면 업로드가 `NoSuchBucket` 으로 실패한다. 콘솔에서 손으로 만들면
서버를 새로 세울 때마다 잊는다.

```yaml
# docker-compose.yml
minio-init:
  profiles: ["init"]      # 일반 up 에서는 뜨지 않는다
```

`profiles` 로 묶은 이유가 있다. 한 번 돌고 끝나는 컨테이너라
`BASE_SERVICES` 에 넣으면 `health-check.sh` 의 `check_running` 이
`exited` 를 보고 **정상 종료를 장애로 판정한다.**
대신 `deploy.sh` 가 데이터 계층을 올린 뒤 명시적으로 한 번 실행한다.

#### 레지스트리가 quay.io 다

**Docker Hub 의 `minio/minio` 는 익명 pull 이 막혀 있다.** RELEASE 태그뿐 아니라
`latest` 도 거부한다. 2026-09-17 서버에서 실측했다.

```
$ docker manifest inspect minio/minio:latest
denied: requested access to the resource is denied
unauthorized: authentication required
```

같은 시점에 `docker pull hello-world` 는 정상이었으므로 레이트리밋이 아니다.
`minio/mc` 도 같다. quay.io 에는 같은 태그가 익명으로 열려 있다.

```yaml
image: quay.io/minio/minio:RELEASE.2025-07-23T15-54-02Z
image: quay.io/minio/mc:RELEASE.2025-08-13T08-35-41Z
```

기존에 서버에서 돌던 `minio/minio:latest` 는 예전에 받아둔 것이라 살아 있었을 뿐이다.
**한 번 지우면 다시 받을 수 없다.** `docker system prune -a` 를 쓰지 않는 이유가 하나 더 있는 셈이다.

> `02_Backend/infra/compose.yml` 도 같이 고쳤다. 백엔드 팀 PC 에는 예전 이미지가
> 남아 있어 드러나지 않았을 뿐이고, 새로 합류하는 사람은 로컬 환경이 뜨지 않았다.

#### 버전을 내릴 때

`minio/minio:latest` 로 돌던 것을 `quay.io/minio/minio:RELEASE.2025-07-23T15-54-02Z` 로 고정했다.
`02_Backend/infra/compose.yml` 과 같은 릴리스에 맞추기 위해서다.

**이건 다운그레이드다.** 서버에서 돌던 `latest` 가 1년 이상 최신이었다.
MinIO 는 `.minio.sys/format.json` 에 포맷 버전을 적고, 새 버전이 올려놓은 포맷을
옛 바이너리가 거부하면 기동에 실패한다. 재시작 루프에 빠지면 로그에 이렇게 뜬다.

```
Unable to initialize backend: format.json version not supported
```

다행히 지금까지 **배포된 백엔드는 MinIO 에 한 번도 쓴 적이 없다.**
환경변수 이름이 어긋나 백엔드가 `localhost:9000` 을 보고 있었고 버킷도 없었다.
그래서 버릴 데이터가 없다. 지금이 내리기 가장 쉬운 시점이다.

```bash
cd /srv/a302/dev

# 1. 새 이미지를 먼저 받아둔다. 여기서 실패하면 태그가 잘못된 것이다
docker pull quay.io/minio/minio:RELEASE.2025-07-23T15-54-02Z

# 2. 교체
docker compose --env-file .env --env-file .tags -p a302-dev   -f docker-compose.yml -f docker-compose.dev.yml   up -d --no-deps --force-recreate minio

# 3. 30초쯤 뒤 상태 확인
docker ps --filter name=minio --format '{{.Names}}	{{.Status}}'
docker logs --tail 30 a302-dev-minio-1
```

`Restarting` 이면 포맷 거부다. 데이터가 없으므로 볼륨을 새로 만들면 된다.

```bash
docker rm -f a302-dev-minio-1
docker volume rm a302-dev_miniodata
bash ~/S15P21A302/06_Infra/scripts/deploy.sh --env dev --base
```

prod 도 같은 절차를 밟는다. 볼륨 이름만 `a302-prod_miniodata` 다.

**데이터가 쌓인 뒤에는 이 방법을 쓸 수 없다.** 그때는 `mc mirror` 로 객체를
먼저 빼내야 하고, 내리는 것 자체를 다시 생각해야 한다.

#### ⚠️ 아직 백엔드가 읽지 않는다

`02_Backend/app/src/main/resources/application-prod.yml` 에 `aicc.storage`
블록이 없다. `application-local.yml` 에만 있다.
그래서 위 환경변수를 주입해도 Spring 이 읽지 않고
`ArtworkStorageConfiguration` 의 기본값이 그대로 쓰인다.

```java
@Value("${aicc.storage.public-endpoint:http://localhost:9000}")
@Value("${aicc.storage.access-key:aicc}")
@Value("${aicc.storage.secret-key:aicc-local-password}")
```

**기동은 성공하고 업로드만 실패한다.** 헬스체크로는 잡히지 않는다.
02_Backend 가 `application-prod.yml` 에 아래를 추가해야 살아난다.

```yaml
aicc:
  storage:
    internal-endpoint: ${MINIO_INTERNAL_ENDPOINT}
    public-endpoint: ${MINIO_PUBLIC_ENDPOINT}
    access-key: ${MINIO_ACCESS_KEY}
    secret-key: ${MINIO_SECRET_KEY}
    bucket: ${MINIO_BUCKET}
```

인프라에서 `AICC_STORAGE_PUBLIC_ENDPOINT` 같은 이름으로 우회 주입할 수도 있지만
그러지 않는다. yml 안의 `${MINIO_*}` 가 영영 해석되지 않는 죽은 설정으로 남아
나중에 추적이 어려워진다. `DB_*` 때와 같은 원칙이다.

### PostgreSQL 메이저 버전을 올렸을 때

**`postgres:16` → `17` 같은 메이저 변경은 볼륨을 그대로 쓸 수 없다.**
데이터 디렉터리 형식이 달라 새 버전이 옛 pgdata 를 거부한다.

```
FATAL: database files are incompatible with server
The data directory was initialized by PostgreSQL 16.x, which is not compatible
with this version 17.x
```

컨테이너가 재시작 루프에 빠지고, 백엔드는 DB 를 못 찾아 같이 죽는다.
**이미지만 바꾸고 배포하면 반드시 이 상태가 된다.**

배포 전에 사람이 먼저 옮겨야 한다. dev 를 예로 들면 —

```bash
cd /srv/a302/dev
U=$(sed -n 's/^POSTGRES_USER=//p' .env); D=$(sed -n 's/^POSTGRES_DB=//p' .env)

# 1. 옛 버전이 떠 있는 동안 받는다. 이 순서가 아니면 받을 방법이 없다
docker exec a302-dev-postgres-1 pg_dumpall -U "$U" | gzip > pg16-$(date +%F).sql.gz

# 2. 컨테이너와 볼륨을 지운다. 위 덤프가 있는지 다시 확인하고 할 것
docker rm -f a302-dev-postgres-1
docker volume rm a302-dev_pgdata

# 3. 새 버전으로 빈 DB 를 만든다
bash ~/S15P21A302/06_Infra/scripts/deploy.sh --env dev --base

# 4. 복원
gunzip -c pg16-$(date +%F).sql.gz | docker exec -i a302-dev-postgres-1 psql -U "$U" -d postgres
```

`prod` 는 `dev` 를 바꿔 같은 절차를 밟는다. **볼륨 이름의 접두사가 프로젝트명이라
`a302-prod_pgdata` 가 된다.** 정확한 이름은 `docker volume ls` 로 확인할 것.

데이터가 없는 단계라면 1·4 를 건너뛰고 볼륨만 지워도 된다.
스키마는 백엔드가 뜰 때 Flyway 가 다시 만든다.

Redis 는 해당 없다. 8 이 7 의 RDB/AOF 를 그대로 읽어서 컨테이너 재생성으로 끝난다.

### dev 스택에만 올리는 서비스

`04_Test` 는 API 를 실제로 호출해 DB 에 행을 남기는 점검 도구다.
운영에 두면 주소를 아는 누구나 열어서 운영 데이터를 만들 수 있다.

```bash
# scripts/lib.sh
DEV_ONLY_SERVICES="test"
```

`build.sh` 와 `deploy.sh` 가 `deployable_here()` 로 걸러낸다.
`service_exists()` 와 일부러 나눠 두었다 — 그쪽은 "구현됐는가", 이쪽은
"여기 올려도 되는가"를 본다. 하나로 합치면 prod 빌드에서
**"Dockerfile 없음"이라는 틀린 메시지**가 나와 한참 헤매게 된다.

`nginx/conf.d/app.conf` 에도 `/dev/test/` 만 있고 prod 경로는 없다.
즉 두 겹으로 막힌다 — 배포되지 않고, 배포돼도 라우팅되지 않는다.

`ENV_NAME` 이 정해지기 전(`changed-services.sh`)에는 통과시킨다.
그 단계는 환경을 모르고, 실제 차단은 `resolve_env` 이후에 일어난다.

### `/dev` 접두사와 쿠키 — 로컬에서는 안 보이는 문제

`location /dev/api/` 가 `/dev` 를 떼고 백엔드에 넘긴다. **백엔드는 자기가 `/dev`
아래 있다는 걸 모른다.** 그래서 `Set-Cookie` 의 `Path` 가 `/api/...` 로 나가는데,
브라우저가 보는 주소는 `/dev/api/...` 라 그 쿠키를 다시 보내지 않는다.

OAuth state 쿠키가 여기서 사라졌다.

```java
// SsafyOAuthController
private static final String COOKIE_PATH = "/api/auth/ssafy";
```

```
브라우저 → /dev/api/auth/ssafy/login     쿠키 Path=/api/auth/ssafy 로 저장
제공자   → /dev/api/auth/ssafy/callback   ← 이 경로에는 쿠키를 안 보낸다
백엔드   → cookieState = null → INVALID_OAUTH_STATE → 실패 URI(/dev/login)
```

**로컬에서는 재현되지 않는다.** 백엔드가 `localhost:8080/api/auth/ssafy/...` 라
경로가 그대로 맞기 때문이다. dev 배포에서만 나타난다.

nginx 가 되돌려 준다.

```nginx
proxy_cookie_path /api/auth /dev/api/auth;
```

refresh 쿠키(`refresh-path: /api/auth`)도 같은 범위라 한 줄로 둘 다 해결된다.
access 쿠키는 `Path=/` 라 해당 없고, CSRF 쿠키는 `CSRF_COOKIE_PATH=/dev` 로
이미 맞춰져 있으므로 **건드리면 안 된다** (`/dev` → `/dev/dev` 가 된다).

확인은 백엔드 로그로 한다. dev 는 DEBUG 라 그대로 보인다.

```bash
docker logs --tail 200 a302-dev-backend-1 | grep 'OAuth callback received'
#   cookieStatePresent=false  → 쿠키가 오지 않았다는 뜻
```

### dev·prod 가 한 도메인을 나눠 쓴다

access 쿠키는 `Path=/` 다. 경로로는 두 스택을 가를 수 없다.
이름까지 같으면 **dev 에 로그인하는 순간 prod 세션을 덮어쓴다.**

```yaml
# docker-compose.dev.yml
CSRF_COOKIE_NAME: AICC_DEV_XSRF_TOKEN
AUTH_ACCESS_COOKIE_NAME: AICC_DEV_ACCESS_TOKEN
AUTH_REFRESH_COOKIE_NAME: AICC_DEV_REFRESH_TOKEN
```

prod 는 기본값을 그대로 쓴다. 지금은 prod 앱이 배포된 적이 없어 드러나지 않지만
master 머지 직후 터질 자리였다.

### OAuth 로그인이 안 될 때

배포 스택에는 로컬 전용 로그인(`/api/auth/local/login`)이 없다. `@Profile("local")` 이라
`SPRING_PROFILES_ACTIVE=prod` 로 뜨는 dev·prod 어디에도 존재하지 않는다.
**실제 OAuth 만 쓸 수 있다.**

백엔드가 제공자마다 세 개씩, 모두 아홉 개를 요구한다.

```yaml
# application.yml
client-id:     ${SSAFY_CLIENT_ID:}                                    # 기본값이 빈 문자열
client-secret: ${SSAFY_CLIENT_SECRET:}
redirect-uri:  ${SSAFY_REDIRECT_URI:http://localhost:8080/...}        # 기본값이 localhost
```

2026-09-17까지 compose 는 `*_LOGIN_SUCCESS_URI` 만 넘기고 이 아홉 개를 하나도 주지 않았다.
그래서 배포 환경의 로그인은 **시작조차 되지 않았다.**

```java
// SsafyOAuthController
private void requireConfigured() {
    if (!properties.configured()) {
        throw new IllegalStateException("SSAFY OAuth credentials are not configured");
    }
}
```

`GET /api/auth/{provider}/login` 이 500 으로 끝난다. 제공자 화면까지 가지도 못한다.
**컨테이너는 healthy 하고 다른 API 도 전부 멀쩡하다.** 헬스체크로는 절대 잡히지 않는 종류다.

이제 compose 가 아홉 개를 모두 넘긴다. `.env` 에는 여섯 개만 채우면 된다 —
`redirect-uri` 는 `PUBLIC_BASE_URL` 에서 만든다.

```bash
SSAFY_CLIENT_ID=...
SSAFY_CLIENT_SECRET=...
GOOGLE_CLIENT_ID=...
GOOGLE_CLIENT_SECRET=...
KAKAO_CLIENT_ID=...
KAKAO_CLIENT_SECRET=...
```

손으로 여섯 줄을 적으면 dev 와 prod 중 한쪽이 반드시 어긋나기 때문이다.

| | redirect_uri |
| --- | --- |
| dev | `https://j15a302.p.ssafy.io/dev/api/auth/<제공자>/callback` |
| prod | `https://j15a302.p.ssafy.io/api/auth/<제공자>/callback` |

nginx 가 `/dev` 를 떼고 넘기므로 백엔드는 양쪽 모두 `/api/auth/...` 로 받는다.

**이 주소가 각 제공자 콘솔에도 똑같이 등록돼 있어야 한다.** 한 글자만 달라도
`redirect_uri_mismatch` 로 거부된다. 인프라 설정만으로 끝나지 않는 부분이다.

쓰지 않는 제공자는 비워 둔다. 그 제공자 로그인만 500 이 나고 나머지는 동작한다.
셋 다 비면 `validate_env` 가 경고한다(배포는 막지 않는다).

### GPU 작업 큐 — EC2 ↔ GPU 서버

이미지 생성·태깅은 EC2 가 아니라 교육망의 GPU 서버가 한다.
**EC2 → GPU 방향은 막혀 있다**(`Connection timed out` 실측). 그래서 HTTP 로 부르지 못하고
**GPU 가 EC2 의 큐에서 꺼내가는** 방향으로 붙는다.

```
[EC2]                                   [GPU 서버 · 주피터랩]
Spring ──발행──▶ gpu_queue ═══SSH 터널═══▶ worker.py
                                              │ 127.0.0.1:8000
                                              ▼ FastAPI (05_ML)
Spring ◀──소비── gpu_result_queue ◀═════════──┘
```

터널이 끊겨도 요청은 큐에 남는다. 생성이 8.6초라 이 완충이 중요하다.
계약 전문은 `05_ML/worker/README.md`, 서버 현황은 `gpu-worker-context.md` 에 있다.

#### 브로커는 왜 compose 로 옮겼나

2026-09-20 까지 **EC2 호스트에 직접 설치**(3.12.1)돼 있었고 저장소에는 기록이 없었다.
서버를 다시 세우면 통째로 사라지는 상태였다. 옮긴 이유는 두 가지다.

**① 백엔드가 닿지 못한다.** `application.yml` 의 기본값이 `RABBITMQ_HOST:localhost` 인데
컨테이너 안의 `localhost` 는 자기 자신이다. 호스트 브로커는 `127.0.0.1:5672` 에 묶여 있어
컨테이너에서 닿을 수 없다 — Verify 가 타임아웃 났던 것과 같은 함정이다.
서비스로 두면 `rabbitmq:5672` 로 붙는다.

**② 저장소가 정본이 된다.** 이미지·계정·권한·포트가 전부 파일에 남는다.

**터널 설정은 바꿀 필요가 없다.** dev 가 `127.0.0.1:5672` 를 그대로 차지한다.

| 스택 | AMQP | 관리 콘솔 | 작업 큐 | 결과 큐 |
| --- | --- | --- | --- | --- |
| dev | `127.0.0.1:5672` | `127.0.0.1:15672` | `gpu_queue` | `gpu_result_queue` |
| prod | `127.0.0.1:5673` | `127.0.0.1:15673` | `gpu_queue_prod` | `gpu_result_queue_prod` |

**큐 이름을 환경별로 갈라둔 이유**가 있다. GPU 서버가 하나뿐이라 언젠가 한 워커가
두 큐를 보게 되는데, 이름이 같으면 **dev 결과가 운영으로 배달된다.**

#### `hostname: rabbitmq` 를 빼면 안 된다

RabbitMQ 는 데이터 디렉터리를 노드 이름(`rabbit@<호스트명>`)으로 만든다.
컨테이너를 재생성할 때마다 호스트명이 바뀌면 **빈 노드로 새로 뜨고 큐가 사라진다.**
볼륨은 멀쩡한데 안 보이므로 원인을 찾기 어렵다.

#### GPU 워커 계정 — `amq.default` 함정

`rabbitmq-init` 이 `deploy.sh` 안에서 한 번 돈다 (`minio-init` 과 같은 방식).

```bash
rabbitmqctl set_permissions -p / gpuworker '^gpu_' '^(gpu_.*|amq[.]default)$' '^gpu_'
#                                            conf     write                    read
```

**write 를 `^gpu_` 로만 주면 발행이 전부 막힌다.** 기본 exchange 로 보낼 때 RabbitMQ 는
큐가 아니라 **`amq.default` exchange 의 write** 를 검사한다. 거부 메시지가
`write access to exchange 'amq.default' refused` 로 나와 큐 권한 문제로 오인하기 쉽다.
GPU 팀이 실제로 밟은 함정이라 compose 에 박아뒀다.

큐 선언은 여기서 하지 않는다. **Spring 이 한다.** 양쪽이 다른 인자로 선언하면
`406 PRECONDITION_FAILED` 가 나고 워커가 재접속 루프에 빠진다.

#### 헬스체크로는 안 잡히는 고장

브로커 컨테이너는 `running`, 백엔드는 `healthy` 인데 **소비자가 0이면 작업이 쌓이기만 한다.**
2026-09-19 에 GPU 서버가 컬링으로 죽은 것을 약 24시간 동안 아무도 몰랐다.

```bash
bash 06_Infra/scripts/queue-check.sh --env dev
```

종료 코드로 알린다 — `0` 정상 · `1` 끊김(소비자 0) · `2` 적체.
큐 이름은 백엔드 컨테이너의 환경변수에서 읽는다. 스크립트에 따로 적으면 반드시 갈라진다.

#### 호스트 브로커에서 옮길 때 (1회)

**두 브로커가 같은 포트를 쓸 수 없다.** 호스트 것을 먼저 내려야 컨테이너가 뜬다.
GPU 워커가 그동안 끊기므로 **GPU 쪽과 시간을 맞춰야 한다.**

```bash
# 1. 지금 큐에 뭐가 남아 있는지 본다. 결과 큐에 쌓인 건 BE 가 아직 안 읽은 것이다
sudo rabbitmqctl list_queues name messages consumers

# 2. 호스트 브로커를 내린다 (지우지 않는다 — 되돌릴 수 있어야 한다)
sudo systemctl stop rabbitmq-server
sudo systemctl disable rabbitmq-server

# 3. 컨테이너로 올린다. rabbitmq-init 이 gpuworker 계정을 만든다
bash ~/S15P21A302/06_Infra/scripts/deploy.sh --env dev --base

# 4. 확인
docker exec a302-dev-rabbitmq-1 rabbitmqctl list_users
ss -tlnp | grep 5672
```

```bash
# 5. **큐를 만든다.** 이 단계를 빠뜨리면 워커가 붙을 곳이 없다
U=$(grep '^RABBITMQ_USER=' /srv/a302/dev/.env | cut -d= -f2-)
P=$(grep '^RABBITMQ_PASSWORD=' /srv/a302/dev/.env | cut -d= -f2-)
for q in gpu_queue gpu_result_queue; do
  curl -fsS -u "$U:$P" -H 'content-type: application/json'     -X PUT "http://127.0.0.1:15672/api/queues/%2F/$q" -d '{"durable":true}'
done
```

**5번을 빠뜨리기 쉽다.** 계약상 큐의 소유자는 EC2 이고 Spring 이 선언하는데,
백엔드에 AMQP 가 들어오기 전이면 **아무도 만들지 않는다.** 워커는 설계상 만들지 않고
(`DECLARE_QUEUES=0`), 새 볼륨은 비어 있다. 2026-09-20 마이그레이션에서 실제로 여기서 막혔다.

`durable:true` 만 준다. 워커의 `queue_declare(durable=True)` 와 인자가 달라지면
`406 PRECONDITION_FAILED` 가 나고 재접속 루프가 영원히 돈다.

**큐에 쌓인 메시지는 따라오지 않는다.** 호스트 브로커의 mnesia 와 컨테이너 볼륨은 별개다.
되돌리려면 2번을 반대로 하면 된다 (`systemctl enable --now rabbitmq-server`).

#### 왕복이 됐는지 보는 법

```bash
bash 06_Infra/scripts/queue-check.sh --env dev
docker exec a302-dev-rabbitmq-1 rabbitmqctl list_connections user peer_host state
```

`gpu_queue` 소비자 1 이면 터널·인증·큐 바인딩이 전부 살아 있다는 뜻이다.
`peer_host` 는 `172.18.0.1`(도커 브리지 게이트웨이)로 보인다 — GPU 서버의 공인 IP 가 아니다.
SSH 터널이 EC2 호스트에서 끝나고, 호스트가 게시 포트로 컨테이너에 넘기기 때문이다.

결과 메시지는 소비하지 않고 들여다볼 수 있다.

```bash
curl -fsS -u "$U:$P" -H 'content-type: application/json'   -X POST http://127.0.0.1:15672/api/queues/%2F/gpu_result_queue/get   -d '{"count":5,"ackmode":"reject_requeue_true","encoding":"auto"}'
```

`reject_requeue_true` 라 읽고 다시 넣는다. **백엔드가 배포된 뒤에는 쓰지 않는다** —
BE 가 읽을 메시지를 가로챈다.

#### GPU 서버 쪽은 우리가 못 고친다

터널·워커·AI 서버는 전부 주피터랩 세션의 cgroup 안에 있고, JupyterHub 가 24시간 유휴로
판단하면 **cgroup 을 통째로 죽인다.** 워커가 아무리 바빠도 소용없다 — culler 는
프로세스가 아니라 jupyter 서버의 `last_activity` 만 본다.

`sudo` 도 `systemd` 도 `cron` 도 없어 자동 복구를 붙일 수 없고, 현재는 **사람의 일일 점검**으로
운용한다. 자세한 사고 기록·복구 절차·막힌 길은 `gpu-worker-context.md` 를 볼 것.

인프라가 할 수 있는 건 **끊긴 것을 빨리 아는 것**뿐이다. 그래서 `queue-check.sh` 가 있다.

### chain-listener 를 배포에 되돌렸다 (2026-09-21)

2026-09-16 에 `profiles: ["chain"]` 으로 배포에서 뺐던 것을 되돌렸다.

**뺀 이유는 코드가 아니라 `.env` 였다.** `ADMIN_PRIVATE_KEY` 가 `0xchange-me` 여서
리스너가 기동 중에 죽었고(`src/config.js` 의 `privateKey()` 가 `0x`+64자리 hex 를 요구한다),
Verify 가 실패해 **이 서비스 하나 때문에 전체가 롤백**됐다.
게다가 최초 배포라 되돌릴 이미지가 없어 죽은 컨테이너가 남았고,
`health-check.sh` 가 그걸 보고 **이후 배포까지 계속 막았다.**

키를 채운 뒤 `lib.sh` 의 `APP_SERVICES` 에는 다시 넣었는데 compose 의
`profiles` 줄만 남아 두 파일이 모순이었다. 그 상태로도 돌긴 했다 —
compose v2 는 **이름으로 직접 지정한 서비스의 profile 을 자동으로 켜고**,
`deploy.sh` 가 `up -d --no-deps chain-listener` 로 이름을 주기 때문이다.
하지만 `--base` 처럼 이름 없이 부르는 경로에서는 빠지고, compose 버전 동작에
기대는 것이라 조용히 달라질 수 있었다.

#### 같은 일이 다시 나지 않게

`validate_env` 가 두 가지를 본다. **컨테이너가 뜨기 전에 멈추므로 롤백이 없다.**

| 검사 | 왜 |
| --- | --- |
| `ADMIN_PRIVATE_KEY` 가 `0x`+64자리 hex | 틀리면 리스너가 기동 중 죽는다 |
| `CHAIN_RPC_WS` 호스트가 `ws.` | `rpc.` 는 201 만 돌려주고 업그레이드하지 않는다 |

두 번째는 특히 고약하다. **리스너는 정상으로 뜨고 헬스체크도 통과한다.**
이벤트가 안 오는 것으로만 드러나서 원인을 찾는 데 오래 걸린다.

#### prod 는 이번이 처음이다

dev 에서 며칠 돌았다고 prod 가 보장되지 않는다. `.env` 가 다르기 때문이다.
**`ADMIN_PRIVATE_KEY` 는 dev 와 달라야 한다** — 정산용 서버 지갑이다.

```bash
for e in dev prod; do
  echo "── $e"
  awk -F= '/^ADMIN_PRIVATE_KEY=/{print ($2 ~ /^0x[0-9a-fA-F]{64}$/) ? "  형식 OK" : "  ★ 형식 아님"}' /srv/a302/$e/.env
done
```

#### 인프라가 확인할 수 없는 것

릴레이어 주소에 `SeasonRegistry` 의 **`sealer` 권한**이 있어야 시즌 봉인이 된다.
없어도 리스너는 정상으로 뜨고, **실제 봉인 트랜잭션에서만 거부된다.**
주소는 기동 로그에 찍힌다.

```bash
docker logs a302-dev-chain-listener-1 | grep 릴레이어
```

체인 팀에 그 주소의 권한을 확인할 것.

### 체인 설정이 바뀌었을 때

`03_Chain` 이 배포 네트워크를 옮기거나 컨트랙트를 새로 배포하면
`/srv/a302/{dev,prod}/.env` 를 **사람이 직접** 고쳐야 한다. 파이프라인은 `.env` 를 건드리지 않는다.

```bash
nano /srv/a302/dev/.env
nano /srv/a302/prod/.env
```

| 키 | 값 | 비고 |
| --- | --- | --- |
| `BLOCKCHAIN_ENABLED` | `true` | Spring Backend의 listener/RPC 연동 활성화 |
| `WORK_REGISTRATION_ENABLED` | `true` | AI 승인 작품의 WorkRegistry 요청·제출·receipt 확정 활성화 |
| `CHAIN_RPC_URL` | `https://rpc.ssafy-blockchain.com` | 조회·재동기화·트랜잭션 전송 |
| `CHAIN_RPC_WS` | `wss://ws.ssafy-blockchain.com` | **호스트가 `ws.` 다.** `rpc.` 는 201 만 돌려준다 |
| `CHAIN_ID` | `31221` | 리스너가 `eth_chainId` 와 대조 |
| `CHAIN_CONFIRMATIONS` | `3` | Spring이 거래를 최종 확정하는 데 필요한 블록 수 |
| `CHAIN_RECEIPT_POLL_*` | `.env.example` 기본값 참조 | Spring의 receipt 조회 활성화·주기·배치 크기 |
| `VITE_CHAIN_ID` | `31221` | `CHAIN_ID` 와 같아야 한다 |
| `CONTRACT_*_ADDRESS` | `03_Chain/contracts/deployments/ssafy.json` 참조 | |

반영 방법이 키마다 다르다.

| 키 | 반영 |
| --- | --- |
| `BLOCKCHAIN_*`, `CHAIN_RPC_*`, `CHAIN_ID`, `CHAIN_CONFIRMATIONS`, `CHAIN_RECEIPT_POLL_*`, `CONTRACT_*` (backend·chain-listener) | 런타임 환경변수. **컨테이너 재생성으로 충분** |
| `VITE_*` (frontend) | **빌드 인자.** 이미지를 다시 구워야 반영된다 |

프론트는 `FORCE_ALL` 을 켜고 빌드하거나 `01_Frontend/**` 를 건드려야 재빌드된다.
`.env` 만 고치고 재배포하면 프론트는 **옛 값을 그대로 쓴 이미지가 계속 돈다.**

### 수동 클론 맞추기

`~/S15P21A302` 는 `deploy.sh --base` 나 `backup.sh` 를 손으로 돌릴 때 쓴다.
서버에서 파일을 직접 고친 적이 있으면 `git pull` 이 충돌한다.

```bash
cd ~/S15P21A302
git status --short          # 뭐가 남았는지 먼저 본다
git checkout -- 06_Infra/   # 직접 고친 흔적 폐기 (저장소 쪽이 최신일 때만)
git pull origin dev
```

---

### MSA 전환(6단계) — `STACK_MODE=msa`

`.env` 의 `STACK_MODE` 하나로 모놀리스(backend 하나)와 MSA 스택을 오간다. 기본은 `monolith` 다. `msa` 로 두면
`scripts/lib.sh` 가 `docker-compose.msa.yml`·`docker-compose.msa.<env>.yml` 을 붙인다.

| 구성 | 이미지·포트 | 한 곳에서만 도는 worker |
| --- | --- | --- |
| gateway(nginx) | `nginx:1.29-alpine`, 호스트 prod `127.0.0.1:8080`·dev `127.0.0.1:8081`(backend 자리를 이어받는다) | — |
| backend(app, 화면 조립만) | `a302/backend`, 호스트 포트 없음 | 없음(모두 끈다) |
| identity-service | `a302/identity-service`, 8081 | 가입 보상 relay·프로필 이벤트 relay·가입 보상 감시 |
| artwork-service | `a302/artwork-service`, 8082 | 작품 이벤트 relay·분석 worker·어휘 동기화·작품 등록 재확인·등록 확정 수신 |
| evaluation-service | `a302/evaluation-service`, 8083 | 보상 재전송 |
| blockchain-service | `a302/blockchain-service`, 8084, DB `blockchain-postgres` | 체인 제출(작품 등록·멘토링 지급·반환)·영수증 조회·등록 확정 전달 |
| studio-service | `a302/studio-service`, 8085 | GPU 결과 소비·리퍼·등록 재시도 |
| mentoring-service | `a302/mentoring-service`, 8086 | 멘토링 지급·반환 재확인 |

- **호스트 nginx 는 바꾸지 않는다.** `/api/`(prod)·`/dev/api/`(dev) 가 그대로 같은 포트로 가고, 그 포트에 gateway 가 있다.
  gateway 는 호스트 nginx 가 적은 `X-Forwarded-Proto`·`X-Forwarded-Prefix` 를 그대로 넘긴다. 경로 규칙의 정본은
  `02_Backend/infra/nginx/msa.conf` 이고 `deploy.sh` 가 `/srv/a302/<env>/gateway/` 로 복사한다.
- **migration 은 배포 전 단계다.** `deploy.sh` 가 서비스를 바꾸기 전에 `app-migrator`(app DB V1~) → `db-accounts`(서비스별
  계정·권한) → `blockchain-migrator`(Blockchain DB V1~) → `blockchain-db-account` 를 차례로 돌린다. 하나라도 실패하면 서비스는
  바뀌지 않는다. app·서비스는 런타임에 DDL 을 돌리지 않는다(`FLYWAY_ENABLED=false`, 런타임 계정에 DDL 권한 없음).
- **서비스 교체 순서**: db-migrator(태그만) → blockchain → identity → artwork → evaluation → studio → mentoring → backend →
  frontend·chain-listener·ml·test → gateway 재생성.
- **확인**: `health-check.sh` 가 업무 서비스는 컨테이너 안에서 `/actuator/health/readiness`, 사용자 경로는 gateway 의
  `/actuator/health/ready/<identity|artwork|evaluation|studio|mentoring|legacy-app>` 로 본다.
- **메모리**: JVM 이 서비스 수만큼 는다. 서비스 한 개 상한 dev 448M·prod 640M(`docker-compose.msa.<env>.yml`). dev·prod 를 한
  EC2 에 올리면 약 7GB 가 더 든다 — 켜기 전에 `free -h` 로 여유를 본다.

**첫 전환(모놀리스 → MSA)은 사람이 한 단계씩 한다.** 운영에서는 아직 실행하지 않았다. 로컬 리허설 결과는
`02_Backend/docs/features/msa-work-log.md` 「첫 전환 리허설」에 있다.

첫 전환과 그 뒤의 일반 배포는 실패했을 때 되돌리는 방법이 다르다.

- **첫 전환**: app DB migration 이 표를 `identity`·`artwork`·`evaluation`·`studio`·`mentoring` schema 로 옮긴다.
  - 전환 전 backend 는 V27 까지만 알고 `ddl-auto: validate` 로 뜬다. 그래서 migration 뒤 DB 에서는 뜨지 않는다
    (리허설: `Schema validation: missing table`).
  - 그러므로 **이미지 자동 롤백을 쓰지 않는다.** 확정 전이면 전진 수정하거나 전환 직전 백업을 복원한다. 확정 뒤에는 전진 수정만 한다.
- **일반 배포**(첫 전환을 확정한 뒤): 지금처럼 Jenkins 가 실패하면 직전 태그로 되돌린다.
  migration 은 확장만 한다. 이전 이미지가 새 schema 에서 떠야 한다.

`deploy.sh` 는 이 구분을 코드로 막는다. 이 막음은 **이 코드가 병합된 브랜치에서 돌 때만** 있다. 그래서 전환 창을 열기 전에 병합한다.

- **첫 전환 전 자동 배포 차단**: `.env` 가 `STACK_MODE=msa` 인데 `/srv/a302/<env>/.msa-active` 가 없으면 멈춘다.
  - 일반 배포와 `--base` 모두 멈추고, `--cutover` 를 줄 때만 진행한다.
  - 파일 동기화나 컨테이너 재생성 전에 멈추므로 롤백 지점도 없고, 떠 있던 모놀리스는 그대로다.
  - 이 때문에 병합 직후 Jenkins 빌드는 Deploy 단계에서 실패로 표시된다. 정상이다.
- **첫 전환의 롤백 거부**: `--cutover` 로 시작한 배포는 `--rollback` 이 이미지를 되돌리지 않고, 복구 방법만 알려 주고 멈춘다.
- **MSA 코드의 모놀리스 배포 차단**: `02_Backend/services` 가 있는 코드는 `STACK_MODE=monolith` 로 배포하지 않는다.
  이 코드의 backend 는 blockchain-service 없이는 체인 기능이 꺼지고, 모놀리스 설정으로 뜨면 기동하면서 migration 을 돌릴 수 있다.

**준비** — 서비스 영향 없음. 전환 전 모놀리스가 계속 돈다

1. `free -h` 로 여유 메모리를 본다. 서비스 6개가 는다.
2. `.env` 에 MSA 값을 채우고 `STACK_MODE=msa` 로 바꾼다.
   - 값: `AICC_SERVICE_INTERNAL_KEY`, 서비스별 DB 비밀번호 6개(`APP_RUNTIME_DB_PASSWORD` 포함), `BLOCKCHAIN_DB_OWNER_*`, `BLOCKCHAIN_RUNTIME_DB_PASSWORD`
   - 병합 전 코드의 `deploy.sh` 는 `STACK_MODE` 를 읽지 않으므로 모놀리스 배포는 이전과 같다.
3. **이 브랜치를 dev(prod 는 master)에 병합한다.**
   - Jenkins 는 이미지를 빌드하고 Deploy 에서 첫 전환 가드에 걸린다.
   - **`<T>` 는 반드시 수동 실행 `FORCE_ALL` 빌드의 태그다.** 9 는 서비스 10개 모두 `a302/<서비스>:<T>` 를 요구하는데, 병합 웹훅 빌드는 바뀐 서비스만 굽는다.
   - 그 빌드의 태그 `<T>` 와 `GIT_SHA` 를 적어 두고, `.tags` 의 `MIGRATOR_TAG` 에 `<T>` 를 넣는다.
   - 이제부터 전환 창까지 Jenkins 가 돌아도 가드에 걸려 아무것도 바꾸지 못한다.
4. 서버 작업 폴더(`~/S15P21A302`)를 **3 의 `GIT_SHA` 로 checkout** 한다(`git fetch && git checkout --detach <GIT_SHA>`). 아래 명령은 거기서 돌린다.
   그 사이 dev 가 앞서가도 스크립트·compose 정의가 `<T>` 이미지와 같은 코드가 된다.

**전환 창** — 사용자 API 가 멈춘다. 시작 전에 창 길이(예: 30분)와 되돌릴 판단 시점을 정해 둔다

5. `msa-cutover.sh --env dev freeze`
   - backend·chain-listener 를 멈춘다(Blockchain 쓰기 중지). 전환 전 모놀리스에서 DB 에 쓰는 것은 backend 하나이고, chain-listener 는 backend 로 확정 콜백을 보낸다.
   - 공용 DB 를 백업하고, 백업 경로와 해시, 전환 전 태그, 전환 전 compose 정의, 떠 있던 서비스를 `/srv/a302/dev/cutover/`(권한 700)에 적는다.
6. `msa-cutover.sh --env dev export`
   - 공용 DB 의 `blockchain_requests`·`blockchain_transaction_attempts` 를 CSV 로 뺀다(읽기 전용 스냅숏).
   - 원본 대조값(`source.txt`)을 남긴다: 건수, 최대 id, 상태별·종류별 건수, 진행 중 건수, tx_hash 있는 시도 수, 모든 열의 행 해시.
7. `msa-cutover.sh --env dev prepare`: Blockchain 전용 DB 를 띄우고 migration(V1~V5)과 런타임 계정을 만든다. blockchain-service 는 띄우지 않는다.
8. `msa-cutover.sh --env dev import`
   - CSV 를 넣고(빈 표에만 들어간다) 대상 대조값(`target.txt`)을 원본과 한 글자씩 비교한다.
   - 같으면 `verified`, 다르면 멈춘다.
9. 전환 배포:
   ```
   deploy.sh --env dev --cutover --tag <T> --services "db-migrator backend frontend chain-listener identity-service artwork-service evaluation-service blockchain-service studio-service mentoring-service"
   ```
   - 서비스 목록에 `db-migrator`·`backend`·`chain-listener`·업무 서비스 6개가 모두 있는지 먼저 본다. 빠지면 아무것도 바꾸지 않고 멈춘다.
   - 시작하기 전에 **재대조**한다. export 뒤 원본에 쓰기가 들어왔거나 대상이 바뀌었으면 아무것도 바꾸지 않고 멈춘다.
   - 그다음 `app-migrated` 표시 → app DB migration → 서비스 교체(blockchain → … → backend) → gateway 순으로 간다.
   - **쓰기 차단은 여기서 풀린다.** blockchain-service 가 뜨면 Blockchain 전용 DB 에 쓰고 이관한 요청을 체인에 이어서 보낸다.
     gateway 가 뜨면 사용자 요청이 들어온다. 원본 표(공용 DB 의 public)에는 이후 아무도 쓰지 않는다.
10. `health-check.sh --env dev`, `signup-reward-check.sh --env dev`, 브라우저로 로그인·투표·보상·멘토링·관리자 화면을 확인한다.
11. `deploy.sh --env dev --commit`: `.msa-active` 를 만든다. 이제부터 Jenkins 일반 배포가 돈다.

**실패했을 때 복구 기준**

| 실패한 곳 | 공용 DB | 할 일 | 잃는 것 |
|---|---|---|---|
| 5~8 (대조 불일치 포함) | 그대로(V27) | 대조가 틀렸으면 `msa-cutover.sh reset-target` → export 부터 다시. 전환을 포기하면 `.env` 를 `STACK_MODE=monolith` 로 바꾸고 `msa-cutover.sh abort` | 없음 |
| 9 의 재대조에서 멈춤 | 그대로 | 위와 같다(쓰기 차단이 샌 곳을 먼저 찾는다) | 없음 |
| 9 에서 migration 시작 뒤 ~ 10 (확정 전) | schema 이동(중간 실패 포함) | 이미지 롤백 금지(`--rollback` 이 거부). 설정·이미지 문제면 고쳐서 9 를 다시 돌린다(전진 수정). 창 안에 못 고치면 `.env` 를 `STACK_MODE=monolith` 로 바꾸고 `msa-cutover.sh restore --yes`: freeze 백업으로 공용 DB 를 다시 만들고 전환 전 모놀리스를 띄운다 | gateway 가 뜬 뒤 들어온 사용자 쓰기. blockchain-service 가 이관 뒤 한 일은 restore 가 대조해 바뀌었으면 멈춘다(컨테이너가 멈췄거나 지워졌어도 볼륨이 있으면 다시 띄워 대조한다) → `--discard-chain-progress` 로 진행하면 덤프(`blockchain-db-before-restore.sql.gz`)를 남기고, 복원 뒤 체인 결과와 공용 DB 요청 상태를 사람이 맞춘다(컨트랙트가 중복 지급은 거절한다) |
| 11 뒤 (확정) | MSA 로 운영 중 | **전진 수정만.** 스크립트는 확정 뒤 복원을 거부한다. 불가피하면 운영 책임자가 따로 판단한다 | — |
| 일반 배포(확정 뒤 Jenkins) | — | 실패하면 직전 태그로 자동 롤백. 롤백할 때 그 사이 schema 가 올라갔으면 경고한다 | — |

**되돌린 뒤(abort·restore)** `.env` 는 `STACK_MODE=monolith` 다. dev 에는 이미 MSA 코드가 병합돼 있으므로, 다시 전환하기 전까지
Jenkins 배포는 모두(프론트만 바뀐 푸시도) 「이 코드는 STACK_MODE=monolith 로 배포하지 않는다」로 실패한다. 모놀리스는 전환 전 이미지로
그대로 돈다. 원인을 고쳐 다시 전환하거나, 오래 걸리면 병합을 되돌린다(revert). 팀에 알린다.

`msa-cutover.sh --env dev status` 로 어느 단계까지 했는지 본다.
이관 CSV 와 덤프는 지갑·트랜잭션 데이터다. 작업 폴더(`cutover.done-*`·`cutover.aborted-*`·`cutover.restored-*`)에 남으니 확인이 끝나면 지운다.

`health-check.sh` 는 멈춘(exited) 앱 컨테이너도 실패로 본다. 일부러 멈춰 둔 서비스가 있으면 그 컨테이너를 지워야(`docker compose rm`) 배포 확인을 통과한다.

옛 표 삭제·소유자 계정 권한 회수·운영 비밀값 입력은 이 저장소에서 하지 않는다. 운영자가 전환을 확인한 뒤 따로 한다.

## 손으로 하는 작업

```bash
# 데이터 계층만 기동 (.env 검증용)
bash 06_Infra/scripts/deploy.sh --env dev --base

# 강제 롤백
bash 06_Infra/scripts/deploy.sh --env prod --rollback

# 상태 확인
bash 06_Infra/scripts/health-check.sh --env prod

# 백업 (cron 등록 권장)
bash 06_Infra/scripts/backup.sh --env prod --keep 7

# 스택 상태
docker compose -f /srv/a302/prod/docker-compose.yml \
               -f /srv/a302/prod/docker-compose.prod.yml \
               -p a302-prod ps
```

Jenkins 없이 급하게 배포해야 할 때:

```bash
cd ~/S15P21A302 && git pull
bash 06_Infra/scripts/build.sh  --env prod --tag manual-$(date +%s) --services "backend"
bash 06_Infra/scripts/deploy.sh --env prod --tag manual-... --services "backend"
```

---

## 앱 팀이 해야 할 일

각 서비스 디렉터리에 `Dockerfile` 을 추가하면 자동으로 파이프라인에 들어온다.

| 서비스 | 위치 | 요구사항 |
| --- | --- | --- |
| frontend | `01_Frontend/Dockerfile` | 빌드 인자 `BASE_PATH`, `VITE_API_BASE` 를 받을 것. 결과물을 nginx로 **80 포트**에 서빙 |
| backend | `02_Backend/Dockerfile` | **8080 포트**. `GET /actuator/health` 가 200 (actuator 는 nginx 로 외부에 열지 않는다) |
| ml | `05_ML/` | **배포하지 않는다.** 별도 호스트 예정. `pytest` 만 돈다 |
| chain-listener | `03_Chain/listener/Dockerfile` | 포트 없음 |
| test | `04_Test/Dockerfile` | **80 포트**. 정적 페이지. dev 만 |
| contracts | `03_Chain/contracts/` | **Dockerfile 을 만들지 않는다.** `npm test` 가 통과하면 된다 |

`.env` 를 이미지에 `COPY` 하지 않는다. 값은 compose가 환경변수로 주입한다.

프론트가 `/dev/` 서브경로에서 동작하려면 빌드 시 base를 `BASE_PATH` 로 잡아야 한다
(Vite면 `base: process.env.BASE_PATH`). 이걸 빼면 dev 환경이 흰 화면으로 뜬다.

---

## 장애 대응

기본 대응표는 [`.claude/CLAUDE.md`](.claude/CLAUDE.md) 를 본다. 여기는 CI/CD 관련만.

| 증상 | 원인 |
| --- | --- |
| 웹훅 200인데 빌드 안 뜸 | Job의 첫 빌드를 수동 실행하지 않았다. 트리거가 등록되지 않은 상태 |
| `docker: permission denied` | `DOCKER_GID` 불일치. Jenkins 이미지를 **재빌드**해야 한다 |
| `Cannot locate specified Dockerfile` | `/var/jenkins_home` 동일 경로 바인드 누락 |
| 배포는 됐는데 502 | 컨테이너는 떴지만 앱이 죽었다. `docker compose ... logs backend` |
| dev 화면이 흰색 | 프론트가 `BASE_PATH` 를 반영하지 않았다 |
| 롤백 후에도 이상 | `/srv/a302/<env>/.tags` 를 직접 고치고 `deploy.sh --env <env> --base` |
| 디스크 부족 | `docker image ls 'a302/*'` 로 오래된 태그 직접 정리 |

### nginx server_name 충돌

`app.conf` 를 반영했더니 이런 경고가 뜨면:

```
[warn] conflicting server name "j15a302.p.ssafy.io" on 0.0.0.0:443, ignored
```

`/etc/nginx/sites-enabled/default` 에 certbot 이 만들어 둔 같은 도메인 블록이 남아 있는 것이다.
Ubuntu 는 `conf.d/*` 를 먼저 읽으므로 지금은 우리 설정이 이기지만, **우연히 이기는 것뿐이다.**
certbot 이 갱신 때 무시되는 블록에 챌린지를 넣으면 90일 뒤 조용히 만료된다.

```bash
sudo cat /etc/nginx/sites-enabled/default      # 내용 확인
sudo rm /etc/nginx/sites-enabled/default       # 심볼릭 링크만 제거 (원본은 sites-available 에 남는다)
sudo nginx -t && sudo systemctl reload nginx
sudo certbot renew --dry-run                   # 갱신 경로가 안 깨졌는지 반드시 확인
```

되돌리려면 `sudo ln -s /etc/nginx/sites-available/default /etc/nginx/sites-enabled/default`.

충돌을 찾을 때 `grep -r` 로 `sites-enabled/` 를 뒤지면 **아무것도 안 나온다.**
그 안의 파일은 심볼릭 링크이고 `grep -r` 은 재귀 중 만난 링크를 따라가지 않는다. 원본을 봐야 한다.

```bash
sudo grep -rn "server_name" /etc/nginx/sites-available/ /etc/nginx/conf.d/
```
