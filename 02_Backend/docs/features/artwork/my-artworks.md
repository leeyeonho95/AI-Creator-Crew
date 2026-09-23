# 내 작품 관리 API

`feat/BE/my-artworks`에서 구현한 현재 사용자 작품 목록과 공개 상태 변경 계약이다. 전체 경로 목록은
[API 명세](../../api-specification.md)의 4.3절을 따른다.

## 구현 범위

| Method | Path | 상태 | 설명 |
| --- | --- | --- | --- |
| GET | `/api/users/me/works` | 구현 | 현재 사용자의 출품 작품 목록 |
| PATCH | `/api/users/me/works/{workId}` | 구현 | 해시태그·설명·프롬프트 공개 범위 부분 수정. [상세](work-actions.md) |
| POST | `/api/users/me/works/{workId}/hidden` | 구현 | 작품 숨김 및 재공개 |
| GET | `/api/users/me/works/{workId}/report` | 미구현 | AI·평가 분석 계약 확정 후 구현 |

두 구현 API 모두 로그인이 필요하다. POST 요청에는 CSRF Cookie 값과 같은 `X-XSRF-TOKEN` 헤더가
필요하다.

## 내 작품 목록

```http
GET /api/users/me/works?tab=submitted&page=1&size=10&filter=all&style=1
```

| 파라미터 | 기본값 | 제약 |
| --- | --- | --- |
| `tab` | `submitted` | `submitted`, `archive` |
| `page` | `1` | 1 이상 |
| `size` | `10` | 1~50 |
| `filter` | `all` | `all`, `ranked`, `measuring`, `review`, `hidden` |
| `style` | 없음 | 대표 Style ID, 1 이상 |

`submitted`는 `artworks.status = ACTIVE`인 본인 작품을 최신순으로 반환한다. `ranked`는 경기 20회
이상인 공개 작품, `measuring`은 경기 10회 미만인 작품, `hidden`은 숨긴 작품이다. Rating 공개 및
랭킹 자격 기준은 Evaluation의 `RatingDisclosure`를 재사용한다.

```json
{
  "data": {
    "items": [
      {
        "workId": "31",
        "thumbUrl": "https://storage.example/presigned-get",
        "width": 1024,
        "height": 1200,
        "styleId": "1",
        "status": "approved",
        "rating": 1512,
        "matchCount": 24,
        "styleRank": 3,
        "isHidden": false,
        "createdAt": "2026-09-18T04:30:00Z"
      }
    ],
    "total": 1,
    "page": 1,
    "size": 10
  }
}
```

현재 DB에는 Studio 작품의 출품 여부와 AI 검수 상태를 표현하는 값이 없다. 따라서 `archive` 탭과
`review` 필터는 빈 목록을 반환한다. `UPLOAD_PENDING`은 브라우저 업로드가 끝나지 않은 행이므로 Studio
보관 작품으로 취급하지 않는다. FastAPI 연동에서 분석 상태와 출품 상태가 확정되면 이 두 조회 조건을
확장해야 한다.

## 숨김 및 재공개

```http
POST /api/users/me/works/31/hidden
Content-Type: application/json
X-XSRF-TOKEN: <CSRF Cookie 값>

{"isHidden":true}
```

```json
{"data":{"isHidden":true}}
```

- 본인의 `ACTIVE` 작품만 변경할 수 있다.
- 타인의 작품은 존재 여부를 노출하지 않고 `404 RESOURCE_NOT_FOUND`를 반환한다.
- 활성 상태가 아닌 작품은 `409 CONFLICT`를 반환한다.
- 같은 상태의 반복 요청은 성공한다.
- 동시에 들어온 변경은 작품 행의 비관적 잠금으로 순서대로 처리한다.
- 숨기면 `hidden=true`, `hidden_at=현재 시각`, 재공개하면 `hidden=false`, `hidden_at=null`이 된다.
- 숨긴 작품은 갤러리와 투표 후보에서 제외되지만 기존 경기와 Rating은 삭제하지 않는다.

## 수동 확인

Swagger UI는 `http://localhost:8080/swagger-ui.html`에서 연다. 로그인 후 목록을 조회하고 숨김 요청을
보낸 다음 아래 SQL로 결과를 확인한다.

```sql
SELECT id, creator_id, status, hidden, hidden_at
FROM artworks
WHERE id = 31;
```

이번 기능은 PostgreSQL의 작품 공개 상태를 변경한다. MinIO 객체, Redis 데이터, 온체인 상태는 변경하지
않는다.
