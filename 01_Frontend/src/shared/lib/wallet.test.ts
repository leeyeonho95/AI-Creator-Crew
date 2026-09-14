import { describe, expect, it, vi, beforeEach, afterEach } from 'vitest'
import type { Address } from 'viem'
import {
  SSAFY_CHAIN_ID_DECIMAL,
  SSAFY_CHAIN_ID_HEX,
  buildAddSsafyChainParams,
  buildWatchCrewAssetParams,
  buildSwitchSsafyChainParams,
  addSsafyChain,
  watchCrewAsset,
  switchToSsafyChain,
  subscribeToChainChanged,
  WalletNotFoundError,
} from './wallet'

const RPC_URL = 'https://rpc.ssafy-blockchain.com'
const TOKEN_ADDRESS = '0x1234567890123456789012345678901234567890' as Address

describe('SSAFY_CHAIN_ID_HEX', () => {
  it('10진 31221과 같은 값이다', () => {
    expect(parseInt(SSAFY_CHAIN_ID_HEX, 16)).toBe(SSAFY_CHAIN_ID_DECIMAL)
  })
})

describe('buildAddSsafyChainParams', () => {
  it('EIP-3085 형태로 조립되고 rpcUrls에 넘긴 url이 들어간다', () => {
    const params = buildAddSsafyChainParams(RPC_URL)
    expect(params.chainId).toBe('0x79f5')
    expect(params.rpcUrls).toEqual([RPC_URL])
  })

  it('블록 탐색기가 없다 — blockExplorerUrls는 빈 배열이다 (결정 1)', () => {
    const params = buildAddSsafyChainParams(RPC_URL)
    expect(params.blockExplorerUrls).toEqual([])
  })
})

describe('buildWatchCrewAssetParams', () => {
  it('EIP-747 형태로 조립되고 symbol은 CREW, decimals는 18이다', () => {
    const params = buildWatchCrewAssetParams(TOKEN_ADDRESS)
    expect(params).toEqual({
      type: 'ERC20',
      options: { address: TOKEN_ADDRESS, symbol: 'CREW', decimals: 18 },
    })
  })
})

describe('buildSwitchSsafyChainParams', () => {
  it('EIP-3326 형태로 조립되고 chainId는 싸피 체인이다', () => {
    expect(buildSwitchSsafyChainParams()).toEqual({ chainId: '0x79f5' })
  })
})

describe('addSsafyChain / watchCrewAsset / switchToSsafyChain / subscribeToChainChanged', () => {
  let requestMock: ReturnType<typeof vi.fn>
  let onMock: ReturnType<typeof vi.fn>
  let removeListenerMock: ReturnType<typeof vi.fn>

  beforeEach(() => {
    requestMock = vi.fn().mockResolvedValue(true)
    onMock = vi.fn()
    removeListenerMock = vi.fn()
    ;(window as unknown as { ethereum: unknown }).ethereum = {
      request: requestMock,
      on: onMock,
      removeListener: removeListenerMock,
    }
  })

  afterEach(() => {
    delete (window as unknown as { ethereum?: unknown }).ethereum
  })

  it('addSsafyChain은 wallet_addEthereumChain을 배열로 감싼 params로 호출한다', async () => {
    await addSsafyChain(RPC_URL)
    expect(requestMock).toHaveBeenCalledWith({
      method: 'wallet_addEthereumChain',
      params: [buildAddSsafyChainParams(RPC_URL)],
    })
  })

  it('watchCrewAsset은 wallet_watchAsset을 객체(배열 아님) params로 호출하고 결과를 boolean으로 돌려준다', async () => {
    const result = await watchCrewAsset(TOKEN_ADDRESS)
    expect(requestMock).toHaveBeenCalledWith({
      method: 'wallet_watchAsset',
      params: buildWatchCrewAssetParams(TOKEN_ADDRESS),
    })
    expect(result).toBe(true)
  })

  it('유저가 등록을 거절하면(false 반환) watchCrewAsset도 false를 돌려준다', async () => {
    requestMock.mockResolvedValue(false)
    const result = await watchCrewAsset(TOKEN_ADDRESS)
    expect(result).toBe(false)
  })

  it('window.ethereum이 없으면 WalletNotFoundError를 던진다', async () => {
    delete (window as unknown as { ethereum?: unknown }).ethereum
    await expect(addSsafyChain(RPC_URL)).rejects.toThrow(WalletNotFoundError)
    await expect(watchCrewAsset(TOKEN_ADDRESS)).rejects.toThrow(WalletNotFoundError)
  })

  it('switchToSsafyChain은 wallet_switchEthereumChain을 배열로 감싼 params로 호출한다', async () => {
    await switchToSsafyChain(RPC_URL)
    expect(requestMock).toHaveBeenCalledWith({
      method: 'wallet_switchEthereumChain',
      params: [buildSwitchSsafyChainParams()],
    })
  })

  it('지갑에 체인이 없으면(4902) addSsafyChain으로 자동 폴백한다', async () => {
    requestMock.mockImplementation(async (args: { method: string }) => {
      if (args.method === 'wallet_switchEthereumChain') {
        throw { code: 4902, message: 'Unrecognized chain ID' }
      }
      return true
    })

    await switchToSsafyChain(RPC_URL)

    expect(requestMock).toHaveBeenCalledWith({
      method: 'wallet_switchEthereumChain',
      params: [buildSwitchSsafyChainParams()],
    })
    expect(requestMock).toHaveBeenCalledWith({
      method: 'wallet_addEthereumChain',
      params: [buildAddSsafyChainParams(RPC_URL)],
    })
  })

  it('4902가 아닌 다른 에러는 폴백하지 않고 그대로 던진다', async () => {
    requestMock.mockRejectedValue({ code: 4001, message: '유저가 거절함' })
    await expect(switchToSsafyChain(RPC_URL)).rejects.toMatchObject({ code: 4001 })
    expect(requestMock).not.toHaveBeenCalledWith(
      expect.objectContaining({ method: 'wallet_addEthereumChain' }),
    )
  })

  it('subscribeToChainChanged는 chainChanged 이벤트에 콜백을 연결한다', () => {
    const callback = vi.fn()
    subscribeToChainChanged(callback)

    expect(onMock).toHaveBeenCalledWith('chainChanged', expect.any(Function))
    const handler = onMock.mock.calls[0][1]
    handler('0x79f5')
    expect(callback).toHaveBeenCalledWith('0x79f5')
  })

  it('subscribeToChainChanged가 돌려준 함수를 호출하면 구독을 해제한다', () => {
    const unsubscribe = subscribeToChainChanged(vi.fn())
    const handler = onMock.mock.calls[0][1]

    unsubscribe()

    expect(removeListenerMock).toHaveBeenCalledWith('chainChanged', handler)
  })

  it('window.ethereum이 없으면 switchToSsafyChain/subscribeToChainChanged도 WalletNotFoundError를 던진다', async () => {
    delete (window as unknown as { ethereum?: unknown }).ethereum
    await expect(switchToSsafyChain(RPC_URL)).rejects.toThrow(WalletNotFoundError)
    expect(() => subscribeToChainChanged(vi.fn())).toThrow(WalletNotFoundError)
  })
})
