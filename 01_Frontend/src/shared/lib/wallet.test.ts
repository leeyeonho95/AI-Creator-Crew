import { describe, expect, it, vi, beforeEach, afterEach } from 'vitest'
import type { Address } from 'viem'
import {
  SSAFY_CHAIN_ID_DECIMAL,
  SSAFY_CHAIN_ID_HEX,
  SPEND_REASON,
  buildAddSsafyChainParams,
  buildWatchCrewAssetParams,
  buildSwitchSsafyChainParams,
  buildSpendTransaction,
  buildBalanceOfCalldata,
  shortenAddress,
  toDisplayAddress,
  parseBalanceResult,
  addSsafyChain,
  watchCrewAsset,
  switchToSsafyChain,
  subscribeToChainChanged,
  subscribeToAccountsChanged,
  isWalletInstalled,
  requestAccounts,
  getConnectedAddress,
  getCurrentChainId,
  METAMASK_DOWNLOAD_URL,
  WalletNotFoundError,
  WalletRejectedError,
  WalletRequestPendingError,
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

describe('buildSpendTransaction', () => {
  const FROM = '0xe03bE19371afD140FAF246f8E4E16D898965cA73' as Address

  it('CrewToken.spend 셀렉터로 시작한다', () => {
    // 0xc1955e62 = keccak256("spend(uint256,bytes32)")[0:4].
    // 온체인 실측으로 확인한 값이다(2026-09-15 소각 2건)
    const tx = buildSpendTransaction(TOKEN_ADDRESS, FROM, 25)
    expect(tx.data.slice(0, 10)).toBe('0xc1955e62')
  })

  it('reason 은 AI_STUDIO_GENERATE 하나로 고정된다', () => {
    // 컨트랙트가 받는 유일한 값. 다른 값이면 InvalidSpendReason 으로 revert 한다
    expect(SPEND_REASON).toBe('0xa6684b9296befc89dc8f19f5068b8b62918ae71f385c8e3414500f0a357961de')
    const tx = buildSpendTransaction(TOKEN_ADDRESS, FROM, 25)
    expect(tx.data.endsWith(SPEND_REASON.slice(2))).toBe(true)
  })

  it('사람이 읽는 수량을 18자리 wei 로 바꾼다', () => {
    // 25 CREW = 25e18. 소수점을 잘못 다루면 엉뚱한 금액이 영구히 태워진다
    const tx = buildSpendTransaction(TOKEN_ADDRESS, FROM, 25)
    const amountWord = tx.data.slice(10, 10 + 64)
    expect(BigInt('0x' + amountWord)).toBe(25_000_000_000_000_000_000n)
  })

  it('소수점이 있는 수량도 정확히 실린다', () => {
    const tx = buildSpendTransaction(TOKEN_ADDRESS, FROM, 0.5)
    const amountWord = tx.data.slice(10, 10 + 64)
    expect(BigInt('0x' + amountWord)).toBe(500_000_000_000_000_000n)
  })

  it('토큰 컨트랙트로 보내고 from 은 보유자다', () => {
    const tx = buildSpendTransaction(TOKEN_ADDRESS, FROM, 25)
    expect(tx.to).toBe(TOKEN_ADDRESS)
    expect(tx.from).toBe(FROM)
  })

  it('gasPrice 를 싣지 않는다 — 이 체인은 0 을 요구하고 값을 넣으면 거부한다', () => {
    const tx = buildSpendTransaction(TOKEN_ADDRESS, FROM, 25)
    expect(tx).not.toHaveProperty('gasPrice')
    expect(tx).not.toHaveProperty('maxFeePerGas')
  })
})

describe('balanceOf 인코딩·디코딩', () => {
  const OWNER = '0xe03bE19371afD140FAF246f8E4E16D898965cA73' as Address

  it('balanceOf 셀렉터로 시작하고 주소가 32바이트로 채워진다', () => {
    const data = buildBalanceOfCalldata(OWNER)
    expect(data.slice(0, 10)).toBe('0x70a08231')
    expect(data.slice(10).toLowerCase()).toBe(
      '000000000000000000000000' + OWNER.slice(2).toLowerCase(),
    )
  })

  it('18자리를 잘라 사람이 읽는 수량으로 만든다', () => {
    // 2026-09-15 온체인 실측: 소각 직전 차민지 지갑 잔액이 55 CREW 였다
    const fiftyFive = ('0x' + (55n * 10n ** 18n).toString(16).padStart(64, '0')) as `0x${string}`
    expect(parseBalanceResult(fiftyFive)).toBe(55)
  })

  it('잔액 0 을 0 으로 읽는다', () => {
    expect(parseBalanceResult(('0x' + '0'.repeat(64)) as `0x${string}`)).toBe(0)
  })

  it('소수 자리가 있는 잔액도 읽는다', () => {
    const half = ('0x' + (5n * 10n ** 17n).toString(16).padStart(64, '0')) as `0x${string}`
    expect(parseBalanceResult(half)).toBe(0.5)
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
    const handler = onMock.mock.calls[0]![1]
    handler('0x79f5')
    expect(callback).toHaveBeenCalledWith('0x79f5')
  })

  it('subscribeToChainChanged가 돌려준 함수를 호출하면 구독을 해제한다', () => {
    const unsubscribe = subscribeToChainChanged(vi.fn())
    const handler = onMock.mock.calls[0]![1]

    unsubscribe()

    expect(removeListenerMock).toHaveBeenCalledWith('chainChanged', handler)
  })

  /* 구독은 예외로 다루지 않는다. 지갑이 없으면 구독할 대상이 없을 뿐이고,
     여기서 던지면 미설치 방문자가 설치 안내 화면조차 못 본다. */
  it('window.ethereum이 없으면 구독 함수는 던지지 않고 해제 함수만 돌려준다', () => {
    delete (window as unknown as { ethereum?: unknown }).ethereum
    expect(() => subscribeToChainChanged(vi.fn())()).not.toThrow()
    expect(() => subscribeToAccountsChanged(vi.fn())()).not.toThrow()
  })

  it('window.ethereum이 없으면 switchToSsafyChain은 WalletNotFoundError를 던진다', async () => {
    delete (window as unknown as { ethereum?: unknown }).ethereum
    await expect(switchToSsafyChain(RPC_URL)).rejects.toThrow(WalletNotFoundError)
  })
})

/* 가입·로그인 게이트(B안, 2026-09-14 팀 결정)가 쓰는 것들.
 * 지갑이 없으면 가입을 진행시키지 않으므로, "없음" 판정이 던지지 않고 false 로 나와야 한다. */
describe('설치 감지와 계정 연결', () => {
  let requestMock: ReturnType<typeof vi.fn>
  let onMock: ReturnType<typeof vi.fn>
  let removeListenerMock: ReturnType<typeof vi.fn>

  beforeEach(() => {
    requestMock = vi.fn()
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

  it('isWalletInstalled는 window.ethereum 유무를 boolean으로 돌려준다 — 던지지 않는다', () => {
    expect(isWalletInstalled()).toBe(true)
    delete (window as unknown as { ethereum?: unknown }).ethereum
    expect(isWalletInstalled()).toBe(false)
  })

  it('METAMASK_DOWNLOAD_URL은 공식 배포 주소다', () => {
    expect(METAMASK_DOWNLOAD_URL).toBe('https://metamask.io/download/')
  })

  it('requestAccounts는 eth_requestAccounts를 부르고 첫 주소를 돌려준다', async () => {
    requestMock.mockResolvedValue(['0xAbC0000000000000000000000000000000000001'])
    const address = await requestAccounts()
    expect(requestMock).toHaveBeenCalledWith({ method: 'eth_requestAccounts' })
    expect(address).toBe('0xAbC0000000000000000000000000000000000001')
  })

  it('유저가 팝업에서 취소하면(4001) WalletRejectedError로 바꿔 던진다', async () => {
    requestMock.mockRejectedValue({ code: 4001, message: 'User rejected the request.' })
    await expect(requestAccounts()).rejects.toThrow(WalletRejectedError)
  })

  it('빈 배열이 와도 WalletRejectedError다 — 승인된 계정이 없다는 뜻이다', async () => {
    requestMock.mockResolvedValue([])
    await expect(requestAccounts()).rejects.toThrow(WalletRejectedError)
  })

  it('아는 코드가 아니면 그대로 던진다 — 취소와 실패를 뭉개지 않는다', async () => {
    requestMock.mockRejectedValue({ code: -32603, message: 'Internal error' })
    await expect(requestAccounts()).rejects.toMatchObject({ code: -32603 })
  })

  it('이미 대기 중이면(-32002) WalletRequestPendingError다 — 실패가 아니다', async () => {
    requestMock.mockRejectedValue({ code: -32002, message: 'Already processing' })
    await expect(requestAccounts()).rejects.toThrow(WalletRequestPendingError)
  })

  /* 네브바 Nudge 와 화면 안의 버튼이 같이 떠 있는 자리가 있다. 둘이 각자
     요청하면 뒤엣것이 -32002 로 튕기면서, 앞엣것이 띄운 창이 멀쩡한데도
     화면에는 실패가 뜬다. 합쳐서 창을 하나만 띄운다 */
  it('동시에 불러도 지갑 창은 한 번만 뜬다', async () => {
    requestMock.mockResolvedValue(['0xAbC0000000000000000000000000000000000001'])
    const [a, b] = await Promise.all([requestAccounts(), requestAccounts()])
    expect(requestMock).toHaveBeenCalledTimes(1)
    expect(a).toBe(b)
  })

  it('끝나면 다음 호출은 다시 묻는다 — 한 번 쓰고 버리는 자물쇠가 아니다', async () => {
    requestMock.mockResolvedValue(['0xAbC0000000000000000000000000000000000001'])
    await requestAccounts()
    await requestAccounts()
    expect(requestMock).toHaveBeenCalledTimes(2)
  })

  it('getConnectedAddress는 팝업 없는 eth_accounts를 쓴다', async () => {
    requestMock.mockResolvedValue(['0xAbC0000000000000000000000000000000000001'])
    const address = await getConnectedAddress()
    expect(requestMock).toHaveBeenCalledWith({ method: 'eth_accounts' })
    expect(address).toBe('0xAbC0000000000000000000000000000000000001')
  })

  it('연결된 계정이 없으면 getConnectedAddress는 null이다', async () => {
    requestMock.mockResolvedValue([])
    await expect(getConnectedAddress()).resolves.toBeNull()
  })

  it('지갑이 없으면 getConnectedAddress/getCurrentChainId는 던지지 않고 null이다', async () => {
    delete (window as unknown as { ethereum?: unknown }).ethereum
    await expect(getConnectedAddress()).resolves.toBeNull()
    await expect(getCurrentChainId()).resolves.toBeNull()
  })

  it('getCurrentChainId는 16진 문자열을 10진수로 바꿔 돌려준다', async () => {
    requestMock.mockResolvedValue('0x79f5')
    await expect(getCurrentChainId()).resolves.toBe(SSAFY_CHAIN_ID_DECIMAL)
  })

  it('subscribeToAccountsChanged는 계정 배열의 첫 주소를 콜백에 넘긴다', () => {
    const callback = vi.fn()
    subscribeToAccountsChanged(callback)

    expect(onMock).toHaveBeenCalledWith('accountsChanged', expect.any(Function))
    const handler = onMock.mock.calls[0]![1]
    handler(['0xAbC0000000000000000000000000000000000001'])
    expect(callback).toHaveBeenCalledWith('0xAbC0000000000000000000000000000000000001')
  })

  it('연결이 끊기면(빈 배열) 콜백은 null을 받는다 — 화면이 옛 주소를 들고 있으면 안 된다', () => {
    const callback = vi.fn()
    subscribeToAccountsChanged(callback)
    const handler = onMock.mock.calls[0]![1]
    handler([])
    expect(callback).toHaveBeenCalledWith(null)
  })

  it('subscribeToAccountsChanged가 돌려준 함수를 호출하면 구독을 해제한다', () => {
    const unsubscribe = subscribeToAccountsChanged(vi.fn())
    const handler = onMock.mock.calls[0]![1]

    unsubscribe()

    expect(removeListenerMock).toHaveBeenCalledWith('accountsChanged', handler)
  })
})

describe('toDisplayAddress — EIP-55 체크섬', () => {
  /* 백엔드는 소문자로 저장하고 MetaMask 는 체크섬으로 보여준다.
     그대로 두면 같은 주소가 화면에서 달라 보여 사용자가 의심한다.
     차민지 공유 (2026-09-16) */
  const lower = '0x2364449c3b15644e1196e63e6d563999fd077104'
  const checksum = '0x2364449C3B15644e1196e63e6D563999fD077104'

  it('소문자로 저장된 주소를 체크섬 형태로 되돌린다', () => {
    expect(toDisplayAddress(lower)).toBe(checksum)
  })

  it('이미 체크섬이면 그대로다', () => {
    expect(toDisplayAddress(checksum)).toBe(checksum)
  })

  it('주소가 아니면 손대지 않는다 — 여기서 던지면 화면이 통째로 빈다', () => {
    expect(toDisplayAddress('')).toBe('')
    expect(toDisplayAddress('0x123')).toBe('0x123')
    expect(toDisplayAddress('아직 없음')).toBe('아직 없음')
  })

  it('줄인 주소도 체크섬을 따른다 — 전체와 앞뒤가 어긋나면 안 된다', () => {
    expect(shortenAddress(lower)).toBe('0x2364…7104')
    expect(shortenAddress(lower)).toBe(shortenAddress(checksum))
  })
})

describe('shortenAddress', () => {
  it('앞 6 자와 뒤 4 자를 남긴다', () => {
    expect(shortenAddress('0x2364449C3B15644e1196e63e6D563999fD077104')).toBe('0x2364…7104')
  })

  it('줄일 것이 없으면 그대로 둔다 — 잘라서 더 길어지면 안 된다', () => {
    expect(shortenAddress('0x1234')).toBe('0x1234')
  })
})
