import { z } from 'zod'
import { request } from '@/shared/api/client'

/* 지갑 주소를 계정에 붙인다.
 *
 * **OAuth 흐름은 건드리지 않는다.** 소셜 로그인은 `GET /api/auth/{provider}/login` 으로
 * 브라우저를 통째로 보내는 리다이렉트라 요청 본문이 없다 — 주소를 실어 보낼 자리가
 * 애초에 없다. 그래서 복귀한 뒤에 따로 보낸다.
 *
 *   1. 지갑 없이 로그인한다                            (2026-09-18)
 *   2. GET /api/auth/{provider}/login 으로 나간다
 *   3. 콜백 후 프론트로 복귀
 *   4. GET /api/users/me 로 로그인 확인
 *   5. walletAddress 가 비어 있으면 여기를 부른다        ← 이 파일
 *
 * 5번에서 주소를 다시 물어보지 않아도 된다. 복귀 후 페이지가 새로 떠도
 * `eth_accounts` 가 팝업 없이 주소를 복원한다(getConnectedAddress).
 *
 * 4번과 5번 사이에 **계정이 잠시 지갑 없이 존재한다.** 중간에 이탈해도 다음 로그인
 * 때 게이트가 다시 잡아 5번을 수행하므로 자가 치유된다.
 *
 * 서버 계약: `02_Backend/docs/features/wallet-address-design.md` §6, Jira -219
 */

/** 성공은 `204 No Content` 다. 본문이 없으므로 파싱할 것도 없다 */
const LinkWalletAckSchema = z.void()

/** 주소를 계정에 저장한다. 이미 같은 주소가 붙어 있으면 그대로 성공한다(멱등).
 *
 *  던지는 `ApiError` 의 `code` 로 갈린다.
 *    `WALLET_ALREADY_LINKED`  다른 계정이 쓰는 주소
 *    `WALLET_MISMATCH`        이 계정에 이미 다른 주소가 있다
 *    `VALIDATION_ERROR`       형식 불일치
 *
 *  주소는 **소문자로 정규화해서** 보낸다. 서버도 소문자로 저장하므로
 *  대소문자만 다른 값이 중복으로 잡히지 않게 한다. */
export function linkWallet(walletAddress: string) {
  return request('/users/me/wallet', LinkWalletAckSchema, {
    method: 'PATCH',
    body: { walletAddress: walletAddress.toLowerCase() },
  })
}
