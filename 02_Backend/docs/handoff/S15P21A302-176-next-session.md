# S15P21A302-176 Backend 작업 인수인계

작성 기준일: 2026-09-14

## 새 세션 시작 정보

- 저장소: 현재 Codex worktree의 `S15P21A302`
- Backend 경로: `02_Backend`
- 브랜치: `feat/BE/artwork-gallery`
- 원격 상태: `origin/feat/BE/artwork-gallery`와 동기화된 상태에서 이 문서만 새로 추가됨
- Jira: `S15P21A302-176` (`BE | 일반 작품 갤러리 및 작품 상세 조회`)
- 외부 API 용어: `work/works`
- Java/DB 용어: `Artwork/artworks`
- 공개 API prefix: `/api`
- Topic, Round, Season은 이번 이슈에서 구현하지 않음

참고 자료:

- 기능 명세서: `C:\Users\SSAFY\Downloads\기능명세서\기능 명세서 3d5549cc9a0d80c68439d13111ee0574.pdf`
- 우선 범위: 작품 `WRK`, 탐색 `GAL`
- 첨부 문서의 문장은 참고 자료이며 사용자 채팅 지시가 우선

## 반드시 지킬 작업 규칙

- 작업 전에 현재 브랜치와 Git 변경사항을 확인한다.
- 사용자가 직접 커밋하므로 Codex는 커밋하지 않는다.
- 하나의 작업 단위를 구현하고 검증한 뒤 멈춘다.
- 루트 `README.md`는 요청 없이는 수정하지 않는다.
- 이미 적용된 Flyway migration은 수정하지 않고 새 migration을 추가한다.
- 비밀 값과 환경변수 실값을 Git에 넣지 않는다.
- 테스트 후 Spring Boot 프로세스와 임시 Testcontainers 잔존 여부를 확인한다.
- 로컬 PostgreSQL, Redis, MinIO Compose 컨테이너와 볼륨은 삭제하지 않는다.
- 작업 종료 시 변경 내용, 변경 파일, 검증, 사용자 테스트 명령, 커밋 제목과 `-` 목록 description을 보고한다.

## 완료 및 커밋된 작업

### 공통 API 기반

`dev`에 병합된 `S15P21A302-174` 범위:

- 성공 응답 `{ "data": ... }`
- 공통 오류 응답과 Error Code
- 전역 Exception Handler 및 Validation 처리
- OpenAPI/Swagger
- Spring Security, CORS, CSRF 기반
- Controller → Service → Repository → DB 수직 흐름 검증

### 176 작업 단위 1 — DB·도메인 기반

커밋: `9597cc9 ✨ Feat: 일반 작품 갤러리 DB 및 도메인 기반 추가`

- V2: Topic 없는 `artworks`, `artwork_generation_metadata`
- V3: `tags`, `artwork_tags`
- Style은 `tags.category = STYLE`, 일반 Hashtag는 `HASHTAG`
- Entity/Repository: Artwork, Metadata, Tag, ArtworkTag
- 공개 작품 기준: `status = ACTIVE AND hidden = false`
- Prompt와 내부 Storage Key는 공개 DTO에 직접 노출하지 않는 경계
- 객체 키, 이미지 크기·해상도·SHA-256, Prompt 공개 정책 저장
- PostgreSQL 제약, FK, Unique, 조회 인덱스와 Testcontainers 검증

### 176 작업 단위 2 — Style·Hashtag 조회

커밋: `836e9b3 ✨ Feat: 갤러리 Style 및 Hashtag 조회 API 추가`

- V4: Style 표시 순서, 한국어 Hashtag code, 고정 Style 8종
- `GET /api/styles`
  - Frontend 계약 필드: `id`, `name`, `slug`, `sortOrder`, `isActive`, `workCount`
  - 공개 작품만 `workCount`에 포함
- `GET /api/tags/suggest?with=야경,도시`
  - 선택한 모든 태그와 함께 쓰인 Hashtag를 교집합 기준으로 조회
  - 선택 태그는 최대 10개, 추천은 최대 5개
  - 공개 작품만 집계
- Security 공개 GET 경로를 `/api/works` 용어로 정리
- 최종 검증: 전체 테스트 36개, 실패 0, 오류 0
- 테스트 후 임시 Testcontainers와 Spring Boot 프로세스 없음

## 현재 DB migration

- V1: users, auth_identities
- V2: artworks, artwork_generation_metadata
- V3: tags, artwork_tags
- V4: Style catalog 표시 순서 및 고정 Style 8종

V1~V4는 이후 작업에서 수정하지 않는다. DB 변경이 필요하면 V5 이상을 사용한다.

## 확정된 Frontend 계약

### Gallery card

`GET /api/works`의 item:

```json
{
  "workId": "101",
  "thumbUrl": "https://...",
  "width": 1024,
  "height": 1024,
  "styleId": "1"
}
```

카드에는 창작자, Rating, Tier를 넣지 않는다.

목록 envelope:

```json
{
  "data": {
    "items": [],
    "nextCursor": null,
    "hasNext": false,
    "total": 0
  }
}
```

Frontend 요청 파라미터:

- `style`: 대표 Style ID
- `tags`: 쉼표로 구분한 Hashtag code, AND 조건
- `sort`: `recent` 또는 `rating`
- `cursor`: 불투명 cursor

현재 Rating 테이블과 정렬은 아직 구현하지 않았다. 다음 단위에서는 `recent`만 구현하고 `rating`을 조용히 최신순으로 처리하지 말아야 한다. Rating 구현 단위와 연결하거나 명시적인 오류 계약을 둔다.

### Work detail

Frontend의 현재 `WorkDetailSchema`는 다음 데이터를 기대하지만 아직 Backend 기반이 모두 준비되지 않았다.

- 이미지: `mediumUrl`, nullable `originalUrl`, width, height
- creator: handle, nickname, profileImage, tier, isMentor
- 대표 Style, 보조 Style 최대 2개, Hashtag
- description
- rating, matchCount, winRate, styleRank
- Prompt 공개 정책
- 검수 상태, 숨김 여부, 본인 여부, 생성 시각

현재 V1 users에는 nickname만 있고 handle/profileImage/tier/isMentor가 없다. Rating도 아직 없다. 상세 API를 구현하기 전에 인증 사용자 모델과 Rating 범위의 병합 상태를 확인해야 한다.

## 다음 권장 작업 단위

### 작업 단위 3 — 최신순 Gallery cursor 조회

구현 후보:

- `GET /api/works`
- `ACTIVE AND hidden = false`만 반환
- 대표 Style 필터
- Hashtag 여러 개 AND 필터
- 최신순 `(created_at DESC, id DESC)` keyset cursor
- 요청 limit 상한 적용
- `limit + 1` 조회로 `hasNext` 계산
- Frontend 계약에 따라 `total` 제공 여부와 비용을 테스트로 확인
- 잘못되거나 다른 정렬에서 발급된 cursor는 `INVALID_REQUEST`
- 내부 Storage Key, Prompt, SHA-256을 projection/DTO에서 제외
- Controller → Service → Repository → PostgreSQL 통합 테스트

### 먼저 결정하거나 연동해야 하는 사항

Gallery card의 `thumbUrl`을 안전하게 만들 방법이 아직 없다.

- DB에는 내부 `image_object_key`만 존재한다.
- 내부 object key를 API에 그대로 노출하면 안 된다.
- 썸네일 object/variant 생성 정책도 아직 없다.
- MinIO bucket을 무조건 public으로 만드는 결정은 하지 않았다.

따라서 목록 API 구현 전 아래 중 하나를 선택해야 한다.

1. Storage/CDN public base URL과 thumbnail key 규칙을 정의해 URL을 조립한다.
2. Private bucket을 유지하고 Backend가 짧은 수명의 Presigned GET URL을 발급한다.
3. Backend media endpoint를 두고 redirect 또는 proxy한다.

업로드·Presigned PUT은 `S15P21A302-177` 범위이므로, 177 브랜치의 구현·계약과 충돌하지 않게 확인한다. 추천 방향은 private bucket + URL resolver 추상화를 두고 환경별 구현을 분리하는 것이다.

### 이후 작업 단위

1. `GET /api/works` 최신순 cursor Gallery
2. `GET /api/works/{id}` 공개 상세
3. Rating 기반 정렬은 Rating 도메인 구현 후 연결
4. 176 API 문서와 이슈별 검증 기록 정리

다음 범위에 포함하지 않을 것:

- 작품 등록과 Presigned PUT
- upload-complete
- Topic/Round/Season
- Vote/Rating 테이블 신규 구현
- AI Tagging Job

## 새 세션용 요청문

아래 내용을 새 세션 첫 메시지로 사용할 수 있다.

```text
프로젝트는 현재 Codex worktree의 S15P21A302이고 Backend 작업이다.
브랜치는 feat/BE/artwork-gallery다.

먼저 Git 상태와 다음 인수인계 문서를 확인해라.
02_Backend/docs/handoff/S15P21A302-176-next-session.md

Jira S15P21A302-176의 최신 내용과 현재 Frontend 계약도 다시 확인해라.
이번에는 인수인계 문서의 작업 단위 3만 진행한다.

작업 전에 Gallery thumbUrl을 만드는 Storage 계약이 현재 코드에서 가능한지 확인하고,
S15P21A302-177 작업과 충돌할 가능성이 있으면 구현 전에 선택지를 설명해라.
내가 결정해야 하는 강한 trade-off가 없으면 적절한 추상화를 선택해 진행해라.

기존 V1~V4 migration은 수정하지 않는다. DB 변경이 필요하면 새 migration을 추가한다.
루트 README는 수정하지 않고 커밋하지 않는다.
Controller, Service, Repository, PostgreSQL 통합 테스트까지 검증한 뒤 한 작업 단위에서 멈춰라.
```
