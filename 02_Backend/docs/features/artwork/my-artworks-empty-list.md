# 내 작품 목록이 비어 보이는 문제

`fix/BE/My_Works_List` 브랜치의 조사 기록이다. 계약 자체는 [내 작품 관리 API](my-artworks.md)가
정본이고, 이 문서는 **그 계약이 지켜지는데도 화면이 비는 이유**만 다룬다.

기준 커밋 `ae0fc52` (`origin/dev` 와 동일) · 조사일 2026-09-22 · 인계용

## 증상

「내 작품」(SC-15)에 들어가면 출품 탭이 비어 있다. 같은 작품이 **전체 갤러리에는 보인다**.

## 조사 방법

추측하지 않고 네 가지를 직접 확인했다.

| 대상 | 방법 |
| --- | --- |
| 배포된 백엔드가 가진 경로 | `GET /dev/v3/api-docs` 전수 |
| 배포된 데이터의 실제 상태 | `GET /dev/api/works?sort=recent` (permitAll) |
| 응답 직렬화 형태 | Jackson 3.1.5(Boot 4.1.1이 끌어오는 버전)로 DTO를 실제로 직렬화 |
| 프론트가 부르는 경로 | 배포된 번들(`/dev/assets/index-*.js`)에서 호출부 확인 |

## 확인된 사실

1. **배포된 dev 백엔드에 `GET /api/users/me/works` 가 있다.** OpenAPI 목록에 나온다.
   배포 이미지가 낡아서 생긴 일이 아니다.
2. **문제의 작품은 조회 조건을 전부 만족한다.** 갤러리에 나온 `workId=221`(`title=test2`,
   `creator.userId=3`)은 갤러리 쿼리를 통과했으므로 `status='ACTIVE'`, `hidden=false`,
   `artwork_tags.primary_style=true` 행이 모두 있다.
3. **내 작품 쿼리는 갤러리 쿼리의 부분집합이다.** 두 쿼리의 FROM·JOIN이 같고,
   `JdbcMyArtworkQuery`는 `hidden=false`가 **없는** 대신 `creator_id = :creatorId`가 붙는다.
   즉 `tab=submitted&filter=all`이면 갤러리에 보이는 내 작품은 **반드시** 나와야 한다.
4. **응답 형태와 zod 스키마가 일치한다.** 레코드 컴포넌트 `boolean isHidden`은 Jackson 3에서
   `"isHidden"`으로 나가고 `OffsetDateTime`은 ISO 문자열로 나간다. 직접 돌려서 확인했다.
5. **스키마 불일치는 빈 목록의 원인이 될 수 없다.** `shared/api/client.ts`의 `request()`는
   파싱에 실패해도 던지지 않고 `console.error` 후 원본을 그대로 반환한다.
6. 프론트 기본값도 정상이다. 기본 탭은 `submitted`, `filter=all`이면 파라미터를 아예 빼고,
   `undefined` 값은 쿼리스트링에 싣지 않는다.

## 배제한 원인

| 가설 | 판정 근거 |
| --- | --- |
| 경로 불일치 | 번들이 `/users/me/works`를 부르고 배포에 그 경로가 있다 |
| 배포 이미지가 낡음 | `origin/dev`와 배포 OpenAPI가 같다 |
| `status`/`hidden` 필터가 과하다 | 갤러리가 같은 조건을 이미 통과시켰다 |
| `isHidden`·`createdAt` 직렬화 | 실제 직렬화 결과가 스키마와 같다 |
| 기본 탭이 `archive` | 기본값은 `submitted`다 |
| 응답 스키마 파싱 실패 | 실패해도 목록을 비우지 않는다 |
| 인가 설정 | `/api/**`가 `authenticated()`라 principal이 null일 수 없다 |

## 브라우저에서 확인한 결과 (2026-09-22)

**서버 예외다.** 계정 문제가 아니다.

```
GET /dev/api/users/me/works?tab=submitted&page=1&size=10
→ 500  {"code":"INTERNAL_SERVER_ERROR","message":"일시적인 오류가 발생했습니다.",
        "traceId":"c8173f2e-933e-4d89-9c46-b595b6b82afe","fields":[],"details":null}
```

