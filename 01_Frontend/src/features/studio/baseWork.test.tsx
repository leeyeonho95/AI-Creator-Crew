import { afterAll, afterEach, beforeAll, describe, expect, it } from 'vitest'
import { http, HttpResponse } from 'msw'
import { setupServer } from 'msw/node'
import { API_BASE } from '@/shared/api/client'
import { startGenerate, type GenerateInput } from '@/features/studio/api/mutations'

/* 「기준 그림에서 고치기」가 **무엇을 실어 보내는가**.
 *
 * 화면이 `baseWorkId` 를 보내면 서버가 저장 키로 바꿔 큐에 `init_key` 로 넣고,
 * 05_ML 이 MinIO 에서 직접 꺼낸다.
 *
 * ⚠️ **그림 자체(base64)를 보내지 않는다.** 1024급 PNG 는 base64 로 수 MB 라
 *    Spring 과 RabbitMQ 가 그 크기를 그대로 나른다.
 *
 * ⚠️ 이름이 어긋나면 **조용히 버려진다.** Spring 이 모르는 필드를 말없이 무시하기
 *    때문이다 — 시드 칸이 없어 「같은 시드로 다시」가 동작하지 않던 사고가 그것이었고
 *    (`StudioGenerateRequest` 주석), 기준 그림도 정확히 같은 자리에 있다.
 *    그래서 **본문에 실제로 담기는지**를 여기서 본다.
 */

const server = setupServer()
beforeAll(() => server.listen({ onUnhandledRequest: 'error' }))
afterEach(() => server.resetHandlers())
afterAll(() => server.close())

/** 보낸 본문을 붙잡아 둔다 */
function capture() {
  const seen: { body?: Record<string, unknown> } = {}
  server.use(
    http.post(`${API_BASE}/studio/generate`, async ({ request }) => {
      seen.body = (await request.json()) as Record<string, unknown>
      return HttpResponse.json({ jobId: 'j1', holdAmount: 1, balanceAfterHold: 9 }, { status: 202 })
    }),
  )
  return seen
}

const BASE: GenerateInput = {
  modelId: 'gms-image',
  prompt: 'a cat',
  negative: '',
  aspect: '1:1',
  resolution: 1024,
}

describe('기준 그림', () => {
  it('작품 id 를 보낸다', async () => {
    const seen = capture()

    await startGenerate({ ...BASE, baseWorkId: '615' })

    expect(seen.body).toMatchObject({ baseWorkId: '615' })
  })

  /** **그림은 안 싣는다.** 큐가 수 MB 를 들고 있게 된다 */
  it('그림 자체는 싣지 않는다', async () => {
    const seen = capture()

    await startGenerate({ ...BASE, baseWorkId: '615' })

    expect(seen.body).not.toHaveProperty('initB64')
    expect(seen.body).not.toHaveProperty('init_b64')
  })

  /** 고쳐가기가 아니면 그 칸이 아예 없다. 평소 생성이 그대로여야 한다 */
  it('기준 그림이 없으면 칸을 안 만든다', async () => {
    const seen = capture()

    await startGenerate(BASE)

    expect(seen.body).not.toHaveProperty('baseWorkId')
    expect(seen.body).toMatchObject({ modelId: 'gms-image', prompt: 'a cat' })
  })
})
