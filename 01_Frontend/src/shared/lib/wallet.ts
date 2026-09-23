import {
  decodeFunctionResult,
  encodeFunctionData,
  formatUnits,
  getAddress,
  keccak256,
  parseUnits,
  toHex,
  type Address,
  type Hex,
} from 'viem'

/* 지갑 연결 — 싸피 체인 자동 추가/전환 + CREW 토큰 자동 등록. 기능명세서 §6-8, S15P21A302-155
 *
 * v11 네트워크 변경(2026-09-10)으로 가스 대납(EIP-712 릴레이)이 사라졌다. 유저는
 * MetaMask로 컨트랙트를 직접 호출한다 — 이 파일은 그 전제가 되는 것들만 다룬다.
 *   (1) 싸피 체인을 지갑에 추가한다 (EIP-3085, wallet_addEthereumChain)
 *   (2) 싸피 체인으로 전환을 요청한다 (wallet_switchEthereumChain) — 지갑에 아직
 *       없으면(에러코드 4902) (1)의 추가 흐름으로 자동 폴백한다
 *   (3) CREW 토큰을 지갑 토큰 목록에 표시한다 (EIP-747, wallet_watchAsset) —
 *       안 하면 유저가 토큰을 받아도 MetaMask에 안 보여서 "안 들어왔다"고 오해한다
 *       (블록체인 파트 결정 논의, 2026-09-10)
 *   (4) 유저가 지갑에서 직접 네트워크를 바꾼 경우를 감지한다 (chainChanged 구독)
 *
 * 실제 컨트랙트 함수 호출(투표/생성/구매 서명·전송)은 각 기능이 필요한 시점에
 * viem WalletClient로 따로 한다 — 여기서는 다루지 않는다.
 *
 * window.ethereum 호출부와 순수 파라미터 조립을 분리했다 — merkle.ts와 같은 이유로,
 * 브라우저 없이도(vitest) 파라미터 조립 로직을 테스트할 수 있게 하기 위해서다.
 */

/** 싸피 체인 chainId. 10진 31221 = 0x79f5 (실측: 블록체인 파트 결정 논의, 2026-09-10). */
export const SSAFY_CHAIN_ID_DECIMAL = 31221
export const SSAFY_CHAIN_ID_HEX: Hex = '0x79f5'

/** EIP-3085 wallet_addEthereumChain 파라미터. */
export interface AddChainParams {
  chainId: Hex
  chainName: string
  nativeCurrency: { name: string; symbol: string; decimals: number }
  rpcUrls: string[]
  blockExplorerUrls: string[]
}

/**
 * ⚠ nativeCurrency의 name/symbol은 싸피 측 확정값을 아직 못 구했다. 가스비가 0원이라
 * (gasPrice=0, 실측 확인) 결제 로직에는 영향이 없지만 MetaMask UI에 그대로 노출되니,
 * 확정되는 대로 여기 두 값만 고치면 된다.
 */
export function buildAddSsafyChainParams(rpcUrl: string): AddChainParams {
  return {
    chainId: SSAFY_CHAIN_ID_HEX,
    chainName: 'SSAFY Network',
    nativeCurrency: { name: 'SSAFY', symbol: 'SSAFY', decimals: 18 },
    rpcUrls: [rpcUrl],
    // 블록 탐색기 없음(실측 확인, 결정 1). 보완책은 /verify 화면의 RPC 원본 노출 + curl 복사 버튼.
    blockExplorerUrls: [],
  }
}

/** EIP-747 wallet_watchAsset 파라미터. addEthereumChain과 달리 배열로 감싸지 않는다. */
export interface WatchAssetParams {
  type: 'ERC20'
  options: {
    address: Address
    symbol: string
    decimals: number
    image?: string
  }
}

export function buildWatchCrewAssetParams(tokenAddress: Address): WatchAssetParams {
  return {
    type: 'ERC20',
    options: {
      address: tokenAddress,
      symbol: 'CREW',
      decimals: 18,
    },
  }
}

/** CREW 소수점. 컨트랙트 `decimals()` 와 같아야 한다 */
export const CREW_DECIMALS = 18

/** `CrewToken.spend()` 가 받는 유일한 reason. 다른 값을 넣으면 컨트랙트가
 *  `InvalidSpendReason` 으로 거부한다. 열람·멘토링은 각자의 컨트랙트를 쓴다 */
export const SPEND_REASON: Hex = keccak256(toHex('AI_STUDIO_GENERATE'))

const SPEND_ABI = [
  {
    type: 'function',
    name: 'spend',
    stateMutability: 'nonpayable',
    inputs: [
      { name: 'amount', type: 'uint256' },
      { name: 'reason', type: 'bytes32' },
    ],
    outputs: [],
  },
] as const

export interface SpendTransaction {
  from: Address
  to: Address
  data: Hex
}

