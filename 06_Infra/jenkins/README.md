# Jenkins 설정 절차

컨테이너를 올린 뒤 **한 번만** 하는 작업이다. 순서를 지킬 것.

전체 흐름과 서버 사전 준비는 [../README.md](../README.md) 참고.

---

## 0. 왜 이런 구조인가

| 결정 | 이유 |
| --- | --- |
| Jenkins를 앱과 다른 compose 프로젝트에 둔다 | 같은 프로젝트면 `compose up` 이 Jenkins도 재생성해서, **배포를 실행 중인 빌드가 자기 자신에 의해 죽는다** |
| DooD (호스트 소켓) — dind 아님 | dind는 특권 컨테이너가 필요하고 이미지 캐시가 이중으로 쌓인다. 306GB뿐인 디스크에 부담 |
| `/var/jenkins_home` 을 **동일 경로**로 바인드 | `docker build` 는 컨테이너가 아니라 **호스트 데몬**이 실행한다. 경로가 다르면 빌드 컨텍스트를 못 찾는다 |
| 포트 9090 | Jenkins와 Spring Boot가 둘 다 기본 8080이다 |
| Job이 하나뿐 | 파이프라인 정의가 두 벌이면 반드시 한쪽만 고쳐지고 갈라진다 |

---

## 1. 컨테이너 기동

```bash
cd 06_Infra

# DOCKER_GID 가 .env 에 있어야 한다 (bootstrap.sh 가 채운다)
grep DOCKER_GID .env || echo "DOCKER_GID=$(getent group docker | cut -d: -f3)" >> .env

docker compose -f docker-compose.infra.yml -p a302-infra up -d --build
docker compose -f docker-compose.infra.yml -p a302-infra logs -f jenkins
```

초기 비밀번호:

```bash
docker exec a302-jenkins cat /var/jenkins_home/secrets/initialAdminPassword
```

접속: <https://j15a302.p.ssafy.io/jenkins/>

> 화면이 깨지고 CSS가 안 먹으면 `--prefix=/jenkins` 가 빠진 것이다.
> `docker exec a302-jenkins printenv JENKINS_OPTS` 로 확인한다.

초기 설정에서 **"Select plugins to install" → "None"** 을 고른다.
플러그인은 이미 이미지에 구워져 있다 ([plugins.txt](plugins.txt)).

### 도커 접근 확인 — 여기서 막히면 그 뒤가 전부 안 된다

```bash
docker exec a302-jenkins docker ps
```

`permission denied` 가 나면 `DOCKER_GID` 가 틀린 것이다.
호스트에서 다시 확인하고 **이미지를 다시 빌드**해야 한다 (빌드 인자라 재시작만으론 안 바뀐다).

```bash
getent group docker | cut -d: -f3
docker compose -f docker-compose.infra.yml -p a302-infra up -d --build --force-recreate
```

---

## 2. Credentials 등록

`Jenkins 관리 → Credentials → System → Global credentials` 에서 3개를 만든다.
**ID를 정확히 맞춰야 한다.** Jenkinsfile이 이 문자열로 찾는다.

| ID | 종류 | 내용 |
| --- | --- | --- |
| `gitlab-credentials` | Username with password | GitLab 계정 ID + **Personal Access Token**(비밀번호 아님) |
| `gitlab-webhook-token` | Secret text | 아무 랜덤 문자열. GitLab 웹훅 URL에도 같은 값을 넣는다 |
| `mattermost-webhook` | Secret text | 메타모스트 Incoming Webhook URL 전체 (`https://meeting.ssafy.com/hooks/...`) |

**웹훅 URL 은 저장소에 두지 않는다.** 그 주소를 아는 사람은 누구나 채널에 글을 쓸 수 있다.
`Jenkinsfile.queue-watch` 는 `credentialsId: 'mattermost-webhook'` 으로만 참조한다.

GitLab Personal Access Token은 `lab.ssafy.com → 우측 상단 프로필 → Preferences →
Access Tokens` 에서 만든다. 스코프는 **`read_repository`** 면 충분하다.
`api` 는 주지 않는다 — 파이프라인은 저장소를 읽기만 한다.

웹훅 토큰 생성:

```bash
openssl rand -hex 24
```

---

## 3. Job 생성 — `a302-deploy`

`새로운 Item → Pipeline`, 이름 `a302-deploy`.

**General**

- [x] 이 빌드는 매개변수가 있습니다 → 저장 후 Jenkinsfile이 자동으로 채운다.
      처음에는 비워두고 저장한 뒤 한 번 실행하면 파라미터가 생긴다.

**Pipeline**

| 항목 | 값 |
| --- | --- |
| Definition | `Pipeline script from SCM` |
| SCM | `Git` |
| Repository URL | `https://lab.ssafy.com/s15-blockchain-pred-sub1/S15P21A302.git` |
| Credentials | `gitlab-credentials` |
| Branch Specifier | `*/dev` |
| Script Path | `06_Infra/Jenkinsfile` |
| Lightweight checkout | **해제** |

