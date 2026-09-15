# Wallet Address 연결 기능 설계

| 항목 | 값 |
| --- | --- |
| 상태 | Draft |
| Jira | S15P21A302-219 |
| 작업 브랜치 | `feat/BE/wallet-address` |
| 담당 모듈 | `modules:identity`, `app` |
| 최초 작성일 | 2026-09-15 |

## 1. 목적

로그인한 AICC 사용자와 Ethereum 지갑 주소를 1:1로 연결한다. 이후 가입·활동 보상, 작품 온체인 등록, 유료 Prompt, Mentoring Escrow가 동일한 주소를 사용자 식별 기준으로 사용할 수 있도록 한다.

이 기능은 지갑 주소를 저장하고 조회하는 Identity 기능까지만 담당한다. 가입 보상 지급과 Blockchain Listener 호출은 후속 작업인 S15P21A302-221에서 구현한다.

## 2. 범위

### 2.1 포함

- `users.wallet_address` nullable 컬럼과 DB 제약 추가
- 인증된 사용자의 지갑 연결 API
- `0x`로 시작하는 20바이트 EVM 주소 형식 검증
- 지갑 주소 소문자 정규화
- 한 사용자에게 하나의 주소만 연결
- 하나의 주소를 하나의 사용자만 사용
- 같은 주소 재요청의 멱등 처리
- `GET /api/users/me` 응답에 `walletAddress` 추가
- 도메인·서비스·DB·HTTP 테스트
- 관련 API 및 DB 문서 갱신

### 2.2 제외

- OAuth login/callback 변경
- MetaMask 연결 UI
- 가입 보상 40 T 지급
- Blockchain Listener/RPC 호출
- 토큰 잔액 조회
- 지갑 주소 변경·연결 해제
- 계정 간 지갑 이전
- 지갑 개인키 소유권 서명 검증
- OAuth 제공자 간 계정 연결

제외 항목 중 가입 보상과 Blockchain 연동은 S15P21A302-221에서, 작품 온체인 등록은 S15P21A302-234에서 구현한다.

## 3. 현재 구조와 제약

현재 OAuth 흐름은 SSAFY, Google, Kakao별 login/callback adapter가 외부 사용자를 인증한 뒤 `ExternalLoginService`를 통해 사용자를 조회하거나 생성한다. 성공 시 AICC JWT를 HttpOnly Cookie로 발급하고 Frontend로 redirect한다.

현재 `users` 테이블과 `User` Entity에는 지갑 필드가 없다. `GET /api/users/me`는 `id`, `nickname`, `role`, `status`만 반환한다.

이번 구현은 기존 OAuth 흐름을 변경하지 않는다. OAuth 완료 후 Frontend가 현재 사용자 응답을 확인하고, 주소가 없을 때 별도 PATCH API를 호출한다.

현재 Backend 문서에는 “Wallet은 회원가입 요건이 아니다”라는 과거 결정이 남아 있다. 이번 기능은 계정 생성 트랜잭션 자체에 Wallet을 포함하지 않으며, 로그인 후 별도로 연결한다. 블록체인 기능을 실행할 때는 `walletAddress != null`을 선행 조건으로 검사해야 한다.

## 4. 확정 정책

| 항목 | 결정 |
| --- | --- |
| 연결 시점 | OAuth 또는 local 로그인 완료 후 |
| 연결 API | `PATCH /api/users/me/wallet` |
| 인증 | `USER` 인증 필요 |
| CSRF | 필요 |
| DB nullable | 허용 |
| 저장 형식 | `0x` prefix를 포함한 42자 소문자 문자열 |
| 사용자:지갑 관계 | 1:1 |
| 같은 주소 재요청 | 멱등 성공, `204 No Content` |
| 이미 다른 주소가 연결됨 | `409 WALLET_MISMATCH` |
| 다른 계정이 주소를 사용 중 | `409 WALLET_ALREADY_LINKED` |
| 주소 변경·해제 | 지원하지 않음 |
| 토큰 잔액 저장 | 하지 않음. 온체인 `CrewToken.balanceOf`가 정본 |
| 지갑 소유권 증명 | 이번 범위 제외 |

## 5. 사용자 흐름

