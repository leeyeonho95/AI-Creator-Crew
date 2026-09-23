# Frontend 연동 안내

이 문서는 Frontend가 Backend API를 호출할 때 필요한 구현 규칙과 현재 작품 API의 연동 계약을 설명한다. Endpoint별 전체 요청·응답과 Error Code 목록은 [전체 API 명세](api-specification.md)를 정본으로 사용하되, 실제 구현과 차이가 있으면 현재 코드와 이 문서의 확정 사항을 먼저 반영해 명세를 갱신한다.

## API client

- 업무 API base path는 `/api`다.
- 모든 인증 요청은 `credentials: 'include'`를 사용한다.
- JSON 성공 응답은 `{data: ...}`를 확인한 뒤 `data`를 feature schema에 전달한다.
- `204 No Content`, 파일, OAuth redirect와 Presigned PUT은 JSON parser를 거치지 않는다.
- 응답의 `X-Trace-Id`, `Location`, `Retry-After` header를 보존한다.
- bigint ID와 token 최소 단위 값은 JSON에서 문자열로 취급한다.

## 로그인 상태와 OAuth

JWT는 HttpOnly Cookie에 있으므로 JavaScript에서 읽거나 localStorage에 저장하지 않는다. 앱 시작과 OAuth redirect 복귀 후 `GET /api/users/me`로 로그인 상태를 판단한다.

- `200`: 응답 사용자로 로그인 상태 갱신
- `401 UNAUTHENTICATED`: 비로그인 상태로 갱신
- `role=ADMIN`: 관리자 UI 노출 가능. Backend 권한 검사는 별도로 수행

Frontend의 기존 `/api/me` mock과 `handle`, `tokenBalance`, `profileImage`는 현재 Backend 사용자 계약이 아니다. `walletAddress`는 `/api/users/me`에서 nullable 문자열로 제공한다.

## 지갑 연결

OAuth 흐름 자체에는 지갑 주소를 포함하지 않는다. 로그인 후 `/api/users/me`의 `walletAddress`가 `null`이면 MetaMask에서 선택한 주소를 다음 API로 전달한다.

```http
PATCH /api/users/me/wallet
Content-Type: application/json
X-XSRF-TOKEN: <csrf-cookie-value>
```

```json
{"walletAddress":"0x1234567890abcdef1234567890abcdef12345678"}
```

성공 응답은 JSON body가 없는 `204 No Content`다. 같은 주소 재전송도 성공으로 처리한다. `WALLET_MISMATCH`는 현재 계정에 다른 주소가 이미 연결된 경우, `WALLET_ALREADY_LINKED`는 다른 계정이 해당 주소를 사용하는 경우다. 주소 변경·해제와 서명 기반 소유권 검증은 현재 범위가 아니다.

OAuth 로그인은 브라우저를 다음 주소로 이동해 시작한다.

```text
GET /api/auth/ssafy/login
GET /api/auth/google/login
GET /api/auth/kakao/login
```

Backend는 callback 처리 후 설정된 Frontend URI로 redirect한다.

```text
성공: ?result=success&provider=ssafy|google|kakao
실패: ?result=failure&provider=ssafy|google|kakao&reason={오류 코드}
```

Frontend는 안내를 표시한 뒤 `/api/users/me`로 실제 로그인 여부를 확인하고 OAuth 결과 query를 제거한다. OAuth code, state, 제공자 token과 AICC JWT를 저장하거나 운영 console에 출력하지 않는다.

## CSRF와 인증 갱신

- 상태 변경 요청은 현재 환경의 CSRF Cookie 값을 `X-XSRF-TOKEN` header로 보낸다.
  - local·prod: `AICC_XSRF_TOKEN`
  - dev 배포: `AICC_DEV_XSRF_TOKEN`
