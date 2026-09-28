# 시스템 아키텍처 (MSA)

2026-09-27 기준. dev·prod 둘 다 MSA 로 전환 완료된 상태를 그린 것이다.

정본은 코드다 — 값이 어긋나면 아래 파일을 믿는다.

| 그린 것 | 정본 |
| --- | --- |
| 공개 경로 | `06_Infra/nginx/conf.d/app.conf` |
| Gateway 경로 | `02_Backend/infra/nginx/msa.conf` |
| 서비스·포트·연결 | `06_Infra/docker-compose.msa.yml` |
| 큐 계약 | `02_Backend/docs/BE-QUEUE-CONTRACT.md` |
| 전환 절차 | `06_Infra/README.md` 「MSA 전환」 |

draw.io 로 열려면 같은 폴더의 `architecture.drawio` 를 쓴다.
draw.io 는 Mermaid 도 직접 읽는다 — **Extras → Edit Diagram** 에 아래 블록을 그대로 붙여 넣으면 된다.

---

## 1. 전체 시스템

한 대의 EC2(Lightsail) 위에 dev·prod 두 스택이 나란히 돈다. 외부에 열린 포트는 22·80·443 뿐이다.

```mermaid
flowchart TB
    subgraph client["사용자"]
        browser["브라우저<br/>React 19 + Vite"]
        mm["MetaMask<br/>개인키는 여기에만"]
    end

    subgraph ec2["EC2 (Lightsail) · 열린 포트 22 / 80 / 443"]
        hostnginx["호스트 nginx :443<br/>TLS 종단"]

        subgraph prod["a302-prod 스택"]
            pfe["frontend<br/>nginx :3000"]
            pgw["gateway<br/>nginx :8080"]
            psvc["업무 서비스 6 + backend"]
            pdata["postgres · blockchain-postgres<br/>redis · minio · rabbitmq"]
        end

        subgraph dev["a302-dev 스택"]
            dfe["frontend :3010"]
            dgw["gateway :8081"]
            dsvc["업무 서비스 6 + backend"]
            ddata["같은 구성"]
        end

        jenkins["Jenkins :9090"]
    end

    subgraph gpu["GPU 서버 (교육망 · 역방향 SSH 터널)"]
        worker["작업 워커<br/>큐 소비"]
        ai["AI 서버 :8000<br/>FastAPI"]
        sd["SDXL · Ollama · CLIP"]
    end

    subgraph ext["외부"]
        chain["SSAFY 체인 RPC<br/>rpc.ssafy-blockchain.com"]
        oauth["OAuth<br/>SSAFY · Google · Kakao"]
        gms["GMS 게이트웨이<br/>gms.ssafy.io → OpenAI"]
    end

    browser -->|"HTTPS"| hostnginx
    mm -->|"트랜잭션 직접 서명"| chain

    hostnginx -->|"/"| pfe
    hostnginx -->|"/api/"| pgw
    hostnginx -->|"/aicc-artworks/"| pdata
    hostnginx -->|"/dev/"| dfe
    hostnginx -->|"/dev/api/"| dgw
    hostnginx -->|"/jenkins/"| jenkins

    pgw --> psvc
    psvc --> pdata
    dgw --> dsvc
    dsvc --> ddata

    psvc -->|"OAuth"| oauth
    psvc -->|"ORACLE · SEALER"| chain

    worker <-->|"SSH 터널<br/>AMQP · S3"| pdata
    worker <-->|"SSH 터널"| ddata
    worker --> ai
    ai --> sd
    ai -->|"gms-image"| gms

    jenkins -.->|"빌드 · 배포"| prod
    jenkins -.-> dev
```

> **주의** — GPU 는 EC2 로 직접 HTTP 를 못 쏜다. 교육망이 막는다.
> 그래서 EC2 → GPU 도 HTTP 가 아니라 **큐**로 간다. 터널은 GPU 쪽에서 연다.

---

## 2. Gateway 경로 분배

`gateway` 는 전환 전 `backend` 가 쓰던 호스트 포트를 그대로 이어받았다.
**호스트 nginx 는 한 줄도 바뀌지 않았다.**