```text
Frontend                    Spring Boot                    PostgreSQL
   |                             |                              |
   |-- OAuth login ------------->|                              |
   |<-- redirect + JWT cookie ---|                              |
   |                             |                              |
   |-- GET /api/users/me ------->|-- users 조회 --------------->|
   |<-- walletAddress: null -----|                              |
   |                             |                              |
   |-- MetaMask eth_accounts                                   |
   |                             |                              |
   |-- PATCH /users/me/wallet -->|-- 사용자 잠금 조회 -------->|
   |                             |-- 주소 중복 검사 ---------->|
   |                             |-- 정규화 주소 저장 -------->|
   |<-- 204 No Content ----------|                              |
   |                             |                              |
   |-- GET /api/users/me ------->|                              |
   |<-- walletAddress: 0x... ----|                              |
```

Frontend가 4번과 5번 사이에서 이탈하면 사용자는 일시적으로 지갑 없는 계정 상태가 된다. 다음 로그인 후 `GET /api/users/me` 결과가 `null`이면 Frontend가 연결 흐름을 다시 수행한다.

## 6. API 계약

### 6.1 지갑 연결

```http
PATCH /api/users/me/wallet
Content-Type: application/json
X-XSRF-TOKEN: <csrf-token>
Cookie: AICC_ACCESS_TOKEN=<jwt>
```

```json
{
  "walletAddress": "0x1234567890abcdef1234567890abcdef12345678"
}
```

성공 응답:

```http
HTTP/1.1 204 No Content
```

성공 응답에는 JSON envelope를 사용하지 않는다.

### 6.2 현재 사용자 조회

```http
GET /api/users/me
```

미연결 사용자:

```json
{
  "data": {
    "id": "1",
    "nickname": "서동호",
    "role": "USER",
    "status": "ACTIVE",
    "walletAddress": null
  }
}
```

연결 사용자:

```json
{
  "data": {
    "id": "1",
    "nickname": "서동호",
    "role": "USER",
    "status": "ACTIVE",
    "walletAddress": "0x1234567890abcdef1234567890abcdef12345678"
  }
}
```

### 6.3 입력 DTO

```java
public record LinkWalletRequest(
        @NotBlank
        @Pattern(regexp = "^0x[0-9a-fA-F]{40}$")
        String walletAddress
) {
}
```

Bean Validation은 HTTP 입력을 빠르게 거절하기 위한 방어선이다. 다른 Application 진입점에서도 정책을 보장하기 위해 Domain에서도 동일한 형식 검증과 정규화를 수행한다.

### 6.4 Controller 초안

```java
@Operation(summary = "내 지갑 연결")
@PatchMapping("/me/wallet")
@ResponseStatus(HttpStatus.NO_CONTENT)
public void linkWallet(
        @AuthenticationPrincipal TokenSubject subject,
        @Valid @RequestBody LinkWalletRequest request
) {
    walletLinkService.link(subject.userId(), request.walletAddress());
}
```

기존 Security 설정상 `/api/**`는 인증이 필요하고 PATCH 요청은 CSRF 검증 대상이므로 별도 permit 규칙을 추가하지 않는다.

## 7. 데이터베이스 설계

### 7.1 Migration

파일명:

```text
app/src/main/resources/db/migration/V1_2__add_user_wallet_address.sql
```

SQL 초안:

```sql
ALTER TABLE users
    ADD COLUMN wallet_address varchar(42);

ALTER TABLE users
    ADD CONSTRAINT ck_users_wallet_address_format
    CHECK (
        wallet_address IS NULL
        OR wallet_address ~ '^0x[0-9a-f]{40}$'
    );

CREATE UNIQUE INDEX uk_users_wallet_address
    ON users (wallet_address)
    WHERE wallet_address IS NOT NULL;
```

### 7.2 설계 근거

- OAuth 완료와 PATCH 호출 사이에 주소가 없는 순간이 있으므로 `NULL`을 허용한다.
- 애플리케이션은 입력을 소문자로 변환하고 DB CHECK는 소문자만 허용한다.
- PostgreSQL unique index는 동시 요청에서도 주소 중복을 막는 최종 방어선이다.
- partial unique index를 사용해 여러 미연결 사용자가 `NULL` 값을 가질 수 있음을 명시한다.
- ERC-20 잔액은 저장하지 않는다. 주소만 사용자 Identity 데이터로 관리한다.

