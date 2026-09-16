import { describe, expect, it, vi, beforeEach, afterEach } from 'vitest'
import { ApiError } from '@/shared/api/client'
import { linkWallet } from './api/linkWallet'

/* 지갑 주소를 계정에 붙이는 호출 (Jira -219).
 *
 * 서버 계약은 02_Backend/docs/features/wallet-address-design.md §6 이다.
 * 성공이 204(본문 없음)라 일반 JSON 응답과 다르게 처리된다 — 그 경로를 본다.
 */

const ADDRESS = '0xe03bE19371afD140FAF246f8E4E16D898965cA73'
const LOWER = ADDRESS.toLowerCase()

function mockFetch(res: Response) {
  const fn = vi.fn<typeof fetch>().mockResolvedValue(res)
  vi.stubGlobal('fetch', fn)
  return fn
}

function lastBody(fn: ReturnType<typeof mockFetch>) {
  const init = fn.mock.calls[0]![1]!
  return JSON.parse(init.body as string) as { walletAddress: string }
}

beforeEach(() => {
  vi.restoreAllMocks()
})

afterEach(() => {
  vi.unstubAllGlobals()
})

describe('linkWallet', () => {
  it('PATCH 로 보낸다', async () => {
    const fn = mockFetch(new Response(null, { status: 204 }))
    await linkWallet(ADDRESS)
    expect(fn.mock.calls[0]![1]!.method).toBe('PATCH')
  })

  it('주소를 소문자로 정규화해서 보낸다', async () => {
    // 서버도 소문자로 저장한다. 대소문자만 다른 값이 중복으로 잡히면
    // UNIQUE 제약 때문에 진짜 주인이 나중에 자기 주소를 못 붙인다
    const fn = mockFetch(new Response(null, { status: 204 }))
    await linkWallet(ADDRESS)
    expect(lastBody(fn).walletAddress).toBe(LOWER)
  })

  it('204 를 오류로 취급하지 않는다 — 본문이 없어도 성공이다', async () => {
    mockFetch(new Response(null, { status: 204 }))
    await expect(linkWallet(ADDRESS)).resolves.toBeUndefined()
  })

  it('다른 계정이 쓰는 주소면 WALLET_ALREADY_LINKED 로 구분된다', async () => {
    mockFetch(
      new Response(JSON.stringify({ code: 'WALLET_ALREADY_LINKED', message: '이미 연결됨' }), {
        status: 409,
        headers: { 'Content-Type': 'application/json' },
      }),
    )
    await expect(linkWallet(ADDRESS)).rejects.toMatchObject({
      code: 'WALLET_ALREADY_LINKED',
      status: 409,
    })
  })

  it('이 계정에 다른 주소가 있으면 WALLET_MISMATCH 로 구분된다', async () => {
    mockFetch(
      new Response(JSON.stringify({ code: 'WALLET_MISMATCH', message: '다른 지갑' }), {
        status: 409,
        headers: { 'Content-Type': 'application/json' },
      }),
    )
    const err = await linkWallet(ADDRESS).catch((e: unknown) => e)
    expect(err).toBeInstanceOf(ApiError)
    expect((err as ApiError).code).toBe('WALLET_MISMATCH')
  })

  it('형식이 틀리면 400 VALIDATION_ERROR 가 온다', async () => {
    mockFetch(
      new Response(JSON.stringify({ code: 'VALIDATION_ERROR', message: '형식 오류' }), {
        status: 400,
        headers: { 'Content-Type': 'application/json' },
      }),
    )
    await expect(linkWallet('0xnope')).rejects.toMatchObject({ code: 'VALIDATION_ERROR' })
  })
})