- `GET /dev/api/users/me` 가 `id=3` 을 돌려준다. 갤러리에 보이는 작품의 `creator.userId` 와 같다.
  **계정 동일성 가설은 배제됐다.**
- 응답 본문에 원인이 없다. 핸들러가 일반 메시지로 덮으므로 `traceId` 로 서버 로그를 봐야 한다.

## 다음 사람이 할 일

원인은 **갤러리 쿼리와 내 작품 쿼리의 차이** 안에 있다. 갤러리는 200이고 내 작품만 500이며,
차이는 셋뿐이다.

| # | 차이 | 의심 이유 |
| --- | --- | --- |
| 1 | `artwork_ratings` LEFT JOIN | 갤러리는 이 테이블을 아예 안 친다 |
| 2 | `styleRank()` 중첩 쿼리 | **RowMapper 안에서 다시 `jdbcClient` 를 쓴다.** 경기 20회 이상인 행에서만 실행된다 |
| 3 | 숨김·스튜디오 작품 행 | `hidden=false` 조건이 없어 내 작품에만 나온다. 갤러리에 안 나오니 지금까지 안 드러났다 |

컬럼명은 이미 대조했다. `artwork_ratings` 의 `rating_milli`·`comparison_count` 는 V7 정의와 일치하므로
오타 가설은 배제됐다.

### 세 줄로 가르는 법

로그인한 상태에서 주소창에 열어 상태 코드만 본다.

```
/dev/api/users/me/works?tab=archive                    ← DB를 치기 전에 빈 목록으로 조기 반환
/dev/api/users/me/works?tab=submitted&filter=measuring ← 경기 10회 미만 행만. styleRank 미실행
/dev/api/users/me/works?tab=submitted&filter=hidden    ← 숨김 행만
```

| 결과 | 범인 |
| --- | --- |
| `archive` 만 200 | 목록 쿼리 자체 |
| `measuring` 200 · 기본 500 | 경기 10회 이상인 행 → 위 표의 1·2 |
| `hidden` 500 · `measuring` 200 | 숨김·스튜디오 행 → 위 표의 3 |

서버 로그를 볼 수 있으면 이 단계가 필요 없다. dev 백엔드 컨테이너 로그에서 위 `traceId` 를 grep 하면
스택이 바로 나온다.

## 화면 쪽에 남는 문제

가설과 무관하게 **고쳐야 할 것이 하나 있다.** `MyWorksPage`는 `works.isError`를 보지 않는다.

```tsx
const rows = works.data?.items ?? []
...
) : rows.length === 0 ? (
  <Empty tab={f.tab} filtered={filtered} onReset={...} />
```

요청이 실패해도 「아직 출품한 작품이 없습니다」가 뜬다. **없는 것과 못 가져온 것이 같은 화면이다.**
이번 증상을 이렇게까지 파고들어야 했던 이유가 여기 있다 — 화면이 오류를 삼켰다.
`works.isError`일 때는 다시 시도를 주는 오류 상태를 따로 띄워야 한다. 프론트 작업이므로
`fix/FE/My_Work_Actions` 와 함께 처리하는 편이 맞다.

## 수동 확인

조치 후 로그인한 상태에서 확인한다.

```http
GET /dev/api/users/me            → id 를 적어둔다
GET /dev/api/users/me/works?tab=submitted&page=1&size=10
```

`items`에 갤러리에서 본 `workId`가 들어 있으면 닫힌 것이다. DB에서 직접 볼 때는 아래로 대조한다.

```sql
SELECT a.id, a.creator_id, a.status, a.hidden,
       (SELECT COUNT(*) FROM artwork_tags t
         WHERE t.artwork_id = a.id AND t.primary_style) AS has_primary_style
FROM artworks a
WHERE a.creator_id = :userId
ORDER BY a.created_at DESC;
```

이 조사는 읽기만 했다. PostgreSQL·MinIO·Redis·온체인 상태를 바꾸지 않았다.
