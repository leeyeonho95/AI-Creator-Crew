# 작품 상세의 수정·숨김 버튼

`fix/FE/My_Work_Actions`에서 다루는 범위다. 내 작품 관리 API 계약은
[내 작품 관리 API](my-artworks.md)가 정본이고, 이 문서는 **그 계약을 화면이 어떻게 부르는지와
부를 경로가 없는 쪽을 어떻게 처리했는지**만 기록한다.

## 증상과 원인

작품 상세(SC-05)에서 본인 작품일 때 나오는 「수정」·「숨김」 버튼이 눌러도 아무 일이 없었다.

원인은 하나다. **`onClick`이 없는 마크업만 있었다.**

```tsx
// 01_Frontend/src/pages/WorkDetailPage.tsx (수정 전)
{w.isMine && (
  <span className="ml-auto flex gap-2">
    <Button variant="ghost" size="sm">수정</Button>
    <Button variant="danger" size="sm">숨김</Button>
  </span>
)}
```

경로 불일치도, CSRF도, 권한도 아니다. 같은 동작이 내 작품 목록(SC-15)에는 이미 배선돼 있었고
거기서는 정상으로 돈다. 상세에만 빠져 있었다.

두 버튼의 처지는 다르다.

| 버튼 | 서버 경로 | 이번에 한 것 |
| --- | --- | --- |
| 숨김 | `POST /api/users/me/works/{workId}/hidden` — 이미 있었다 | 화면 배선 |
| 수정 | 없었다 | `PATCH /api/users/me/works/{workId}` 신설 + 화면 |

## 숨김 — 배선

기존 계약을 그대로 쓴다. 새 경로도, 새 컬럼도 없다.

```http
POST /api/users/me/works/31/hidden
Content-Type: application/json
X-XSRF-TOKEN: <CSRF Cookie 값>

{"isHidden":true}
```

화면 쪽에서 정한 것은 두 가지다.

**뮤테이션을 목록과 공유한다.** `useToggleHidden`(`features/me/api/queries.ts`)을 상세에서도
부른다. 같은 요청을 두 곳에서 각자 조립하면 한쪽만 고치는 일이 생긴다.

**캐시 세 개를 비운다.** 전에는 `['me','works']`만 비웠다. 목록에서만 쓰던 훅이라 그걸로
충분했는데, 상세가 같은 훅을 쓰기 시작하면 모자라다.

| 캐시 키 | 비우는 이유 |
| --- | --- |
| `['me','works']` | 내 작품 목록의 숨김 배지와 `hidden` 필터 결과가 달라진다 |
| `['work', workId]` | **이걸 안 비우면 상세가 안 바뀐다.** 버튼 이름이 「숨김」에 머물고, 다시 누르면 같은 값을 또 보낸다. 서버는 멱등이라 200이 오므로 화면만 조용히 안 움직인다 |
| `['works']` | 숨긴 작품은 공개 갤러리에서 빠진다. 안 비우면 갤러리 격자에 그대로 남는다 |

버튼은 상태에 따라 이름과 색이 갈린다. 공개 중인 작품은 「숨김」(`danger`), 숨겨진 작품은
「다시 보이기」(`ghost`)다. 숨김은 되돌릴 수 있으므로 `danger`가 규칙(`Button.tsx`의
「되돌릴 수 없는 것」)에 정확히 맞지는 않지만, 잃는 방향과 되찾는 방향을 한 자리에서
갈라 보이려면 색이 달라야 한다. 수정 전 코드의 색을 그대로 뒀다.

요청 중에는 `disabled`로 막는다. 연타로 같은 상태를 두 번 보내도 서버는 성공하지만
(계약서 「같은 상태의 반복 요청은 성공한다」), 응답이 엇갈리면 화면이 한 박자 뒤로 돌아간다.

### 숨긴 작품은 창작자에게만 상세가 열린다

배선만 하고 눌러보니 **숨김이 단방향이었다.** `GET /api/works/{workId}`가 `hidden = false`로
걸러서 창작자에게도 404 였다. 그래서 상세에서 숨기면 재조회가 404 → 화면이 NotFound 로
바뀌고, 방금 붙인 「다시 보이기」 버튼이 화면째 사라졌다. 되돌릴 자리가 없다.

숨김은 **「공개 갤러리와 투표 후보에서 빼는 것」이지 삭제가 아니다**(WRK-12). 그래서 상세
쿼리에만 소유자 예외를 뒀다.

```sql
WHERE a.id = :artworkId
  AND a.status = 'ACTIVE'
  AND (a.hidden = false OR a.creator_id = :viewerId)
```

