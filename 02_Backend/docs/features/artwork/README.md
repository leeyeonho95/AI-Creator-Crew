# Artwork — 작품 업로드, 갤러리, Style·Tag

`feat/BE/artwork-gallery` 브랜치에서 진행 중인 기능이다. 이 브랜치가 dev에 머지되기 전까지 정본은 그 브랜치의 문서다. 이 파일은 다른 기능이 의존하는 사실만 기록한다.

## 다른 기능이 의존하는 것

| 대상 | 내용 | 의존 기능 |
| --- | --- | --- |
| `artworks` (V2) | `status`(`UPLOAD_PENDING`, `ACTIVE`, `UPLOAD_EXPIRED`, `WITHDRAWN`), `hidden`, `creator_id`, 이미지 메타데이터 | Evaluation 후보 조건 |
| `artwork_generation_metadata` (V2) | `prompt_visibility`(`PUBLIC`, `FOR_SALE`, `PRIVATE`) | 프롬프트 게임 출제 |
| `tags`, `artwork_tags` (V3, V4) | `category = 'STYLE'` 8종 seed, `artwork_tags.primary_style` 작품당 최대 1개 | Evaluation 범위 |
| `artworks.primary_style_override_count` | 대표 스타일 1회 변경 허용 | 첫 경기 후 변경 금지 요청(D19) |
| `users.mentor` (V5) | 멘토 플래그 | 결과 화면 `creatorIsMentor` |

## 머지 시 확인할 것

- 그 브랜치는 `erd.dbml`에서 `topics`를 삭제했다. 2026-09-14 결정에 따라 정의를 복원하고 "후순위 확장, FK 없음" 주석을 붙인다.
- `migration-plan.md`의 Stage 2 AI Jobs가 V4로 적혀 있는데 V4는 STYLE seed에 쓰였다. 번호를 정리한다.
- Evaluation의 V6 이후 번호는 그 브랜치의 최신 번호 다음으로 맞춘다.

## 읽을 곳

- 브랜치 인수 문서: `docs/handoff/S15P21A302-176-next-session.md` (해당 브랜치)
- 갤러리 API 초안: [api-specification.md](../../api-specification.md) 4.2, 4.3