/** 스튜디오 생성 대금을 태우는 트랜잭션을 조립한다.
 *
 *  **소각이다.** 운영자에게 가는 게 아니라 총발행량에서 빠진다 — 스튜디오 생성은
 *  받는 사람이 없는 소비라서 그렇다(기술 스펙 2-4).
 *
 *  gasPrice 를 싣지 않는다. 이 체인은 0 을 요구하고 값을 넣으면 거부한다.
 *  amount 는 사람이 읽는 단위(25) 로 받아 여기서 wei 로 바꾼다. */
export function buildSpendTransaction(
  tokenAddress: Address,
  from: Address,
  amount: number,
): SpendTransaction {
  return {
    from,
    to: tokenAddress,
    data: encodeFunctionData({
      abi: SPEND_ABI,
      functionName: 'spend',
      args: [parseUnits(String(amount), CREW_DECIMALS), SPEND_REASON],
    }),
  }
}

const BALANCE_OF_ABI = [
  {
    type: 'function',
    name: 'balanceOf',
    stateMutability: 'view',
    inputs: [{ name: 'owner', type: 'address' }],
    outputs: [{ name: '', type: 'uint256' }],
  },
] as const

export function buildBalanceOfCalldata(owner: Address): Hex {
  return encodeFunctionData({ abi: BALANCE_OF_ABI, functionName: 'balanceOf', args: [owner] })
}

/** 0x...(32바이트) → 사람이 읽는 수량. 18자리를 잘라 소수로 만든다 */
export function parseBalanceResult(result: Hex): number {
  const raw = decodeFunctionResult({ abi: BALANCE_OF_ABI, functionName: 'balanceOf', data: result })
  return Number(formatUnits(raw, CREW_DECIMALS))
}

/** CREW 잔액을 체인에서 직접 읽는다.
 *
 *  **정본이 체인이라서 그렇다.** 백엔드에 잔액을 두지 않기로 했고(-221), 실제로
 *  `GET /api/users/me` 계약에 `tokenBalance` 가 없다(2026-09-15 확인).
 *
 *  지갑이 없어도 된다 — 공개 RPC 로 읽기만 하므로 MetaMask 가 필요 없다.
 *
 *  ⚠ 이 값은 **확정 잔액**이다. 스튜디오 생성 중인 pending 홀드는 아직 체인에
 *     반영되지 않아 여기 안 보인다. 화면에 쓸 값은
 *         가용 잔액 = 이 값 − 그 유저의 pending 홀드 합계
 *     이고, 홀드는 서버가 들고 있다(-222, 미구현). 그래서 아직 화면의
 *     `me.tokenBalance` 를 이걸로 바꾸지 않았다 — 바꾸면 홀드를 무시한
 *     숫자가 떠서 "잔액이 있는데 왜 안 되냐" 가 된다. */
export async function readCrewBalance(
  rpcUrl: string,
  tokenAddress: Address,
  owner: Address,
): Promise<number> {
  const res = await fetch(rpcUrl, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({
      jsonrpc: '2.0',
      id: 1,
      method: 'eth_call',
      params: [{ to: tokenAddress, data: buildBalanceOfCalldata(owner) }, 'latest'],
    }),
  })
  const json = (await res.json()) as { result?: Hex; error?: { message?: string } }
  if (json.error) throw new Error(json.error.message ?? 'RPC 오류')
  if (!json.result) throw new Error('RPC 응답이 비어 있습니다')
  return parseBalanceResult(json.result)
}

/* 프롬프트 열람권 구매 (-239, 2026-09-16).
 *
 * **서명이 두 번이다.** PaidUnlock.purchase 가 transferFrom 을 쓰므로 표준 ERC-20
 * 2단계 승인을 거친다 — 먼저 approve, 그다음 purchase.
 *
 *     1차  CrewToken.approve(PaidUnlock, 가격)
 *     2차  PaidUnlock.purchase(workId)      → 토큰이 창작자에게 즉시 이동
 *
 * 소각(spend)은 한 번인데 이건 두 번이다. 소각은 자기 잔고를 태우는 거라 남의
 * 허락이 필요 없지만, 구매는 PaidUnlock 이 내 잔고에서 빼 가는 거라서 그렇다.
 */

const APPROVE_ABI = [
  {
    type: 'function',
    name: 'approve',
    stateMutability: 'nonpayable',
    inputs: [
      { name: 'spender', type: 'address' },
      { name: 'amount', type: 'uint256' },
    ],
    outputs: [{ name: '', type: 'bool' }],
  },
] as const

const ALLOWANCE_ABI = [
  {
    type: 'function',
    name: 'allowance',
    stateMutability: 'view',
    inputs: [
      { name: 'owner', type: 'address' },
      { name: 'spender', type: 'address' },
    ],
    outputs: [{ name: '', type: 'uint256' }],
  },
] as const

