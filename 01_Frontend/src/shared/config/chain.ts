import type { Address } from 'viem'

/* 싸피 체인 접속 정보.
 *
 * RPC 는 공개 엔드포인트이고 인증이 없다. 체인 자체의 정의라서 chainId 와 같은
 * 자리에 둔다 — shared/lib/wallet.ts 의 SSAFY_CHAIN_ID_HEX 와 짝이다.
 * 컨트랙트 주소는 배포할 때마다 달라지므로 빌드 인자로 받는다(하드코딩 금지).
 */

/** 인증·API 키 불필요. 블록 탐색기는 없다. */
export const CHAIN_RPC_URL = 'https://rpc.ssafy-blockchain.com'

/** CREW 토큰 주소. 06_Infra 가 CONTRACT_TOKEN_ADDRESS 를 빌드 인자로 넘긴다.
 *  비어 있으면 지갑에 토큰을 등록하는 단계만 건너뛴다 — 연결 자체는 된다. */
export const CREW_TOKEN_ADDRESS = (import.meta.env.VITE_CONTRACT_TOKEN_ADDRESS ?? '') as
  Address | ''

/** PaidUnlock(프롬프트 열람권) 주소. 06_Infra 가 CONTRACT_UNLOCK_ADDRESS 를 넘긴다.
 *
 *  비어 있으면 열람하기 버튼이 눌리지 않는다 — 주소 없이 트랜잭션을 만들면
 *  엉뚱한 곳으로 토큰이 나간다. 없는 편이 조용히 틀리는 것보다 낫다. */
export const PAID_UNLOCK_ADDRESS = (import.meta.env.VITE_CONTRACT_UNLOCK_ADDRESS ?? '') as
  Address | ''

/** MentoringEscrow(멘토링 예치) 주소. 06_Infra 가 CONTRACT_ESCROW_ADDRESS 를 넘긴다.
 *
 *  비어 있으면 멘토링 요청 버튼이 눌리지 않는다. 주소 없이 예치를 만들면 토큰이
 *  엉뚱한 곳으로 가고, 그건 되돌릴 수 없다. */
export const MENTORING_ESCROW_ADDRESS = (import.meta.env.VITE_CONTRACT_ESCROW_ADDRESS ?? '') as
  Address | ''