## 8. 도메인 설계

### 8.1 WalletAddress

새 파일:

```text
modules/identity/src/main/java/com/ssafy/aicc/identity/domain/WalletAddress.java
```

책임:

- EVM 주소 문자열 형식 검증
- `Locale.ROOT` 기반 소문자 정규화
- 공백·길이 오류·비 hex 문자 거부

초안:

```java
public final class WalletAddress {

    private static final Pattern FORMAT =
            Pattern.compile("^0x[0-9a-fA-F]{40}$");

    private WalletAddress() {
    }

    public static String normalize(String value) {
        if (value == null || !FORMAT.matcher(value).matches()) {
            throw new IllegalArgumentException("invalid wallet address");
        }
        return value.toLowerCase(Locale.ROOT);
    }
}
```

### 8.2 User

필드:

```java
@Column(name = "wallet_address", length = 42)
private String walletAddress;
```

도메인 동작:

```java
public void linkWallet(String rawWalletAddress, Instant now) {
    if (now == null) {
        throw new IllegalArgumentException("now must not be null");
    }

    String normalized = WalletAddress.normalize(rawWalletAddress);
    if (walletAddress == null) {
        walletAddress = normalized;
        updatedAt = now;
        return;
    }
    if (walletAddress.equals(normalized)) {
        return;
    }
    throw new WalletMismatchException();
}
```

같은 주소 재연결은 Entity 상태를 변경하지 않는 멱등 성공으로 처리한다. setter와 임의 변경 메서드는 제공하지 않는다.

## 9. Application 및 Repository 설계

### 9.1 Repository

```java
boolean existsByWalletAddress(String walletAddress);
```

같은 사용자의 동시 요청을 직렬화하기 위한 잠금 조회를 추가한다.

```java
@Lock(LockModeType.PESSIMISTIC_WRITE)
@Query("select u from User u where u.id = :userId")
Optional<User> findByIdForWalletUpdate(@Param("userId") Long userId);
```

### 9.2 WalletLinkService

새 파일:

```text
modules/identity/src/main/java/com/ssafy/aicc/identity/application/WalletLinkService.java
```

처리 순서:

1. 요청 주소를 `WalletAddress.normalize`로 정규화한다.
2. 사용자 행을 pessimistic lock으로 조회한다.
3. 사용자가 없으면 `UNAUTHENTICATED`를 반환한다.
4. 사용자가 `ACTIVE`가 아니면 `FORBIDDEN`을 반환한다.
5. 현재 주소가 요청 주소와 같으면 멱등 성공한다.
6. 현재 다른 주소가 있으면 `WALLET_MISMATCH`를 반환한다.
7. 다른 사용자가 주소를 사용 중이면 `WALLET_ALREADY_LINKED`를 반환한다.
8. `User.linkWallet`으로 주소를 연결한다.
9. `saveAndFlush`로 DB 제약을 즉시 확인한다.
10. 동시 요청으로 unique 위반이 발생하면 `WALLET_ALREADY_LINKED`로 변환한다.

서비스 초안:

```java
@Service
public class WalletLinkService {

    @Transactional
    public void link(Long userId, String rawWalletAddress) {
        String walletAddress = WalletAddress.normalize(rawWalletAddress);
        User user = userRepository.findByIdForWalletUpdate(userId)
                .orElseThrow(() -> new BusinessException(CommonErrorCode.UNAUTHENTICATED));

        if (user.getStatus() != UserStatus.ACTIVE) {
            throw new BusinessException(CommonErrorCode.FORBIDDEN);
        }
        if (walletAddress.equals(user.getWalletAddress())) {
            return;
        }
        if (user.getWalletAddress() != null) {
            throw new BusinessException(IdentityErrorCode.WALLET_MISMATCH);
        }
        if (userRepository.existsByWalletAddress(walletAddress)) {
            throw new BusinessException(IdentityErrorCode.WALLET_ALREADY_LINKED);
        }

        user.linkWallet(walletAddress, clock.instant());
        try {
            userRepository.saveAndFlush(user);
        } catch (DataIntegrityViolationException exception) {
            throw new BusinessException(IdentityErrorCode.WALLET_ALREADY_LINKED);
        }
    }
}
```