const PURCHASE_ABI = [
  /** `mapping(uint256 => Listing) public prompts` 의 자동 getter.
   *  `PaidUnlock.sol:31`. 사기 전에 등록 여부를 보려고 둔다 */
  {
    type: 'function',
    name: 'prompts',
    stateMutability: 'view',
    inputs: [{ name: 'workId', type: 'uint256' }],
    outputs: [
      { name: 'creator', type: 'address' },
      { name: 'price', type: 'uint256' },
    ],
  },
  {
    type: 'function',
    name: 'listPrompt',
    stateMutability: 'nonpayable',
    inputs: [
      { name: 'workId', type: 'uint256' },
      { name: 'price', type: 'uint256' },
    ],
    outputs: [],
  },
  {
    type: 'function',
    name: 'purchase',
    stateMutability: 'nonpayable',
    inputs: [{ name: 'workId', type: 'uint256' }],
    outputs: [],
  },
] as const

/** 승인 트랜잭션. **딱 필요한 만큼만 승인한다.**
 *
 *  무한 승인(MaxUint256)이 흔한 관행이지만 쓰지 않는다 — PaidUnlock 이 뚫리면
 *  지갑 잔액 전부가 나간다. 120 T 를 사려고 전 재산을 맡길 이유가 없다.
 *  대신 살 때마다 승인이 필요하다. */
export function buildApproveTransaction(
  tokenAddress: Address,
  from: Address,
  spender: Address,
  /** CREW 단위 금액 **문자열**. 숫자로 받지 않는다 — 18자리 소수를 곱하면
   *  80 CREW 가 8×10^19 이 되는데 JS 숫자는 9×10^15 까지만 정확하다.
   *  서버가 내려주는 값도 문자열이다 (`schema.ts` 의 `price: z.string()`). */
  amount: string,
): SpendTransaction {
  return {
    from,
    to: tokenAddress,
    data: encodeFunctionData({
      abi: APPROVE_ABI,
      functionName: 'approve',
      args: [spender, parseUnits(amount, CREW_DECIMALS)],
    }),
  }
}

/** 구매 트랜잭션. 승인이 먼저 있어야 한다 — 없으면 transferFrom 이 revert 한다. */
export function buildPurchaseTransaction(
  paidUnlockAddress: Address,
  from: Address,
  workId: string,
): SpendTransaction {
  return {
    from,
    to: paidUnlockAddress,
    data: encodeFunctionData({
      abi: PURCHASE_ABI,
      functionName: 'purchase',
      args: [BigInt(workId)],
    }),
  }
}

const ESCROW_ABI = [
  /** `mapping(address => mapping(uint8 => MentorConfig)) public configs` 의 자동 getter.
   *  `MentoringEscrow.sol:77`. 서명 전에 `active` 를 보려고 둔다 */
  {
    type: 'function',
    name: 'configs',
    stateMutability: 'view',
    inputs: [
      { name: 'mentor', type: 'address' },
      { name: 'styleId', type: 'uint8' },
    ],
    outputs: [
      { name: 'price', type: 'uint256' },
      { name: 'dailyCap', type: 'uint16' },
      { name: 'active', type: 'bool' },
    ],
  },
  {
    type: 'function',
    name: 'request',
    stateMutability: 'nonpayable',
    inputs: [
      { name: 'mentor', type: 'address' },
      { name: 'styleId', type: 'uint8' },
    ],
    outputs: [{ name: 'id', type: 'uint256' }],
  },
  {
    type: 'function',
    name: 'setConfig',
    stateMutability: 'nonpayable',
    inputs: [
      { name: 'styleId', type: 'uint8' },
      { name: 'price', type: 'uint256' },
      { name: 'dailyCap', type: 'uint16' },
      { name: 'active', type: 'bool' },
    ],
    outputs: [],
  },
  {
    type: 'function',
    name: 'decline',
    stateMutability: 'nonpayable',
    inputs: [{ name: 'id', type: 'uint256' }],
    outputs: [],
  },
] as const

/** 멘토링 예치. **승인이 먼저 있어야 한다** — 컨트랙트가 `transferFrom` 으로 끌어간다.
 *
 *  금액을 안 넘긴다. 컨트랙트가 **호출 시점의 멘토 설정값**으로 잠그고 그 값을
 *  이벤트에 박는다. 화면이 금액을 정하면 멘토가 값을 바꾼 사이 어긋난다. */
export function buildMentoringRequestTransaction(
  escrowAddress: Address,
  from: Address,
  mentorAddress: Address,
  /** `tags.id`. 컨트랙트가 uint8 로 받으므로 255 를 넘으면 안 된다 */
  styleId: number,
): SpendTransaction {
  return {
    from,
    to: escrowAddress,
    data: encodeFunctionData({
      abi: ESCROW_ABI,
      functionName: 'request',
      args: [mentorAddress, styleId],
    }),
  }
}