- **목록은 그대로 둔다.** 창작자에게도 자기 숨긴 작품이 격자에 섞여 나오면 무엇이 공개
  중인지 알 수 없다. 갤러리에서 빠지는 것이 숨김의 정의이기도 하다.
- 남에게는 `403`이 아니라 **`404`** 다. 「숨겨둔 작품이 있다」는 사실 자체를 흘리지 않는다.
- 비로그인은 `viewerId`가 없다. `NULL`을 비교에 바인딩하면 드라이버가 파라미터 타입을 못
  정해 터지므로 `-1`을 넣는다. id 는 양수라 어느 행과도 안 맞는다.
- 다운로드(`/works/{id}/download`)는 손대지 않았다. `permitAll`이라 열람자 신원이 없고,
  보는 것과 원본을 내려받는 것은 다른 권한이다.

`WorkDetailResponse.isHidden`도 같이 고쳤다. **`false`가 박혀 있었다.** 쿼리가 숨긴 작품을
아예 안 돌려주던 때는 맞는 값이었는데, 창작자에게 열어주기 시작하면 거짓이 된다. 화면이 이
값으로 배지와 버튼 이름을 정하므로, 그대로 뒀다면 「다시 보이기」가 「숨김」으로 나오고 눌러도
같은 상태를 다시 보내 **여전히 되돌릴 수 없었다.**

화면에는 숨김 배지와 한 줄 설명을 단다 — 겉보기가 공개된 작품과 똑같으면 지금 상태를 모른다.

## 수정 — 경로를 새로 만들었다

고칠 경로가 서버에 아예 없었다. `artwork` 모듈 어디에도 작품 메타데이터를 바꾸는 매핑이
없었고, 프론트도 그런 경로를 부르지 않았다 — 그래서
`06_Infra/api-contract-baseline.txt`의 「부르는데 없는 것」 목록에도 오르지 않았다.
**미구현이 아니라 아무도 세지 않는 상태였다.**

버튼만 지우는 안을 먼저 잡았지만 그대로 두면 안 되는 이유가 있다. 기능목록의
**WRK-13 프롬프트 공개 설정은 P0이고 화면이 SC-05**다 — 바로 이 버튼 자리다. 지금은 업로드
확인 화면(SC-14)에서 한 번 고른 값에 영구히 묶이고, 비공개로 올린 프롬프트를 나중에 팔 방법이
없다. 그래서 경로를 만들었다.

```http
PATCH /api/users/me/works/31
Content-Type: application/json
X-XSRF-TOKEN: <CSRF Cookie 값>

{
  "description": "의도를 조금 고쳤다",
  "hashtags": ["풍경", "새벽"],
  "promptVisibility": "FOR_SALE",
  "promptPriceRaw": "120"
}
```

```json
{
  "data": {
    "workId": "31",
    "description": "의도를 조금 고쳤다",
    "hashtags": ["풍경", "새벽"],
    "promptVisibility": "for_sale",
    "promptPrice": "120"
  }
}
```

**경로를 `/api/works/{workId}`가 아니라 `/api/users/me/works/{workId}` 아래 둔다.** 소유자만
부르는 요청이라 `hidden`과 같은 판정을 쓰고, `/api/works/*`는 GET이 `permitAll`인 공개 구역이라
(`SecurityConfig`) 거기에 소유자 전용 쓰기를 섞으면 보안 설정을 메서드별로 갈라야 한다.

| 필드 | 기능 | 제약 | 저장 위치 |
| --- | --- | --- | --- |
| `description` | WRK-09 의도 설명 | 500자 (컬럼이 `varchar(500)`) | `artworks.intention_description` |
| `hashtags` | WRK-08 해시태그 편집 | 최대 10개, 중복 불가 | `artwork_tags` (`category = 'HASHTAG'`) |
| `promptVisibility` | WRK-13 프롬프트 공개 설정 | `PUBLIC`·`FOR_SALE`·`PRIVATE` | `artwork_generation_metadata.prompt_visibility` |
| `promptPriceRaw` | 판매가 | `FOR_SALE`일 때만. 양의 정수. 정밀도 때문에 문자열 | 같은 표 |

네 필드 전부 **이미 있는 컬럼**이다. 마이그레이션이 없다.

### 보낸 것만 바꾼다

`null`과 키 없음은 「건드리지 말라」다. 화면이 해시태그만 고쳤을 때 설명을 같이 보내게 만들면,
그 사이 다른 창에서 고친 설명을 덮어쓴다.

그래서 **비우는 방법을 값으로 따로 준다** — Jackson이 부재와 `null`을 구분해주지 않으므로
「비우기」에 `null`을 쓸 수 없다.

| 필드 | 건드리지 않음 | 비우기 |
| --- | --- | --- |
| `description` | `null` 또는 키 없음 | `""` |
| `hashtags` | `null` 또는 키 없음 | `[]` |

