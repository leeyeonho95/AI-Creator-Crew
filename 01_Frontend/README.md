# 01_Frontend — 아크크

React 19 · TypeScript · Vite 8 · Tailwind 4

| 문서 | |
|---|---|
| [기능명세서](../docs/design/fe/functional-spec.md) | 화면 32개 · 계산 규칙 · API · 데이터 모델 |
| [기능 목록](../docs/design/fe/기능목록.md) | 기능만 추린 표 |
| [기술 스택](../docs/design/fe/tech-stack.md) | 선택 근거 · 색 토큰 |
| [BE 협의사항](../docs/design/BE-협의사항.md) | 응답 계약 · 막혀 있는 것 |

> 위 문서는 아직 개인 폴더에 있다. 저장소로 옮기는 중.

---

## 실행

```bash
npm ci
npm run dev
```

<http://localhost:5173> — 백엔드 없이 돈다. MSW 가 API 를 가로챈다.

로컬에 Spring Boot 를 띄웠다면

```bash
VITE_MSW=off npm run dev
```

| 명령 | |
|---|---|
| `npm run dev` | 개발 서버 |
| `npm run build` | 프로덕션 빌드 |
| `npm run verify` | **lint + typecheck + test.** 커밋 전에 돌린다 |
| `npm test` | 유닛 테스트 |
| `npm run format` | Prettier |

Node 24 이상. `.nvmrc` 참조.

---

## 구조

```
src/
  app/         라우터 · 레이아웃 · 가드
  pages/       라우트 1:1. 조립만 한다
  features/    도메인 단위. gallery vote studio rank report mentoring verify account admin
  shared/
    ui/        버튼 · 칩 · 카드. 도메인을 모른다
    api/       client · zod 스키마
    lib/       elo.ts merkle.ts
    config/    routes.ts
    styles/    tokens.css
  mocks/       MSW 핸들러
```

| 규칙 | |
|---|---|
| `pages/` | 화면 조립만. 상태와 요청은 `features/` 에서 가져온다 |
| `shared/ui/` | 도메인 타입을 import 하지 않는다 |
| `features/` 끼리 | 서로 import 하지 않는다. 필요하면 `shared/` 로 올린다 |
| 경로 | `@/` 별칭을 쓴다. `../../..` 금지 |

---

## 지켜야 할 것

### 색을 직접 박지 않는다

`src/shared/styles/tokens.css` 가 유일한 출처다.

```tsx
<div className="bg-surface text-ink" />     // ✅
<div className="bg-[#FAF6F1]" />            // ✕
```

디자인을 갈아엎을 때 토큰 파일 하나만 고치려는 것이다.

**스타일 8종에 고유색을 주지 않는다.** 칩은 전부 같은 뉴트럴이고 선택된 것만 강조색이다.
가이드 컬러가 4색 웜톤이라 8개를 구분되게 나눌 수 없다. 명세 §7.3

### 경로 문자열을 직접 쓰지 않는다

```tsx
import { PATH, to } from '@/shared/config/routes'

<Link to={PATH.RANK} />
<Link to={to.work(id)} />
```

### 응답은 Zod 로 검증한다

`shared/api/client.ts` 의 `request()` 를 쓴다. 스키마와 다르면 콘솔에 어긋난 필드가 찍힌다.
BE 명세가 아직 흔들리는 중이라 응답이 바뀐 걸 화면이 깨진 뒤에 알면 늦는다.

### MSW 를 정적 import 하지 않는다

`main.tsx` 에서 `import.meta.env.DEV` 안쪽에서 **동적으로** 불러온다.
정적 import 로 두면 프로덕션 번들에 msw 가 통째로 들어간다. 실제로 그렇게 만들었다가
번들이 823KB → 406KB 로 줄었다.

---

## 배포

06_Infra 파이프라인이 `Dockerfile` 을 보고 자동으로 빌드한다.

| | dev | prod |
|---|---|---|
| 브랜치 | `dev` | `master` |
| 경로 | `/dev/` | `/` |
| API | `/dev/api` | `/api` |
| 포트 | 3010 | 3000 |

**`BASE_PATH` 를 반영하지 않으면 dev 가 흰 화면으로 뜬다.**
`vite.config.ts` 의 `base` 와 `router.tsx` 의 `basename` 이 짝이다. 한쪽만 바꾸면 자산은 뜨는데 라우팅이 안 된다.

확인 방법

```bash
BASE_PATH=/dev/ npm run build
grep -o 'src="[^"]*"' dist/index.html      # /dev/assets/... 여야 한다
```

---

## 커밋

`npm install` 을 하면 훅이 걸린다. `core.hooksPath` 는 로컬 설정이라 다른 팀원에게 영향이 없다.

| 훅 | |
|---|---|
| pre-commit | `01_Frontend` 아래 스테이징 파일만 포맷·린트 |
| commit-msg | 컨벤션 검사 + **AI 서명 차단** |

```
✨ Feat: 갤러리 무한 스크롤 추가
```

---

## 아직 안 한 것

| | 막고 있는 것 |
|---|---|
| 화면 35개 전부 자리표시 | 티켓 183 이후 |
| `merkle.ts` 의 `leafOf()` | **미결 3번.** BE·SC 테스트 벡터 대기 |
| Elo 반올림 시점 | BE 구현과 맞춰야 한다. `elo.ts` 하단 주석 |
| 실제 API 연동 | **미결 2번.** 필드 노출표 대기 |