/**
 * 멘토 설정을 체인에 올린다.
 *
 * **이게 없으면 예치 자체가 안 된다.** `configs` 의 기본값이 `active = false` 라
 * 컨트랙트가 `MentorInactive` 로 되돌린다 — 멘토가 한 번도 안 올리면 그 멘토에게
 * 오는 모든 요청이 첫 서명에서 죽는다.
 *
 * **화풍마다 따로다.** 컨트랙트가 `configs[mentor][styleId]` 로 잡고 있어서 한 번에
 * 여러 화풍을 켤 방법이 없다. 자격이 있는 화풍 수만큼 서명한다.
 */
export function buildMentoringSetConfigTransaction(
  escrowAddress: Address,
  from: Address,
  /** `tags.id`. 컨트랙트가 uint8 이라 255 를 넘으면 안 된다 */
  styleId: number,
  /** CREW 단위 금액 **문자열**. 컨트랙트가 1~1000 T 로 막는다 */
  price: string,
  /** 하루 최대 수신. 컨트랙트가 1~10 으로 막는다 */
  dailyCap: number,
  active: boolean,
): SpendTransaction {
  return {
    from,
    to: escrowAddress,
    data: encodeFunctionData({
      abi: ESCROW_ABI,
      functionName: 'setConfig',
      args: [styleId, parseUnits(price, CREW_DECIMALS), dailyCap, active],
    }),
  }
}

/** 멘토링 거절. **멘토 본인만 부를 수 있다** — 컨트랙트가 `NotMentor` 로 막는다.
 *
 *  그래서 서버가 대신 못 하고 멘토가 직접 서명한다. 접근제어가 없으면 아무나 남의
 *  요청을 취소시켜 멘토 수입을 막을 수 있다. */
export function buildMentoringDeclineTransaction(
  escrowAddress: Address,
  from: Address,
  /** 컨트랙트가 발급한 요청 번호. 서버가 `Requested` 이벤트에서 읽어 들고 있다 */
  escrowRequestId: string,
): SpendTransaction {
  return {
    from,
    to: escrowAddress,
    data: encodeFunctionData({
      abi: ESCROW_ABI,
      functionName: 'decline',
      args: [BigInt(escrowRequestId)],
    }),
  }
}

/** 이 작품의 프롬프트가 체인에 판매 등록돼 있나.
 *
 *  **사기 전에 본다.** `PaidUnlock.prompts[workId].creator` 가 0 주소면 `purchase` 가
 *  `NotListed` 로 되돌린다. 우리 DB 의 「판매 중」은 체인과 별개라, DB 만 보고 버튼을
 *  열어 두면 승인까지 서명받고 가스를 태운 끝에 「트랜잭션 실패」만 뜬다 —
 *  2026-09-23 에 실제로 그랬다.
 *
 *  못 읽으면(null) 막지 않는다. RPC 장애로 멀쩡한 구매를 막을 이유가 없다 */
export async function readPromptListing(
  rpcUrl: string,
  unlockAddress: Address,
  workId: string,
): Promise<{ creator: Address; price: number } | null> {
  const res = await fetch(rpcUrl, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({
      jsonrpc: '2.0',
      id: 1,
      method: 'eth_call',
      params: [
        {
          to: unlockAddress,
          data: encodeFunctionData({
            abi: PURCHASE_ABI,
            functionName: 'prompts',
            args: [BigInt(workId)],
          }),
        },
        'latest',
      ],
    }),
  })
  const json = (await res.json()) as { result?: Hex }
  if (!json.result) return null

  const [creator, price] = decodeFunctionResult({
    abi: PURCHASE_ABI,
    functionName: 'prompts',
    data: json.result,
  })
  return { creator, price: Number(formatUnits(price, CREW_DECIMALS)) }
}

/** 창작자가 프롬프트 열람가를 체인에 등록한다.
 *
 *  **한 번 올리면 못 바꾼다.** 컨트랙트가 `AlreadyListed` 로 막는다 — 값을 고치려면
 *  컨트랙트를 다시 배포해야 한다. 그래서 화면이 올리기 전에 한 번 더 확인한다.
 *
 *  **대리 등록이 안 된다.** `msg.sender` 가 그대로 creator 로 박히므로 서버가 대신
 *  해줄 수 없다. 창작자 본인이 서명해야 한다. */
export function buildListPromptTransaction(
  unlockAddress: Address,
  from: Address,
  workId: string,
  /** CREW 단위 금액 **문자열** */
  price: string,
): SpendTransaction {
  return {
    from,
    to: unlockAddress,
    data: encodeFunctionData({
      abi: PURCHASE_ABI,
      functionName: 'listPrompt',
      args: [BigInt(workId), parseUnits(price, CREW_DECIMALS)],
    }),
  }
}