`promptVisibility`는 비울 수 없다. 프롬프트를 감추려면 `PRIVATE`을 보낸다.

공개 범위와 가격은 **하나만 보내도 된다.** 범위만 보내면 가격은 지금 값을 이어받고, 가격만
보내면 범위를 이어받는다. 짝이 안 맞으면 400이다 — 판매가 아닌데 가격을 보내거나, 판매로
올리는데 정해둔 가격도 없고 보내지도 않은 경우다.

### 대표 스타일은 넣지 않았다

WRK-05는 변경이 1회로 제한되고(`artworks.primary_style_override_count`) 첫 경기 후에는
막힌다(D19). 남은 횟수와 실패 사유를 따로 말해야 하므로, 부분 수정과 섞으면
「태그만 고쳤는데 스타일 때문에 409」가 된다. 별도 경로가 맞다.

### 오류

숨김과 같게 둔다.

- 본인의 `ACTIVE` 작품만 수정할 수 있다.
- 타인의 작품은 존재 여부를 노출하지 않고 `404 RESOURCE_NOT_FOUND`를 반환한다.
- 활성 상태가 아닌 작품은 `409 CONFLICT`를 반환한다.
- 고칠 항목이 하나도 없는 본문은 `400 INVALID_REQUEST`다. 200을 주면 「고쳐졌다」고 오해한다.
- 생성 정보(`artwork_generation_metadata`)가 없는 작품에 공개 범위를 보내면 `409 CONFLICT`다.

작품 행을 먼저 비관적으로 잠근다(`findOwnedByIdForUpdate`). 태그를 바꾸는 동안 같은 작품에
다른 요청이 들어오면 남는 태그 집합이 두 요청의 뒤섞임이 된다.

### 태그는 지우고 다시 넣지 않는다

빠진 것만 지우고 새로 생긴 것만 넣는다. 그대로 남는 태그까지 지웠다 넣으면 같은 트랜잭션에서
같은 복합키를 다시 쓰게 되고 flush 순서에 따라 유니크 위반이 난다. 결과는 같고 덜 위험하다.

**STYLE·SUBJECT·MOOD 링크는 건드리지 않는다.** 업로드와 AI 분석이 정한 것이라 사용자가 해시태그를
고칠 때 같이 날아가면 안 된다.

### 정규화는 한 벌만 둔다

Hashtag 정규화(`#새벽 ` → `새벽`)와 가격 규칙을 `ArtworkMetadataPolicy`로 옮겨 업로드와 수정이
같이 쓴다. 갤러리 검색은 `tags.code`를 그대로 비교하므로(`ArtworkGalleryRepository`), 업로드는
`새벽`으로 적고 수정은 `새벽 `으로 적으면 **같은 태그가 두 행이 되고 검색이 한쪽만 찾는다.**

응답이 정규화된 코드를 돌려주는 이유도 같다. 보낸 문자열을 화면이 그대로 그리면 화면과 DB가
어긋난다.

### 이미 산 사람의 열람권

공개 범위를 내려도 **기존 구매자는 잃지 않아야 한다.** `PaidUnlock`은 온체인이라 서버가 구매를
되돌릴 수 없다.

지금은 깨질 것이 없다 — `ArtworkCatalogService`가 `FOR_SALE`이면 **가격만** 보내고 본문은
누구에게도 내려주지 않는다. 구매자에게 프롬프트를 내려주는 경로가 아직 없다. 그 경로를 만들 때
**구매 이력이 공개 범위보다 우선**해야 한다. `ArtworkGenerationMetadata.changePromptDisclosure`의
주석에도 같은 내용을 적어두었다.

화면은 판매를 내릴 때 「이미 열람권을 산 사람은 계속 볼 수 있습니다」라고 말한다.

## 수동 확인

프론트를 띄우고 본인 작품 상세를 연다. Swagger UI는 `http://localhost:8080/swagger-ui.html`이다.

```bash
cd 01_Frontend && npm install && npm run dev
```

**숨김**

1. 「숨김」을 누른다. 버튼이 「다시 보이기」로 바뀌고 제목 아래 숨김 배지가 뜬다.
2. **그 자리에 그대로 머문다.** 404 로 튕기면 소유자 예외가 안 먹은 것이다.
3. 갤러리로 나간다. 그 작품이 격자에서 빠져 있다.
4. 로그아웃하거나 시크릿 창에서 같은 주소를 연다. 404 다.
5. 다시 로그인해 상세에서 「다시 보이기」를 누른다. 2~4가 반대로 돌아온다.