- Header 이름은 모든 환경에서 `X-XSRF-TOKEN`으로 동일하다. 여러 환경의 Cookie가 함께 보일 수 있으면 현재 요청 대상 환경의 정확한 이름을 우선한다.
- 인증 API가 `401`이면 `/api/auth/refresh`를 한 번 호출한 뒤 원래 요청을 한 번만 재시도한다.
- 동시 `401` 요청의 refresh는 하나로 합친다.
- refresh 실패 시 사용자 cache를 비우고 로그인 화면으로 이동한다.
- logout `204` 응답 후 사용자 cache를 즉시 비운다.

## 성공 및 오류 응답

JSON 성공 응답은 최상위 `data`를 사용한다.

```json
{"data":{"items":[],"nextCursor":null,"hasNext":false,"total":0}}
```

오류는 envelope로 감싸지 않는다.

```json
{"code":"RESOURCE_NOT_FOUND","message":"리소스를 찾을 수 없습니다.","traceId":"7b4f8d26c87a4ab3","fields":[],"details":null}
```

- `code`: 화면 분기와 번역
- `message`: 모르는 code의 안전한 fallback
- `fields`: form 입력 오류
- `details`: code별 정의된 화면 구성 값
- `traceId`: 문의와 Backend 로그 연결

개발 환경에서는 schema 불일치를 기록할 수 있다. 운영에서는 응답 본문, OAuth query, token과 개인정보를 진단 로그에 출력하지 않는다.

투표 완료 응답의 `withheldReason`은 사용자 문구가 아니라 화면 분기와 번역에 사용하는 상태 코드다.

| 값 | Frontend 의미 |
| --- | --- |
| `REWARD_NOT_CONNECTED` | 블록체인 연동 비활성 |
| `WALLET_NOT_LINKED` | 사용자 지갑 미연결 |
| `REWARD_PENDING` | 제출 또는 confirmation 진행 중 |
| `DAILY_REWARD_CAP_EXCEEDED` | 일일 지급 한도 초과 |
| `REWARD_FAILED` | 영구 거절 또는 트랜잭션 실패 |
| `REWARD_STATUS_UNKNOWN` | timeout 등으로 제출 여부 불명 |
| `null` | 보상 확정 또는 보류 사유 없음 |

Frontend는 상태 코드를 그대로 노출하지 않고 화면 맥락에 맞는 사용자 문구로 변환한다.

## 공개 작품 계약

작품 API의 외부 경로는 `/api/artworks`가 아니라 `/api/works`다.

`GET /api/works/{workId}`의 창작자는 내부 관계용 `userId`, 표시용 `nickname`, Mentor 여부인 `isMentor`를 제공한다. `handle`과 `tier`는 포함하지 않는다. Rating은 커밋 7-5에서 연결됐다 — 경기 10회 미만이면 `rating`·`winRate`·`styleRank`가 `null`, 10~19회면 `styleRank`만 `null`, 20회 이상이면 전부 값이다. 경기가 없으면 `matchCount`가 `0`이다.

판매 Prompt의 `prompt.price`는 token 최소 단위의 양의 정수 문자열이다. Frontend는 숫자로 변환하지 않고 문자열로 보존한다.

```json
{"prompt":{"visibility":"for_sale","text":null,"model":null,"price":"1000000000000000000"}}
```

`GET /api/works/{workId}/provenance`는 공개 작품의 WorkRegistry 진행 상태를 제공한다.
`SUBMITTED`는 Listener가 트랜잭션을 받은 상태일 뿐 최종 성공이 아니다. Frontend는
`status=CONFIRMED`와 `onchainWorkId`를 함께 확인한 경우에만 온체인 등록 완료로 표시한다.
`onchainWorkId`, hash, token 단위 값은 JavaScript `number`로 변환하지 않고 문자열로 보존한다.

## Artwork Presigned upload

Frontend는 이미지 binary를 Backend에 multipart로 보내지 않고 다음 3단계를 수행한다.