/** 멘토가 이 화풍에 예치를 받겠다고 체인에 올려 뒀나.
 *
 *  **서명을 청하기 전에 본다.** `configs` 의 기본값이 `active = false` 라, 멘토가
 *  한 번도 `setConfig` 를 안 했으면 `request` 가 `MentorInactive` 로 되돌린다.
 *  그걸 모르고 서명을 받으면 사용자는 가스만 태우고 「트랜잭션 실패」만 본다 —
 *  실제로 그랬다(2026-09-23). 읽기는 공짜이므로 먼저 확인한다. */
export async function readMentorConfig(
  rpcUrl: string,
  escrowAddress: Address,
  mentor: Address,
  styleId: number,
): Promise<{ price: number; dailyCap: number; active: boolean } | null> {
  const res = await fetch(rpcUrl, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({
      jsonrpc: '2.0',
      id: 1,
      method: 'eth_call',
      params: [
        {
          to: escrowAddress,
          data: encodeFunctionData({
            abi: ESCROW_ABI,
            functionName: 'configs',
            args: [mentor, styleId],
          }),
        },
        'latest',
      ],
    }),
  })
  const json = (await res.json()) as { result?: Hex; error?: unknown }
  // 읽기가 실패하면 **막지 않는다.** RPC 장애로 멀쩡한 요청을 세우면 안 된다
  if (!json.result) return null

  const [price, dailyCap, active] = decodeFunctionResult({
    abi: ESCROW_ABI,
    functionName: 'configs',
    data: json.result,
  })
  return { price: Number(formatUnits(price, CREW_DECIMALS)), dailyCap, active }
}

/** 영수증이 나올 때까지 폴링한다.
 *
 *  이 체인에는 블록 탐색기가 없어서 사용자가 스스로 확인할 방법이 없다.
 *  화면이 대신 기다려줘야 한다.
 *
 *  **서버에 알리기 전에도 기다려야 한다.** 서버는 영수증을 못 찾으면 409 로
 *  되돌리는데(`MentoringAskService.verifyEscrow`), 보내자마자 부르면 그게 거의
 *  항상이다 — 멘토링 요청이 그래서 통째로 막혀 있었다. */
export async function waitForReceipt(
  rpcUrl: string,
  hash: Hex,
  opts: { timeoutMs?: number; intervalMs?: number; revertMessage?: string } = {},
): Promise<void> {
  const deadline = Date.now() + (opts.timeoutMs ?? 60_000)

  while (Date.now() < deadline) {
    const res = await fetch(rpcUrl, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({
        jsonrpc: '2.0',
        id: 1,
        method: 'eth_getTransactionReceipt',
        params: [hash],
      }),
    })
    const json = (await res.json()) as { result?: { status?: Hex } | null }

    if (json.result) {
      // status 0x0 은 revert 다. 토큰은 안 나갔지만 하려던 일도 안 됐다
      if (json.result.status === '0x0') {
        throw new Error(opts.revertMessage ?? '체인에서 거부됐습니다')
      }
      return
    }

    await new Promise((r) => setTimeout(r, opts.intervalMs ?? 2_000))
  }

  /* 시간이 지나도 영수증이 없으면 **실패로 단정하지 않는다.** 늦게 실릴 수도
     있어서, 다시 하라고 하면 이중 결제가 된다. 새로고침을 안내한다 */
  throw new Error('처리가 길어지고 있습니다. 잠시 후 새로고침해 확인해주세요')
}

/** 이미 승인해 둔 금액을 읽는다.
 *
 *  **승인을 건너뛰기 위해서다.** 사용자가 1차 승인만 하고 2차에서 거부했다가
 *  다시 누르는 경우가 있다. 그때 또 승인을 요구하면 팝업이 두 번 뜨고 승인이
 *  중복 쌓인다. 남아 있는 승인이 가격 이상이면 바로 구매로 간다. */
export async function readAllowance(
  rpcUrl: string,
  tokenAddress: Address,
  owner: Address,
  spender: Address,
): Promise<number> {
  const res = await fetch(rpcUrl, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({
      jsonrpc: '2.0',
      id: 1,
      method: 'eth_call',
      params: [
        {
          to: tokenAddress,
          data: encodeFunctionData({
            abi: ALLOWANCE_ABI,
            functionName: 'allowance',
            args: [owner, spender],
          }),
        },
        'latest',
      ],
    }),
  })
  const json = (await res.json()) as { result?: Hex; error?: { message?: string } }
  if (json.error) throw new Error(json.error.message ?? 'RPC 오류')
  if (!json.result) throw new Error('RPC 응답이 비어 있습니다')
  const raw = decodeFunctionResult({
    abi: ALLOWANCE_ABI,
    functionName: 'allowance',
    data: json.result,
  })
  return Number(formatUnits(raw, CREW_DECIMALS))
}