내 작품 목록(`/me/works`)의 「숨김」 필터로도 되돌릴 수 있어야 하지만, 지금은
`GET /api/users/me/works`가 500 이라 그 경로가 막혀 있다. 원인과 수정은 이 브랜치 밖이다 —
아래 「남은 것」 참조.

**수정**

1. 「수정」을 누른다. 해시태그·설명·공개 범위 칸이 그 자리에서 펴진다.
2. 아무것도 고치지 않으면 「저장」이 비활성이다. 빈 요청을 서버가 400으로 막으므로 화면에서 먼저 센다.
3. 태그를 `#새벽 `처럼 적어 넣고 저장한다. 칩이 `새벽`으로 바뀐다 — 서버가 정규화한 값이다.
4. 공개 범위를 「판매」로 바꾼다. 가격을 비우면 「판매 가격을 적어주세요」가 뜨고 저장이 막힌다.
5. 저장 후 갤러리에서 그 태그로 검색한다. 작품이 걸린다.

DB에서 확인한다.

```sql
SELECT id, creator_id, status, hidden, hidden_at, intention_description
FROM artworks
WHERE id = 31;

SELECT tag.code, tag.category, link.source
FROM artwork_tags link
JOIN tags tag ON tag.id = link.tag_id
WHERE link.artwork_id = 31;

SELECT prompt_visibility, prompt_price_raw
FROM artwork_generation_metadata
WHERE artwork_id = 31;
```

숨기면 `hidden = true`, `hidden_at`이 현재 시각이다. 재공개하면 `hidden = false`,
`hidden_at`이 `null`이다. 경기와 Rating 행은 건드리지 않는다.

태그를 고친 뒤에도 `category = 'STYLE'` 행은 그대로 남아 있어야 한다. 사라졌으면 해시태그만
지워야 할 곳에서 다른 축까지 지운 것이다.

이번 변경은 **PostgreSQL의 작품 메타데이터만** 바꾼다. MinIO 객체, Redis, 온체인 상태는
변경하지 않는다. 작품 지문(`image_keccak256_hash`)과 이미 봉인된 온체인 등록은 수정 대상이
아니다 — 고치는 것은 검색·표시용 메타데이터뿐이다.

## 남은 것

| 내용 | 막고 있는 것 |
| --- | --- |
| **`GET /api/users/me/works`가 500** | 내 작품 목록 전체. 숨김 되돌리기의 두 번째 경로. 담당은 `fix/BE/My_Works_List` — 아래 상세 |
| 구매자에게 프롬프트 본문을 내려주는 경로가 없다 | 열람권을 사도 프롬프트를 못 본다. 만들 때 **구매 이력이 공개 범위보다 우선**해야 한다 |
| 소유자도 자기 프롬프트 본문을 못 본다 | 수정 화면에 프롬프트 칸이 없는 이유다. 서버가 `FOR_SALE`·`PRIVATE`이면 본문을 안 내려준다 |
| 대표 스타일 변경(WRK-05) 경로 없음 | 1회 제한과 D19 때문에 별도 경로가 필요하다 |
| 제목 수정 | 출품 시점의 선언으로 두기로 했다. 바꿀 필요가 생기면 결정이 먼저다 |

### 참고 — 내 작품 목록 500의 원인

이 브랜치에서 고치지 않지만, 확인한 내용을 적어둔다. `fix/BE/My_Works_List`가 쓸 수 있다.

```
IllegalArgumentException: Name for argument of type [java.lang.String] not specified,
and parameter name information not available via reflection.
Ensure that the compiler uses the '-parameters' flag.
```

루트 `build.gradle`의 `subprojects`는 `java`와 `io.spring.dependency-management`만 적용하고
**`org.springframework.boot` 플러그인은 `app`에만** 붙는다. `-parameters`를 넣어주는 것이 그
플러그인이라 `modules/*`는 그 플래그 없이 컴파일되고, 이름을 생략한 `@RequestParam`이 요청
시점에 터진다.

모듈 전체에서 이름 없는 파라미터는 네 개뿐이고 전부 `MyArtworkController.getWorks`에 있다
(`tab`·`page`·`size`·`filter`). 같은 메서드의 `@RequestParam(name = "style", ...)`만 이름이
있어서 살아 있다. `app`의 컨트롤러와 `ArtworkCatalogController`가 멀쩡한 이유도 각각
플러그인과 명시적 이름 때문이다.

고치는 길은 둘이고, 둘 다 하는 편이 낫다.

| 방법 | 범위 |
| --- | --- |
| `subprojects`의 `JavaCompile`에 `-parameters` 추가 | 한 줄. 모듈 전체가 같이 낫는다 |
| 네 파라미터에 이름 명시 | 국소적. 플래그에 의존하지 않게 된다 |
