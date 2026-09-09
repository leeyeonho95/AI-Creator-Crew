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