export class WalletNotFoundError extends Error {
  constructor() {
    super('MetaMask가 설치되어 있지 않습니다.')
    this.name = 'WalletNotFoundError'
  }
}

/** 설치 안내에 쓰는 공식 배포 주소. 화면마다 문자열을 베끼면 한 곳만 고쳐지고 끝난다. */
export const METAMASK_DOWNLOAD_URL = 'https://metamask.io/download/'

/** EIP-1193 규정 코드. 유저가 지갑 팝업에서 취소를 눌렀을 때 온다. */
const USER_REJECTED_ERROR_CODE = 4001

/** 유저가 취소한 것과 진짜 실패는 다르게 다뤄야 한다 — 취소에 오류 메시지를 띄우면 안 된다. */
export class WalletRejectedError extends Error {
  constructor() {
    super('지갑에서 취소했습니다.')
    this.name = 'WalletRejectedError'
  }
}

/* EIP-1474 규정 코드. **이미 대기 중인 요청이 있다**는 뜻이다.
 *
 * MetaMask 는 origin 당 `wallet_requestPermissions` 를 하나만 받는다. 창이 떠 있는
 * 동안 또 부르면 이 코드로 즉시 거절한다.
 *
 * **실패가 아니다.** 사용자가 아직 답을 안 했을 뿐이고, 그 창에서 승인하면 연결된다.
 * 그래서 「실패했습니다」로 뭉개면 안 된다 — 창은 눈앞에 떠 있는데 실패했다고 하니
 * 사용자는 창을 닫아 버린다.
 *
 * ⚠ **새로고침해도 안 풀린다.** 그 요청을 처리해야 풀린다. 그래서 문구가
 *   「다시 시도하세요」가 아니라 「확장 아이콘을 눌러 마저 진행하세요」여야 한다. */
const REQUEST_ALREADY_PENDING_ERROR_CODE = -32002

/** 이미 뜬 지갑 창을 가리킨다. 취소도 실패도 아니라 **대기**다. */
export class WalletRequestPendingError extends Error {
  constructor() {
    super('지갑 창이 이미 열려 있습니다.')
    this.name = 'WalletRequestPendingError'
  }
}

export function isRequestAlreadyPendingError(error: unknown): error is ProviderRpcError {
  return (
    typeof error === 'object' &&
    error !== null &&
    'code' in error &&
    (error as ProviderRpcError).code === REQUEST_ALREADY_PENDING_ERROR_CODE
  )
}

/** EIP-3085/3326 규정 에러코드. 지갑에 그 체인이 아직 추가되지 않았을 때 지갑이 돌려준다. */
const CHAIN_NOT_ADDED_ERROR_CODE = 4902

/** wallet_switchEthereumChain이 던지는 에러. code만 있으면 되므로 최소한으로만 잡는다. */
interface ProviderRpcError {
  code: number
  message?: string
}

function isChainNotAddedError(error: unknown): error is ProviderRpcError {
  return (
    typeof error === 'object' &&
    error !== null &&
    'code' in error &&
    (error as ProviderRpcError).code === CHAIN_NOT_ADDED_ERROR_CODE
  )
}

/** EIP-3326 wallet_switchEthereumChain 파라미터. */
export interface SwitchChainParams {
  chainId: Hex
}

export function buildSwitchSsafyChainParams(): SwitchChainParams {
  return { chainId: SSAFY_CHAIN_ID_HEX }
}

interface Eip1193Provider {
  request: (args: { method: string; params?: unknown }) => Promise<unknown>
  on: (event: string, handler: (...args: unknown[]) => void) => void
  removeListener: (event: string, handler: (...args: unknown[]) => void) => void
}

/** window.ethereum 유무만 본다. 프로젝트에 전역 ethereum 타입 선언이 없어서
 *  캐스팅 지점을 이 함수 하나로 모은다. */
function getProvider(): Eip1193Provider {
  const eth = (window as unknown as { ethereum?: Eip1193Provider }).ethereum
  if (!eth) throw new WalletNotFoundError()
  return eth
}

/** 있으면 돌려주고 없으면 null. getProvider 와 달리 던지지 않는다 —
 *  "설치돼 있나?" 는 정상 분기지 예외가 아니다. */
export function findProvider(): Eip1193Provider | null {
  return (window as unknown as { ethereum?: Eip1193Provider }).ethereum ?? null
}

export function isUserRejectedError(error: unknown): error is ProviderRpcError {
  return (
    typeof error === 'object' &&
    error !== null &&
    'code' in error &&
    (error as ProviderRpcError).code === USER_REJECTED_ERROR_CODE
  )
}