```mermaid
flowchart LR
    gw["gateway<br/>nginx"]

    id["identity-service<br/>:8081"]
    aw["artwork-service<br/>:8082"]
    ev["evaluation-service<br/>:8083"]
    st["studio-service<br/>:8085"]
    me["mentoring-service<br/>:8086"]
    app["backend (app)<br/>:8080 · 화면 조립"]
    bc["blockchain-service :8084<br/>Gateway 에 경로 없음"]

    gw -->|"/api/auth/**<br/>/api/users/me"| id
    gw -->|"/api/works/**<br/>/api/styles · /api/tags/**<br/>/api/admin/works/**<br/>/api/admin/ai/**"| aw
    gw -->|"/api/play/** · /api/rankings/**<br/>/api/seasons/** · /api/game/**<br/>/api/works/:id/rating<br/>/api/admin/rewards/**"| ev
    gw -->|"/api/studio/**<br/>/api/coach/**<br/>/api/tokens/balance"| st
    gw -->|"/api/mentors/**<br/>/api/mentorings/**<br/>/api/admin/mentorings/**"| me
    gw -->|"그 밖의 모든 것<br/>(관리자 · 프로필 · 토큰 내역 · 리포트)"| app

    style bc stroke-dasharray: 5 5
```

**`blockchain-service` 만 Gateway 에 경로가 없다.** 사용자 요청이 직접 닿지 않고 다른 서비스가 내부 API 로만 부른다.
`/internal/**` 은 Gateway 와 호스트 nginx 양쪽에서 막는다.

갈라지는 지점이 세 군데 있다. 경로가 겹쳐서 메서드·하위경로로 나눈다.

| 경로 | 가는 곳 |
| --- | --- |
| `GET /api/users/me/wallet` vs 그 외 메서드 | 메서드별로 갈린다 (`$users_me_wallet_upstream`) |
| `/api/studio/works/{id}/classification`·`submit` | **artwork-service** (나머지 `/api/studio/**` 는 studio) |
| `/api/users/me/works/{id}/report` | **backend** (나머지 `/api/users/me/works/**` 는 artwork) |

---

## 3. 서비스 사이 호출

전부 `/internal/v1/**` 이고 `X-Internal-Api-Key` 를 검사한다.
Gateway 와 호스트 nginx 양쪽이 `/internal/` 을 밖에서 못 들어오게 막는다.

```mermaid
flowchart TB
    app["backend (app)"]
    id["identity-service"]
    aw["artwork-service"]
    ev["evaluation-service"]
    bc["blockchain-service"]
    st["studio-service"]
    me["mentoring-service"]
    cl["chain-listener<br/>Node"]
    ml["ml (FastAPI)"]

    app -->|"화면 조립: 6개 전부 조회"| id
    app --> aw
    app --> ev
    app --> st
    app --> me
    app --> bc

    id -->|"프로필 이벤트 전달"| aw
    id --> ev
    id --> me
    id --> app

    aw -->|"작품 이벤트"| ev
    aw -->|"등록 제출"| bc
    aw -->|"/analyze · /vocabulary"| ml

    ev -->|"보상 지급 요청"| bc
    st -->|"작품 생성 · 기준 그림"| aw
    st -->|"소각 영수증 조회"| bc
    me -->|"예치 · 지급 · 반환"| bc

    cl -->|"이벤트 콜백"| bc
    bc -->|"트랜잭션 제출"| cl
```

**worker 는 한 곳에서만 돈다.** `backend` 의 worker 는 MSA 에서 전부 꺼져 있다.

| 서비스 | 도는 worker |
| --- | --- |
| identity | 가입 보상 relay · 프로필 이벤트 relay · 가입 보상 감시 |
| artwork | 작품 이벤트 relay · 분석 worker · 어휘 동기화 · 등록 재확인 · 등록 확정 수신 |
| evaluation | 보상 재전송 |
| blockchain | 체인 제출(등록·멘토링 지급·반환) · 영수증 조회 · 등록 확정 전달 |
| studio | GPU 결과 소비 · 홀드 리퍼 · 등록 재시도 |
| mentoring | 멘토링 지급·반환 재확인 |
| **backend** | **없음** |

---

## 4. 데이터 소유

서비스마다 **제한 계정**으로 자기 schema 에만 붙는다.
DDL 권한은 없다 (`FLYWAY_ENABLED=false`) — migration 은 배포 전 단계가 소유자 계정으로 돌린다.

```mermaid
flowchart LR
    subgraph pg["postgres · DB a302"]
        s_id["identity schema"]
        s_aw["artwork schema"]
        s_ev["evaluation schema"]
        s_st["studio schema"]
        s_me["mentoring schema"]
        s_pub["public<br/>user_profiles · identity_event_inbox"]
    end

    subgraph bpg["blockchain-postgres · DB blockchain"]
        s_bc["blockchain_requests<br/>blockchain_transaction_attempts"]
    end

    id["identity-service"] --> s_id
    aw["artwork-service"] --> s_aw
    ev["evaluation-service"] --> s_ev
    st["studio-service"] --> s_st
    me["mentoring-service"] --> s_me
    bc["blockchain-service"] --> s_bc
    app["backend (app)<br/>계정 aicc_app"] --> s_pub

    redis["redis<br/>세션 · 플레이 큐"]
    minio["minio<br/>버킷 aicc-artworks"]

    ev -.-> redis
    id -.-> redis
    aw -.-> minio
    st -.-> minio
```

