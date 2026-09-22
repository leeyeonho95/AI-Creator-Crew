# Artwork — 작품 업로드, 갤러리, Style·Tag

`feat/BE/artwork-gallery`에서 구현되어 2026-09-15 dev에 머지됐다(검증 기록 [176](../../verification/S15P21A302-176.md), [177](../../verification/S15P21A302-177.md)). 상세 API는 [전체 API 명세](../../api-specification.md) 2.1의 `/api/works`, `/api/styles`, `/api/tags` 항목이다. 이 파일은 다른 기능이 의존하는 사실만 기록한다.

## 다른 기능이 의존하는 것

| 대상 | 내용 | 의존 기능 |
| --- | --- | --- |
| `artworks` (V2, V11·V15·V20으로 확장) | `status`(`UPLOAD_PENDING`, `ANALYSIS_PENDING`, `ACTIVE`, `REVIEW_NEEDED`, `REJECTED`, `UPLOAD_EXPIRED`, `WITHDRAWN`), `hidden`, `creator_id`, `origin`, 이미지 메타데이터, 화면용 파생본 objectKey 2종, 온체인 등록 결과 | Evaluation 후보 조건 |
| `artwork_generation_metadata` (V2) | `prompt_visibility`(`PUBLIC`, `FOR_SALE`, `PRIVATE`) | 프롬프트 게임 출제 |
| `tags`, `artwork_tags` (V3, V4, V10) | `category = 'STYLE'` 활성 7종, `artwork_tags.primary_style` 작품당 최대 1개 | Evaluation 범위 |
| `artworks.primary_style_override_count` | 대표 스타일 1회 변경 허용 | 첫 경기 후 변경 금지 요청(D19) |
| `users.mentor` (V5) | 멘토 플래그 | 결과 화면 `creatorIsMentor` |

## 머지 후 처리한 것

- `erd.dbml`에 `topics` 정의를 복원하고 "후순위 확장, FK 없음" 주석을 붙였다.
- `migration-plan.md`의 Stage 2 AI Jobs 번호 충돌(V4)을 정리하고 Evaluation을 V6부터 배정했다.
- gallery 테스트가 V1_1 닉네임 제약 이전에 작성되어 머지 후 실패한 것을 고쳤다. 상세는 [artwork 연동 계획](../evaluation/artwork-integration.md) 6절.

## 평가 기능과의 연동

[artwork 연동 계획](../evaluation/artwork-integration.md)이 후보 조회 쿼리, 이미지 URL 수명, 창작자 DTO 형태, gallery에 요청할 항목(D19, Rating 필드 채우기)을 정리한다.

## 내 작품 관리

`GET /api/users/me/works`와 `POST /api/users/me/works/{workId}/hidden`이 구현되어 있다. 목록은
Evaluation의 Rating 공개 기준을 사용하며, 숨김 작품은 공개 갤러리와 투표 후보에서 제외한다. 요청·응답,
동시성 처리와 현재 Studio·AI 상태 모델의 제한은 [내 작품 관리 API](my-artworks.md)에 정리한다.

작품 상세(SC-05)에서 같은 숨김 동작을 부르는 쪽과, 아직 서버 경로가 없는 「수정」에 필요한
`PATCH /api/works/{workId}` 계약은 [작품 상세의 수정·숨김 버튼](work-actions.md)에 있다.

## 읽을 곳

- 브랜치 인수 문서: `docs/handoff/S15P21A302-176-next-session.md` (해당 브랜치)
- 갤러리 API 초안: [api-specification.md](../../api-specification.md) 4.2, 4.3
- 작품 지문 온체인 등록: [work-registry-design.md](../work-registry-design.md)
- 작품 AI 분석 연동: [ai-analysis-integration-design.md](../ai-analysis-integration-design.md)