`DataIntegrityViolationException` 전체를 주소 중복으로 바꾸기보다 constraint name을 판별할 수 있으면 `uk_users_wallet_address`일 때만 변환한다. 다른 DB 오류는 숨기지 않는다.

## 10. 조회 응답 변경

`CurrentUserResult`:

```java
public record CurrentUserResult(
        Long userId,
        String nickname,
        UserRole role,
        UserStatus status,
        String walletAddress
) {
}
```

`CurrentUserResponse`:

```java
public record CurrentUserResponse(
        String id,
        String nickname,
        UserRole role,
        UserStatus status,
        String walletAddress
) {
}
```

`CurrentUserQueryService`는 `user.getWalletAddress()`를 결과에 포함한다. 닉네임 수정 응답도 같은 DTO를 사용하므로 지갑 주소가 유지돼야 한다.

## 11. 오류 처리

`IdentityErrorCode`에 다음을 추가한다.

| Error Code | HTTP | 조건 | 메시지 |
| --- | --- | --- | --- |
| `WALLET_ALREADY_LINKED` | 409 | 다른 계정이 해당 주소를 사용 | 이미 다른 계정에 연결된 지갑입니다. |
| `WALLET_MISMATCH` | 409 | 현재 계정에 다른 주소가 연결됨 | 현재 계정에 다른 지갑이 연결되어 있습니다. |
| `VALIDATION_FAILED` | 400 | DTO 주소 형식 오류 | 공통 Validation 메시지 |
| `UNAUTHENTICATED` | 401 | Token의 사용자 행이 없음 | 기존 공통 오류 |
| `FORBIDDEN` | 403 | 정지·탈퇴 사용자 | 기존 공통 오류 |

주소 형식 오류는 별도 Identity Error Code를 만들지 않고 기존 Bean Validation 공통 오류를 사용한다. Domain이 HTTP 외부에서 잘못된 값을 받는 경우에는 `IllegalArgumentException`으로 프로그래밍 오류를 드러낸다.

## 12. 동시성 및 멱등성

### 12.1 같은 사용자의 동시 요청

사용자 행을 `PESSIMISTIC_WRITE`로 조회한다. 먼저 처리된 요청이 주소를 저장하면 다음 요청은 갱신된 주소를 보고 동일 주소면 성공, 다른 주소면 `WALLET_MISMATCH`를 반환한다.

### 12.2 다른 사용자의 같은 주소 요청

두 트랜잭션이 `existsByWalletAddress` 검사에서 모두 false를 볼 수 있다. 따라서 사전 검사는 사용자 친화적인 빠른 오류를 위한 것이고, 실제 무결성은 `uk_users_wallet_address`가 보장한다.

### 12.3 재전송

네트워크에서 204 응답을 잃어 Frontend가 같은 주소로 재호출해도 성공한다. 다른 주소로 요청을 바꿔 재시도하면 충돌로 처리한다.

## 13. 보안 고려사항

이번 구현은 주소의 형식과 유일성만 확인한다. 사용자가 해당 주소의 개인키를 실제로 소유했다는 사실은 증명하지 않는다.

이 때문에 악의적인 사용자가 타인의 주소를 먼저 연결하는 선점 공격을 할 수 있고, 보상이나 작품의 온체인 귀속이 잘못될 수 있다. 데모 범위에서 제외하더라도 제한을 명시해야 한다.

실서비스 전 권장 흐름:

```text
Spring nonce 발급
→ Frontend personal_sign 요청
→ 서명과 주소 제출
→ Spring이 서명자 주소 복구
→ 요청 주소와 비교
→ nonce 1회 소비
→ 지갑 연결
```

후속 구현 시 nonce는 짧은 TTL과 일회성 소비를 적용하고, 서명 메시지에 서비스 도메인·chainId·사용자 ID·만료 시각을 포함한다.

지갑 주소는 공개 블록체인 식별자지만 사용자 계정과 연결되면 개인 식별 가능성이 있으므로 불필요한 로그 출력을 피한다. 인증되지 않은 API에서 사용자의 지갑 주소를 반환하지 않는다.

