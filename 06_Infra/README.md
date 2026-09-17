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
├── Jenkinsfile                  dev·master 공용 파이프라인
├── .env.example                 시크릿 키 목록 (실제 값은 서버에만)
├── jenkins/
│   ├── Dockerfile               Jenkins + docker CLI + compose
│   ├── plugins.txt              이미지에 굽는 플러그인 목록
│   ├── casc/jenkins.yaml        전역 설정 (JCasC)
│   └── README.md                Job·웹훅 설정 절차
├── nginx/conf.d/app.conf        호스트 nginx 설정 사본
├── postgres/init/README.md      비워둔다. 스키마는 02_Backend 의 Flyway 가 관리
└── scripts/
    ├── lib.sh                   공통 함수. 서비스↔디렉터리 대응의 유일한 출처
    ├── bootstrap.sh             서버 최초 1회 세팅
    ├── changed-services.sh      다시 빌드할 서비스 판별
    ├── build.sh                 이미지 빌드
    ├── test.sh                  서비스별 테스트
    ├── deploy.sh                배포 / 롤백 / 확정
    ├── health-check.sh          응답 확인
    └── backup.sh                DB·MinIO 백업
```

### 서버에만 있는 것 (저장소에 없다)

```
/srv/a302/{dev,prod}/
├── .env            시크릿. 사람이 채운다
├── .tags           현재 서비스별 이미지 태그
├── .deploy-state   진행 중인 배포의 롤백 지점. 성공하면 사라진다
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
| **`05_ML/**`** | **테스트만** — 배포하지 않는다 |
| **`03_Chain/contracts/**`** | **테스트만** — 배포하지 않는다 |
| `06_Infra/docker-compose*`, `06_Infra/Jenkinsfile` | 전부 |
| 그 외 (문서 등) | 없음 — 배포도 하지 않는다 |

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
