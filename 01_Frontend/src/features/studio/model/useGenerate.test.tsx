import type { ReactNode } from 'react'
import { renderHook, waitFor } from '@testing-library/react'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { ApiError } from '@/shared/api/client'
import { useGenerate } from './useGenerate'

/* 소각이 끝난 뒤의 실패는 「생성 실패」가 아니다.
 *
 * 토큰은 5번(소각)에서 체인으로 나간다. 그 뒤의 6번(확정)은 서버 장부일
 * 뿐이라, 거기서 실패했다고 결과를 버리면 **돈만 내고 아무것도 못 받는다.**
 * 배포에서 실제로 그랬다 - `POST /studio/jobs/{id}/settle` 이 404 라
 * 소각에 성공할 때마다 화면이 「만들지 못했습니다」였다.
 */

const startGenerate = vi.fn()
const pollJob = vi.fn()
const settleGenerate = vi.fn()
const spend = vi.fn()
const waitForReceipt = vi.fn()

vi.mock('../api/mutations', () => ({
  startGenerate: (...a: unknown[]) => startGenerate(...a),
  pollJob: (...a: unknown[]) => pollJob(...a),
  settleGenerate: (...a: unknown[]) => settleGenerate(...a),
}))

/* 영수증 폴링은 실제 RPC 로 나간다. 시험에서는 갈아 끼운다 */
vi.mock('@/shared/lib/wallet', async (orig) => ({
  ...(await orig<Record<string, unknown>>()),
  waitForReceipt: (...a: unknown[]) => waitForReceipt(...a),
}))

vi.mock('@/features/wallet/model/useWallet', async (orig) => ({
  ...(await orig<Record<string, unknown>>()),
  useWallet: () => ({
    installed: true,
    address: '0xAbC0000000000000000000000000000000000001',
    onSsafyChain: true,
    connect: vi.fn(),
    ensureSsafyChain: vi.fn(),
    spend: (...a: unknown[]) => spend(...a),
  }),
}))

const DONE = {
  status: 'done' as const,
  jobId: 'job-1',
  imageUrl: 'https://example.test/a.webp',
  width: 1024,
  height: 1024,
  seed: 7,
}

function wrapper({ children }: { children: ReactNode }) {
  const qc = new QueryClient({ defaultOptions: { queries: { retry: false, gcTime: 0 } } })
  return <QueryClientProvider client={qc}>{children}</QueryClientProvider>
}

beforeEach(() => {
  vi.clearAllMocks()
  startGenerate.mockResolvedValue({ jobId: 'job-1', holdAmount: 3, balanceAfterHold: 7 })
  pollJob.mockResolvedValue(DONE)
  spend.mockResolvedValue('0xdeadbeef')
  waitForReceipt.mockResolvedValue(undefined)
  settleGenerate.mockResolvedValue({ status: 'CONFIRMED', balanceAfterSpend: 4 })
})

const INPUT = { modelId: 'm1', prompt: '등대', aspect: '1x1', resolution: 1024 }

describe('생성 한 판', () => {
  it('끝까지 가면 결과가 남는다', async () => {
    const { result } = renderHook(() => useGenerate(), { wrapper })
    await result.current.run(INPUT as never)

    await waitFor(() => expect(result.current.phase).toBe('done'))
    expect(result.current.result).toEqual(DONE)
  })

  it('확정이 404 여도 그림을 버리지 않는다 - 토큰은 이미 태워졌다', async () => {
    settleGenerate.mockRejectedValue(new ApiError(404, 'RESOURCE_NOT_FOUND', '없습니다'))

    const { result } = renderHook(() => useGenerate(), { wrapper })
    await result.current.run(INPUT as never)

    await waitFor(() => expect(result.current.phase).toBe('done'))
    expect(result.current.result).toEqual(DONE)
    expect(result.current.error).toBeNull()
    // 소각은 실제로 한 번 나갔다. 그래서 되돌릴 수 없고, 그래서 결과를 살린다
    expect(spend).toHaveBeenCalledWith(3)
    // **다만 조용히 넘기지는 않는다.** 장부가 안 맞는 것을 사용자가 알아야 한다
    expect(result.current.settleWarning).not.toBeNull()
  })

  /* 2026-09-23. 「그림은 나왔는데 토큰이 안 빠져나갔다(체인 기록 없음)」.
     서버는 영수증이 아직 없으면 `PENDING` 으로 답하는데 화면이 그 값을 읽지도
     않고 끝냈다. 장부에 안 붙은 홀드는 30분 뒤 리퍼가 풀어버린다 */
  it('확정이 PENDING 이면 같은 해시로 다시 묻는다', async () => {
    settleGenerate
      .mockResolvedValueOnce({ status: 'PENDING', balanceAfterSpend: null })
      .mockResolvedValue({ status: 'CONFIRMED', balanceAfterSpend: 4 })

    const { result } = renderHook(() => useGenerate(), { wrapper })
    await result.current.run(INPUT as never)

    await waitFor(() => expect(result.current.phase).toBe('done'), { timeout: 15_000 })
    expect(settleGenerate).toHaveBeenCalledTimes(2)
    // 같은 해시다. 두 번 태우지 않는다
    expect(settleGenerate.mock.calls[0][1]).toBe(settleGenerate.mock.calls[1][1])
    expect(spend).toHaveBeenCalledTimes(1)
    expect(result.current.settleWarning).toBeNull()
  }, 20_000)

  /* 소각을 부르기 전에 영수증을 기다려야 한다. 안 그러면 서버가 매번 PENDING 이다 */
  it('소각 영수증을 기다린 다음에 확정을 부른다', async () => {
    const order: string[] = []
    waitForReceipt.mockImplementation(async () => {
      order.push('receipt')
    })
    settleGenerate.mockImplementation(async () => {
      order.push('settle')
      return { status: 'CONFIRMED', balanceAfterSpend: 4 }
    })

    const { result } = renderHook(() => useGenerate(), { wrapper })
    await result.current.run(INPUT as never)

    await waitFor(() => expect(result.current.phase).toBe('done'))
    expect(order).toEqual(['receipt', 'settle'])
  })

  /* 소각이 revert 되면 토큰은 안 나갔다. 그림은 줘야 하지만 **말은 해야 한다** */
  it('소각이 체인에서 거부되면 그림은 주되 경고를 남긴다', async () => {
    waitForReceipt.mockRejectedValue(new Error('결제가 체인에서 거부됐습니다'))

    const { result } = renderHook(() => useGenerate(), { wrapper })
    await result.current.run(INPUT as never)

    await waitFor(() => expect(result.current.phase).toBe('done'))
    expect(result.current.result).toEqual(DONE)
    expect(result.current.error).toBeNull()
    expect(result.current.settleWarning).toMatch(/거부/)
    // 확정은 부르지 않았다. 영수증이 없는데 부를 이유가 없다
    expect(settleGenerate).not.toHaveBeenCalled()
  })

  it('만들기가 실패하면 소각하지 않는다', async () => {
    pollJob.mockResolvedValue({ status: 'failed', jobId: 'job-1', refunded: true })

    const { result } = renderHook(() => useGenerate(), { wrapper })
    await result.current.run(INPUT as never)

    await waitFor(() => expect(result.current.phase).toBe('failed'))
    expect(spend).not.toHaveBeenCalled()
    expect(result.current.result).toBeNull()
  })
})