## 14. 테스트 계획

### 14.1 Domain 테스트

`WalletAddressTest`:

- [ ] 정상 주소를 소문자로 변환한다.
- [ ] 대문자 hex가 포함된 주소를 허용한다.
- [ ] `0x`가 없는 주소를 거부한다.
- [ ] 40자리보다 짧거나 긴 본문을 거부한다.
- [ ] hex가 아닌 문자를 거부한다.
- [ ] 앞뒤 공백이 있는 주소를 거부한다.
- [ ] `null`을 거부한다.

`UserTest`:

- [ ] 미연결 사용자에게 주소를 연결한다.
- [ ] 연결 주소가 소문자로 저장된다.
- [ ] 연결 시 `updatedAt`이 갱신된다.
- [ ] 같은 주소 재연결은 상태를 변경하지 않는다.
- [ ] 다른 주소 재연결을 거부한다.

### 14.2 Application 테스트

`WalletLinkServiceTest`:

- [ ] 정상 연결이 성공한다.
- [ ] 같은 주소 재요청이 성공한다.
- [ ] 현재 사용자의 다른 주소 재연결은 `WALLET_MISMATCH`다.
- [ ] 다른 사용자가 쓰는 주소는 `WALLET_ALREADY_LINKED`다.
- [ ] 존재하지 않는 사용자는 `UNAUTHENTICATED`다.
- [ ] 정지·탈퇴 사용자는 `FORBIDDEN`이다.
- [ ] DB unique 충돌을 `WALLET_ALREADY_LINKED`로 변환한다.

### 14.3 DB 테스트

- [ ] 정상 소문자 주소를 저장한다.
- [ ] 여러 사용자의 `NULL` 주소를 허용한다.
- [ ] 같은 주소 중복을 거부한다.
- [ ] 대문자 주소를 SQL로 직접 저장하면 CHECK 위반이다.
- [ ] 잘못된 길이와 비 hex 문자를 거부한다.

### 14.4 HTTP 통합 테스트

- [ ] 인증 없이 PATCH하면 401이다.
- [ ] CSRF 없이 PATCH하면 403이다.
- [ ] 정상 연결은 204이며 body가 없다.
- [ ] 형식 오류는 400 `VALIDATION_FAILED`다.
- [ ] 다른 계정의 주소는 409 `WALLET_ALREADY_LINKED`다.
- [ ] 이미 연결된 계정의 다른 주소는 409 `WALLET_MISMATCH`다.
- [ ] 연결 전 `/api/users/me`는 `walletAddress: null`을 반환한다.
- [ ] 연결 후 `/api/users/me`는 정규화된 주소를 반환한다.
- [ ] 닉네임 수정 응답에도 기존 지갑 주소가 유지된다.

## 15. 변경 파일 계획

### 15.1 신규 파일

```text
02_Backend/app/src/main/resources/db/migration/V1_2__add_user_wallet_address.sql
02_Backend/app/src/main/java/com/ssafy/aicc/identity/dto/LinkWalletRequest.java
02_Backend/modules/identity/src/main/java/com/ssafy/aicc/identity/domain/WalletAddress.java
02_Backend/modules/identity/src/main/java/com/ssafy/aicc/identity/application/WalletLinkService.java
02_Backend/modules/identity/src/test/java/com/ssafy/aicc/identity/domain/WalletAddressTest.java
02_Backend/modules/identity/src/test/java/com/ssafy/aicc/identity/application/WalletLinkServiceTest.java
```

HTTP·DB 테스트는 기존 테스트 클래스에 추가하거나 책임이 커지면 다음 파일로 분리한다.

```text
02_Backend/app/src/test/java/com/ssafy/aicc/WalletAddressHttpIntegrationTests.java
02_Backend/app/src/test/java/com/ssafy/aicc/WalletAddressMigrationTests.java
```

### 15.2 변경 파일