```text
1. POST /api/works
   → UPLOAD_PENDING 작품과 Presigned URL 발급

2. PUT <presigned URL>
   → 브라우저가 requiredHeaders를 포함해 MinIO/S3에 직접 업로드

3. POST /api/works/{workId}/upload-complete
   → Backend가 객체와 이미지 조건을 검증하고 AI 분석 Job을 만든다
   → 끝 상태는 서버 설정에 따라 ANALYSIS_PENDING 또는 ACTIVE
```

**응답의 이미지 URL은 원본이 아니다.** 격자에 그리는 `thumbUrl`은 긴 변 512px, 한 장을 크게 보는 `mediumUrl`은 긴 변 1024px JPEG다. 원본이 필요하면 `GET /api/works/{workId}/download`를 쓴다. 파생본이 없는 작품은 URL이 원본을 가리키므로 끊기지는 않지만 그만큼 무겁다.

PUT이 실패하거나 Presigned URL이 만료되면 `POST /api/works/{workId}/upload-url`을 호출해 같은 작품과 object key의 URL을 다시 발급받는다. 이때 `POST /api/works`를 다시 호출해 새 Pending 작품을 만들지 않는다. PUT은 성공했지만 완료 요청만 늦어진 경우에는 URL을 재발급하지 않고 기존 `upload-complete`를 그대로 호출할 수 있다.

등록 준비 응답 예시:

```json
{
  "data": {
    "workId": "201",
    "status": "UPLOAD_PENDING",
    "upload": {
      "method": "PUT",
      "url": "https://storage.example/presigned",
      "expiresAt": "2026-09-09T07:00:00Z",
      "requiredHeaders": {"Content-Type": "image/png"}
    }
  }
}
```

Frontend는 `requiredHeaders`를 고정 목록으로 가정하지 않고 Presigned PUT에 그대로 적용한다. 완료 응답은 실제 Storage 객체에서 검증한 값을 사용한다.

**완료 응답의 `status`를 `ANALYSIS_PENDING`으로 단정하지 않는다.** 서버의 AI 분석 스위치에 따라 둘 중 하나다.

| `status` | 뜻 | 화면이 할 일 |
| --- | --- | --- |
| `ANALYSIS_PENDING` | 업로드는 접수됐고 비동기 AI 분석을 기다린다. **공개 상태가 아니다** | `GET /api/works/{workId}/analysis`를 폴링한다 |
| `ACTIVE` | AI 분석을 끈 환경이라 곧장 공개됐다 | 폴링할 것이 없다. 바로 작품 상세로 보낸다 |

분석이 끝나도 자동으로 공개되지 않을 수 있다. 유해 판정이 `review`면 `REVIEW_NEEDED`가 되고 관리자 승인 전까지 갤러리에 나오지 않는다 — 폴링 화면은 「분석 중」과 「검토 대기」를 구별해 보여준다. 판정 값은 `GET /api/works/{workId}/analysis`의 `artworkStatus`로 읽는다.

```json
{"data":{"workId":"201","status":"ANALYSIS_PENDING","mediumUrl":"https://storage.example/presigned-get","width":1024,"height":1200}}
```

지원 파일은 PNG/JPEG/WebP, 최대 10MB, 짧은 변 1024px 이상이다.

## 현재 Frontend에서 맞춰야 할 경로

| Frontend 초안 | 사용할 계약 |
| --- | --- |
| `/api/me` | `/api/users/me` |
| 사용자 지갑 저장 mock | `PATCH /api/users/me/wallet` |
| `/api/artworks` 또는 기존 `/api/works` mock | `/api/works` 실제 계약으로 통일 |
| `/api/me/works` | 구현된 `/api/users/me/works` 사용. 숨김 변경은 `POST /api/users/me/works/{workId}/hidden` |
| `POST /api/auth/oauth/{provider}` | `GET /api/auth/{provider}/login`으로 브라우저 이동 |
| multipart `/api/studio/upload` | 위 Presigned 3단계 업로드 |
| `/api/rank/*` | Rating/Ranking 구현 시 최종 경로 확정 |

Mock handler와 Zod schema도 endpoint 구현 순서에 맞춰 갱신한다.
