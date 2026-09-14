import type { Address, Hex } from 'viem'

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

export class WalletNotFoundError extends Error {
  constructor() {
    super('MetaMask가 설치되어 있지 않습니다.')
    this.name = 'WalletNotFoundError'
  }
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
  const provider = getProvider()
  const handler = (...args: unknown[]) => callback(args[0] as Hex)
  provider.on('chainChanged', handler)
  return () => provider.removeListener('chainChanged', handler)
}