```text
02_Backend/modules/identity/src/main/java/com/ssafy/aicc/identity/domain/User.java
02_Backend/modules/identity/src/main/java/com/ssafy/aicc/identity/repository/UserRepository.java
02_Backend/modules/identity/src/main/java/com/ssafy/aicc/identity/error/IdentityErrorCode.java
02_Backend/modules/identity/src/main/java/com/ssafy/aicc/identity/application/CurrentUserResult.java
02_Backend/modules/identity/src/main/java/com/ssafy/aicc/identity/application/CurrentUserQueryService.java
02_Backend/app/src/main/java/com/ssafy/aicc/identity/dto/CurrentUserResponse.java
02_Backend/app/src/main/java/com/ssafy/aicc/identity/controller/UserController.java
02_Backend/modules/identity/src/test/java/com/ssafy/aicc/identity/domain/UserTest.java
02_Backend/modules/identity/src/test/java/com/ssafy/aicc/identity/application/CurrentUserQueryServiceTest.java
02_Backend/docs/api-specification.md
02_Backend/docs/database/migration-plan.md
02_Backend/docs/frontend-api-contract.md
```

## 16. 구현 순서

1. `V1_2__add_user_wallet_address.sql`을 작성하고 DB 제약 테스트를 추가한다.
2. `WalletAddress` 정규화·검증과 단위 테스트를 작성한다.
3. `User.walletAddress`, getter, `linkWallet`을 추가한다.
4. Repository에 중복 검사와 잠금 조회를 추가한다.
5. `IdentityErrorCode`에 충돌 오류를 추가한다.
6. `WalletLinkService`와 단위 테스트를 작성한다.
7. `LinkWalletRequest`와 PATCH Controller를 추가한다.
8. `CurrentUserResult`, `CurrentUserResponse`, 조회 서비스를 확장한다.
9. HTTP 통합 테스트를 작성한다.
10. 전체 Backend 테스트를 실행한다.
11. API·DB·Frontend 계약 문서를 현재 구현에 맞게 갱신한다.
12. 이 문서 상태를 `Implemented`로 변경한다.

## 17. 완료 조건

- [ ] `users.wallet_address`가 nullable, unique, 소문자 EVM 주소 제약을 가진다.
- [ ] 로그인 사용자가 CSRF 보호된 API로 지갑을 연결할 수 있다.
- [ ] 정상 주소는 소문자로 저장·반환된다.
- [ ] 같은 주소 재요청은 멱등 성공한다.
- [ ] 기존 계정의 지갑 주소를 다른 주소로 변경할 수 없다.
- [ ] 하나의 주소를 여러 계정에 연결할 수 없다.
- [ ] 미연결 사용자는 `walletAddress: null`을 받는다.
- [ ] 연결 사용자는 `/api/users/me`에서 주소를 확인할 수 있다.
- [ ] 가입 보상이나 외부 Blockchain 호출이 이 브랜치에 포함되지 않는다.
- [ ] Domain, Application, DB, HTTP 테스트가 통과한다.
- [ ] 관련 문서가 갱신된다.

## 18. 미결정 사항

### 18.1 지갑 소유권 검증

데모 전에 `personal_sign` 기반 소유권 검증을 추가할지 결정해야 한다. 이번 Story에서 제외하면 Jira 또는 후속 보안 문서에 기술 부채로 남긴다.

### 18.2 OAuth 제공자 변경 시 계정 연결

현재 `auth_identities`는 `UNIQUE (user_id)` 제약으로 사용자당 하나의 OAuth 제공자만 허용한다. 같은 사람이 다른 OAuth 제공자로 로그인하면 새 계정 생성이 시도되고, 기존 지갑의 unique 제약 때문에 두 번째 계정 연결이 실패한다.

데모에서는 동일한 로그인 제공자를 계속 사용하도록 안내하는 B안을 사용한다. 계정 연결 기능은 이번 Story 범위가 아니다.

## 19. 관련 문서

- Jira: `S15P21A302-219`
- Chain 요청서: `03_Chain/docs/백엔드_연동_요청.md` §1
- API 명세: `02_Backend/docs/api-specification.md`
- Domain 정책: `02_Backend/docs/domain-policy.md`
- DB Migration 계획: `02_Backend/docs/database/migration-plan.md`
- Frontend 계약: `02_Backend/docs/frontend-api-contract.md`
- 공통 오류·응답: `02_Backend/docs/common-api.md`