> Branch Specifier가 `*/dev` 인 이유: 이건 **Jenkinsfile을 어디서 읽을지**만
> 정한다. 실제로 배포할 브랜치는 파이프라인의 Checkout 스테이지가 웹훅의
> `ref` 를 보고 다시 결정한다. `dev` 를 기준 브랜치로 두면 파이프라인 변경을
> master에 머지하기 전에 먼저 검증할 수 있다.

저장한 뒤 **"지금 빌드" 를 한 번 눌러야 한다.**
Declarative Pipeline의 `triggers { }` 블록은 첫 빌드가 돌아야 등록된다.
이걸 빼먹으면 웹훅을 아무리 쏴도 아무 일도 일어나지 않는다.

첫 빌드는 `.env` 나 배포 디렉터리가 없어서 실패할 수 있다. 정상이다.
목적은 트리거 등록이다.

---

## 3-2. Job 생성 — `a302-queue-watch`

GPU 작업 큐가 끊겼는지 15분마다 본다. **배포 Job 과 반드시 따로 만든다** —
한 Job 에 넣으면 `disableConcurrentBuilds()` 때문에 배포가 감시를 기다리거나 그 반대가 된다.

`새 Item → Pipeline` 으로 만들고 아래만 바꾼다.

| 항목 | 값 |
| --- | --- |
| Definition | Pipeline script from SCM |
| SCM | Git · 저장소 URL · Credentials `gitlab-credentials` |
| Branch | `*/dev` |
| Script Path | **`06_Infra/Jenkinsfile.queue-watch`** |

빌드 트리거는 **건드리지 않는다.** `cron('H/15 * * * *')` 이 파이프라인 안에 있다.
Jenkins 는 파이프라인의 `triggers` 를 **한 번 실행한 뒤에** 등록하므로,
만들고 나서 `지금 빌드` 를 한 번 눌러야 주기 실행이 시작된다.

### 무엇을 보나

```bash
bash 06_Infra/scripts/queue-check.sh --env dev
```

읽기 전용이다. `list_queues` 로 소비자 수와 적체만 조회하고 메시지를 건드리지 않는다.

| 종료코드 | 빌드 | 뜻 |
| --- | --- | --- |
| 0 | 파랑 | 양쪽 다 연결됨 |
| 1 | **빨강** | 소비자 0 — GPU 쪽이 죽었다 |
| 2 | 노랑 | 적체 50건 초과 — 소비는 되는데 못 따라간다 |

빨강과 노랑을 나눈 이유가 있다. **대응이 다르다** — 빨강은 터널·워커를 살려야 하고,
노랑은 GPU 한 장으로 순차 처리하는 구조상 일시적 몰림일 수 있다.

### 알림은 상태가 바뀔 때만 간다

15분마다 보내면 하루 96번이고, 그러면 곧 아무도 보지 않는다.
직전 빌드 결과와 다를 때만 메타모스트로 보낸다.

### 이 Job 이 하지 않는 것

**고쳐주지 않는다.** GPU 서버의 JupyterHub idle-culler 는 24시간 유휴면 cgroup 을
통째로 죽이는데, 그쪽은 `sudo`·`systemd`·`cron` 이 전부 막혀 있어 인프라가 손댈 수 없다
(`06_Infra/gpu-worker-context.md`).

2026-09-19 에 그 일이 났고 **약 24시간 동안 아무도 몰랐다.** 이 Job 은 그 간격을
15분으로 줄인다. 그게 전부이고, 그게 필요했던 것이다.

### prod 는 아직 보지 않는다

앱도 GPU 터널도 없어 **소비자가 항상 0** 이다. 지금 감시하면 매번 빨간불이 되고,
그러면 아무도 이 Job 을 믿지 않게 된다. master 배포 후 `WATCH_ENV` 를 늘린다.

---

## 3-3. Job 생성 — `a302-signup-reward-watch`

가입 보상이 10분 넘게 전달되지 않는지 5분마다 본다(MSA 6단계 정책 10). 배포·큐 감시 Job 과 **따로 만든다.**
환경마다 Job 을 하나씩 둔다 — 주기 실행은 매개변수 기본값(`WATCH_ENV=dev`)으로 돌므로, prod Job 은 `WATCH_ENV` 의
기본값을 `prod` 로 바꿔 만든다(Job 설정 → 매개변수).

| 항목 | 값 |
| --- | --- |
| Definition | Pipeline script from SCM |
| SCM | Git · 저장소 URL · Credentials `gitlab-credentials` |
| Branch | `*/dev`(dev 감시) · `*/master`(prod 감시) |
| Script Path | **`06_Infra/Jenkinsfile.signup-reward-watch`** |

만들고 나서 `지금 빌드` 를 한 번 눌러야 `cron('H/5 * * * *')` 이 등록된다.