**DB 에 쓰는 주체는 Spring 뿐이다.** Node(chain-listener)와 FastAPI(ml)는 PostgreSQL 에 직접 붙지 않는다.
Node 는 내부 REST 로 blockchain-service 에 넘긴다.

migration 순서는 `deploy.sh` 가 강제한다.

```
app-migrator (app DB V1~)
  → db-accounts (서비스별 계정·권한)
  → blockchain-migrator (Blockchain DB V1~)
  → blockchain-db-account
  → 서비스 교체
```

하나라도 실패하면 서비스는 바뀌지 않는다.

---

## 5. 이미지 생성 흐름

가장 길고, 구간이 많아 고장 지점을 찾기 어려운 경로다. **토큰 차감이 생성 뒤에 온다.**

```mermaid
sequenceDiagram
    autonumber
    participant B as 브라우저
    participant MM as MetaMask
    participant GW as gateway
    participant ST as studio-service
    participant MQ as RabbitMQ
    participant W as GPU 워커
    participant AI as GPU AI 서버
    participant G as GMS → OpenAI
    participant S3 as MinIO
    participant CH as SSAFY 체인

    B->>MM: 지갑 연결 · 체인 확인
    B->>GW: POST /api/studio/generate
    GW->>ST: 전달
    ST->>ST: 토큰 홀드 (DB, 체인 아님)
    ST->>MQ: image.generate 발행<br/>gpu_queue_prod
    MQ->>W: 소비
    W->>AI: POST /generate
    alt 모델이 gms-image
        AI->>G: POST /images/generations
        G-->>AI: 이미지
    else SDXL 계열
        AI->>AI: 로컬 GPU 추론
    end
    AI-->>W: 결과
    W->>S3: 이미지 업로드
    W->>MQ: gpu_result_queue_prod 회신
    MQ->>ST: 결과 수신
    ST-->>B: 폴링 응답 done
    B->>MM: CrewToken.spend() 서명
    MM->>CH: 트랜잭션
    B->>GW: POST /api/studio/jobs/{id}/settle
    GW->>ST: 홀드 → 확정 차감
```

**서명은 쓰는 쪽에만 붙는다.** 버는 쪽(활동 보상)은 오라클이 대신 호출한다.
가스 대납은 없다 — SSAFY 체인은 `gasPrice` 가 0 이라 대납할 것이 없다.

### 이 경로에서 자주 나오는 고장

| 증상 | 실제 원인 |
| --- | --- |
| 지갑 창이 안 열린다 | 생성이 먼저 실패했다. 지갑은 마지막 단계다 |
| `모르는 모델입니다 (가능: ...)` | **GPU 쪽** AI 서버 레지스트리가 구버전 |
| 목록에 뜨는데 생성만 실패 | `studio_models.is_active` 는 켰는데 GPU 에 가중치가 없다 |

모델 목록의 정본은 **`studio.studio_models` 표**다. `05_ML/generation/registry.py` 에만 더하면 화면에 안 나온다.

---

## 6. 배포

```mermaid
flowchart LR
    gl["GitLab"] -->|"push dev/master<br/>웹훅"| jk["Jenkins<br/>a302-deploy"]
    jk -->|"변경 감지 → 빌드"| img["이미지<br/>a302/*:&lt;env&gt;-&lt;빌드번호&gt;"]
    img --> dp["deploy.sh"]
    dp -->|"migration → 서비스 교체 → gateway"| stack["a302-dev / a302-prod"]
    dp -->|"실패 시"| rb["직전 태그로 롤백"]
    jk -->|"Verify"| hc["health-check.sh"]

    style rb stroke-dasharray: 5 5
```

- Job 은 **하나**다. 브랜치로 환경이 갈린다 — `dev` → `a302-dev`, `master` → `a302-prod`
- 도커 데몬이 하나라 동시 빌드를 막는다 (`disableConcurrentBuilds`)
- **첫 전환만 예외다.** `STACK_MODE=msa` 인데 `.msa-active` 가 없으면 `deploy.sh` 가 멈춘다.
  사람이 `--cutover` 로 한 번 돌려 `--commit` 해야 자동 배포가 산다