/* 표시용 주소 — EIP-55 체크섬.
 *
 * **서버와 지갑이 같은 주소를 다르게 적는다.** 백엔드는 소문자로 정규화해서
 * 저장하고(대소문자만 다른 값이 중복으로 잡히지 않게), MetaMask 는 EIP-55
 * 체크섬(대소문자 섞인 형태)으로 보여준다. 같은 주소인데 화면에서 달라 보이면
 * 사용자는 「내 지갑이 아닌가」로 읽는다.
 *
 * 그래서 **그리기 직전에 한 번 체크섬으로 되돌린다.** 서버로 보낼 때는
 * 그대로 소문자다 — 저장 형식은 저장하는 쪽이 정한다(linkWallet).
 *
 * 체크섬은 덤으로 오타도 잡는다. 한 글자가 바뀌면 대소문자 패턴이 어긋난다.
 *
 * 주소가 아닌 값이 들어오면 손대지 않고 돌려준다 — 여기서 던지면
 * 주소 한 줄 때문에 화면이 통째로 빈다. */
export function toDisplayAddress(address: string): string {
  try {
    return getAddress(address)
  } catch {
    return address
  }
}

/* 주소를 줄여 쓴다.
 *
 * 42 자를 그대로 두면 줄을 넘기거나 옆 값을 밀어낸다. 앞 6 자와 뒤 4 자면
 * 사람이 자기 지갑인지 알아보는 데 충분하다 — 지갑·탐색기가 쓰는 관행이다.
 *
 * **대조용으로 쓰라고 만든 게 아니다.** 같은 앞뒤를 가진 주소를 만드는 건
 * 어렵지 않으므로, 확인이 필요한 자리에는 전체를 복사하게 한다. */
export function shortenAddress(address: string, lead = 6, tail = 4): string {
  const shown = toDisplayAddress(address)
  if (shown.length <= lead + tail + 1) return shown
  return `${shown.slice(0, lead)}…${shown.slice(-tail)}`
}

/* 연결 해제.
 *
 * **지갑을 "끊는" API 는 없다.** 연결은 지갑이 사이트에 준 권한이라
 * 사이트가 일방적으로 없앨 수 없고, 되돌릴 수 있는 건 권한 철회뿐이다.
 * `wallet_revokePermissions` 는 EIP-2255 확장이라 지원하는 지갑이 제한적이다.
 *
 * 그래서 두 겹으로 둔다. 철회가 되면 다음 연결에서 팝업이 다시 뜨고,
 * 안 되면 최소한 화면에서는 잊는다 — 호출한 쪽이 상태를 비우면 된다.
 * 돌려주는 값은 "지갑 쪽에서도 끊겼는가"다. */
export async function revokeWalletPermissions(): Promise<boolean> {
  const provider = findProvider()
  if (!provider) return false
  try {
    await provider.request({
      method: 'wallet_revokePermissions',
      params: [{ eth_accounts: {} }],
    })
    return true
  } catch {
    // 지원 안 하거나 유저가 취소했다. 화면 상태만 비우는 것으로 만족한다
    return false
  }
}

/** MetaMask 설치 여부. 가입·로그인 게이트가 가장 먼저 보는 값이다 (S15P21A302-155). */
export function isWalletInstalled(): boolean {
  return findProvider() !== null
}

/**
 * 지갑 연결을 요청한다 — **팝업이 뜬다.** 유저의 명시적 행동(버튼 클릭)에만 불러야 한다.
 * 페이지 진입만으로 부르면 MetaMask 가 스팸으로 취급해 이후 요청을 무시한다.
 */
export async function requestAccounts(): Promise<Address> {
  /* **동시에 터진 요청을 하나로 합친다.**
   *
   * `useWalletConnection` 을 쓰는 데가 넷이고(네브바 Nudge · 지갑 화면 ·
   * 스튜디오 게이트 · WalletRequired) 각자 자기 `busy` 를 들고 있다. 네브바
   * Nudge 는 모든 서비스 페이지에 떠 있어서, 지갑 화면에는 연결 버튼이 둘이다.
   * 한쪽을 눌러도 다른 쪽은 안 잠긴다.
   *
   * 그 상태로 둘이 부르면 **뒤엣것이 -32002 로 즉시 튕기고**, 앞엣것이 띄운
   * 창은 멀쩡히 떠 있는데 화면에는 「지갑 연결에 실패했습니다」가 뜬다.
   *
   * 여기서 합치면 두 번째 호출은 새 요청을 만들지 않고 **같은 약속을 기다린다.**
   * 승인 한 번이면 둘 다 같은 주소를 받는다.
   *
   * `shared/api/client.ts` 의 `refreshOnce()` 와 같은 꼴이다. */
  pending ??= ask().finally(() => {
    pending = null
  })
  return pending
}