### 무엇을 보나

```bash
bash 06_Infra/scripts/signup-reward-check.sh --env dev
```

identity-service 컨테이너 안에서 감시 API(`GET /internal/v1/ops/signup-rewards/overdue`)를 부른다. 키·포트는 컨테이너
환경변수를 쓰고 저장소에 적지 않는다. 읽기 전용이다.

| 종료코드 | 빌드 | 뜻 |
| --- | --- | --- |
| 0 | 파랑 | 10분 넘게 PENDING 인 가입 보상 없음 |
| 1 | **빨강** | 10분 넘게 PENDING 인 가입 보상이 있다 — relay·Blockchain Service·RPC 가 막혔다 |
| 3 | 노랑 | 확인할 수 없다 — identity-service 가 없거나 감시 API 가 응답하지 않는다 |

알림은 상태가 바뀔 때만 간다. 빨강 → 파랑으로 돌아오면 「복구」 알림이 한 번 간다 — 이것으로 해소를 확인한다.
identity-service 로그에도 같은 전환이 `SIGNUP_REWARD_PENDING_OVERDUE`·`SIGNUP_REWARD_PENDING_RECOVERED` 로 남는다.

## 4. GitLab 웹훅 등록

GitLab 저장소 → `Settings → Webhooks → Add new webhook`

| 항목 | 값 |
| --- | --- |
| URL | `https://j15a302.p.ssafy.io/jenkins/generic-webhook-trigger/invoke?token=<2단계에서 만든 토큰>` |
| Secret token | 비워둔다 (토큰은 URL 쿼리로 전달된다) |
| Trigger | **Push events** 만 체크 |
| Branch filter | 비워둔다 |
| SSL verification | 켠다 |

### Trigger를 Push로 두는 이유

Merge request events 로 잡으면 "MR이 열렸을 때"도 발동한다. 우리가 원하는 건
**머지가 실제로 완료돼 dev/master의 커밋이 움직인 순간**이다. 머지가 끝나면
대상 브랜치에 push 이벤트가 발생하므로 push 하나면 충분하다.

### Branch filter를 비우는 이유

Jenkinsfile의 `regexpFilterExpression` 이 `^push/refs/heads/(dev|master)$` 로
이미 거른다. GitLab 쪽에도 같은 규칙을 두면 규칙이 두 군데가 되고,
브랜치를 추가할 때 한쪽만 고쳐진다.

### 확인

`Test → Push events` 를 누른다. **HTTP 200** 이 떠야 한다.

| 응답 | 원인 |
| --- | --- |
| 200 + `triggered: true` | 정상 |
| 200 + `triggered: false` | 정규식에 걸렸다. 테스트 이벤트의 ref가 dev/master가 아니면 정상 동작이다 |
| 403 | 토큰이 틀렸다. Credentials 값과 URL의 `token=` 을 대조한다 |
| 404 | Job의 첫 빌드를 아직 안 돌렸다. 3단계 마지막을 다시 볼 것 |
| 502 | Jenkins 컨테이너가 죽었다. `docker logs a302-jenkins` |

---

## 5. 동작 확인

```bash
# dev 브랜치에 아무거나 머지하고
git switch dev && git commit --allow-empty -m "chore: CI 확인" && git push origin dev
```

Jenkins에 `#N dev (dev)` 빌드가 뜨면 성공이다.

배포 결과 확인:

```bash
docker compose -f /srv/a302/dev/docker-compose.yml \
  -f /srv/a302/dev/docker-compose.dev.yml -p a302-dev ps
cat /srv/a302/dev/.tags
```

---

## 자주 막히는 곳

| 증상 | 원인 |
| --- | --- |
| `docker: permission denied` | `DOCKER_GID` 불일치. 이미지를 **재빌드**해야 한다 |
| `Cannot locate specified Dockerfile` | `/var/jenkins_home` 동일 경로 바인드가 빠졌다 |
| 웹훅 200인데 빌드 안 뜸 | Job의 첫 빌드를 수동 실행하지 않아 트리거 미등록 |
| `.env` 없음 에러 | `bootstrap.sh` 미실행, 또는 `/srv/a302` 소유권이 uid 1000이 아님 |
| 빌드는 되는데 배포에서 이미지 못 찾음 | `--tag` 값이 Build/Deploy 간 다르다. Jenkinsfile의 `IMAGE_TAG` 확인 |
| 디스크가 계속 참 | `docker image prune -f` 는 dangling만 지운다. 오래된 태그는 `docker image ls 'a302/*'` 로 직접 정리 |

## 백업 대상

`/var/jenkins_home` 은 호스트 바인드라 컨테이너를 지워도 남는다.
다만 **디스크가 죽으면 같이 죽는다.** Job 설정과 Credentials는 여기 있다.

```bash
sudo tar czf ~/jenkins-home-$(date +%F).tar.gz \
    -C /var/jenkins_home jobs credentials.xml secrets config.xml
```
