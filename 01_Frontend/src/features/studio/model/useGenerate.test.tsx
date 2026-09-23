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

vi.mock('../api/mutations', () => ({
  startGenerate: (...a: unknown[]) => startGenerate(...a),
  pollJob: (...a: unknown[]) => pollJob(...a),
  settleGenerate: (...a: unknown[]) => settleGenerate(...a),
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
  settleGenerate.mockResolvedValue({ ok: true })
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