/** 진행 중인 연결 요청. 컴포넌트 밖에 둔다 — 훅 인스턴스마다 세면 뚫린다 */
let pending: Promise<Address> | null = null

async function ask(): Promise<Address> {
  const provider = getProvider()
  try {
    const accounts = (await provider.request({ method: 'eth_requestAccounts' })) as Address[]
    const first = accounts?.[0]
    if (!first) throw new WalletRejectedError()
    return first
  } catch (error) {
    if (isUserRejectedError(error)) throw new WalletRejectedError()
    /* 우리가 합치기 전에 남은 요청일 수 있다 — 지난 방문에서 창을 닫아 두면
       MetaMask 는 그 요청을 들고 있고, 새로고침해도 사라지지 않는다 */
    if (isRequestAlreadyPendingError(error)) throw new WalletRequestPendingError()
    throw error
  }
}

/**
 * 이미 연결돼 있으면 주소를, 아니면 null 을 돌려준다. **팝업을 띄우지 않는다** —
 * eth_accounts 는 이미 승인된 계정만 조용히 알려준다. 새로고침 후 상태 복원용.
 */
export async function getConnectedAddress(): Promise<Address | null> {
  const provider = findProvider()
  if (!provider) return null
  const accounts = (await provider.request({ method: 'eth_accounts' })) as Address[]
  return accounts?.[0] ?? null
}

/** 지금 지갑이 붙어 있는 체인. 10진수로 돌려준다 — 지갑은 16진 문자열로 준다. */
export async function getCurrentChainId(): Promise<number | null> {
  const provider = findProvider()
  if (!provider) return null
  const hex = (await provider.request({ method: 'eth_chainId' })) as Hex
  return Number.parseInt(hex, 16)
}

/**
 * 유저가 지갑에서 계정을 바꾸거나 연결을 끊는 경우를 감지한다. 콜백은 새 주소(없으면 null)를
 * 받는다. 구독하지 않으면 화면이 옛 주소를 들고 있게 된다. 반환값을 부르면 해제한다.
 */
export function subscribeToAccountsChanged(
  callback: (address: Address | null) => void,
): () => void {
  // 지갑이 없으면 구독할 대상이 없을 뿐 오류가 아니다. 던지면 설치 안내 화면조차
  // 못 그린다 — 미설치 방문자가 에러를 보게 된다.
  const provider = findProvider()
  if (!provider) return () => {}
  const handler = (...args: unknown[]) => {
    const accounts = args[0] as Address[] | undefined
    callback(accounts?.[0] ?? null)
  }
  provider.on('accountsChanged', handler)
  return () => provider.removeListener('accountsChanged', handler)
}

/** 싸피 체인을 지갑에 추가한다. 이미 추가돼 있으면 MetaMask가 스위치만 한다. */
export async function addSsafyChain(rpcUrl: string): Promise<void> {
  const provider = getProvider()
  await provider.request({
    method: 'wallet_addEthereumChain',
    params: [buildAddSsafyChainParams(rpcUrl)],
  })
}

/** CREW를 지갑 토큰 목록에 등록한다. 유저가 거절하면 false, 등록하면 true를 돌려준다. */
export async function watchCrewAsset(tokenAddress: Address): Promise<boolean> {
  const provider = getProvider()
  const added = await provider.request({
    method: 'wallet_watchAsset',
    params: buildWatchCrewAssetParams(tokenAddress),
  })
  return Boolean(added)
}

/**
 * 싸피 체인으로 전환을 요청한다. 지갑에 아직 추가되지 않았으면(에러코드 4902)
 * addSsafyChain()의 추가 흐름으로 자동 폴백한다 — S15P21A302-155 하위 작업.
 */
export async function switchToSsafyChain(rpcUrl: string): Promise<void> {
  const provider = getProvider()
  try {
    await provider.request({
      method: 'wallet_switchEthereumChain',
      params: [buildSwitchSsafyChainParams()],
    })
  } catch (error) {
    if (!isChainNotAddedError(error)) throw error
    await addSsafyChain(rpcUrl)
  }
}

/**
 * 유저가 MetaMask에서 직접 네트워크를 바꾼 경우를 감지한다. 콜백은 새 chainId(16진 문자열,
 * 예: '0x79f5')를 받는다. 반환값을 호출하면 구독을 해제한다(컴포넌트 언마운트 시 정리용).
 */
export function subscribeToChainChanged(callback: (chainId: Hex) => void): () => void {
  // subscribeToAccountsChanged 와 같은 이유로 던지지 않는다.
  const provider = findProvider()
  if (!provider) return () => {}
  const handler = (...args: unknown[]) => callback(args[0] as Hex)
  provider.on('chainChanged', handler)
  return () => provider.removeListener('chainChanged', handler)
}
