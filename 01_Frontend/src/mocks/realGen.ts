import { http, HttpResponse } from 'msw'
import { studioCreations } from './fixtures'

/* 로컬 확인용 — 스튜디오 생성을 **05_ML 로 직접** 보낸다.
 *
 * `.env.local` 에 `VITE_REAL_GEN=http://127.0.0.1:8000` 을 넣으면 켜지고,
 * 없으면 이 파일은 빈 배열이라 목이 그대로 돈다. 테스트도 안 건드린다
 * (vitest 는 `.env.local` 을 읽지만 이 변수가 없으면 아무 일도 안 일어난다).
 *
 * **왜 목 계층에 두는가.** BE 의 `/api/studio/*` 가 아직 없다. 그런데 그림을
 * 실제로 만들어보려면 그 경로가 응답해야 한다. 목이 이미 그 자리에 서 있으므로,
 * 목 안에서 05_ML 을 부르는 것이 화면 코드를 하나도 안 고치는 가장 짧은 길이다.
 *
 * 차이 하나: BE 는 `object_key` 로 MinIO 에 올리고 주소를 준다. 여기서는
 * `return_base64` 로 그림을 그대로 받아 `data:` 로 꽂는다. MinIO 가 로컬에 없다.
 *
 * ```
 * ssh -N -L 7860:127.0.0.1:7860 -L 7862:127.0.0.1:7862 j-j15a302@70.12.130.103
 * cd 05_ML; $env:ENABLE_GENERATION="1"; $env:SD_URLS="http://127.0.0.1:7860,http://127.0.0.1:7862"
 * ..\kca\.venv\Scripts\python.exe -m uvicorn app:app --port 8000
 * ```
 */

const ML = (import.meta.env.VITE_REAL_GEN ?? '').replace(/\/+$/, '')

/** ⚠️ **테스트에서는 무조건 끈다.** vitest 도 `.env.local` 을 읽는다 —
 *  켜두면 목이 실제 망을 타러 나가고 CI 에서 통째로 죽는다
 *  (`coach/api/index.ts` 가 같은 이유로 `IN_TEST` 를 둔다) */
export const REAL_GEN = import.meta.env.MODE !== 'test' && import.meta.env.DEV && Boolean(ML)

const API = import.meta.env.VITE_API_BASE ?? '/api'
const url = (path: string) => `${API}${path}`

/** 진행률을 꾸며내는 기준. 05_ML 은 중간 진행률을 주지 않는다 —
 *  sd-server 에 `/sdapi/v1/progress` 가 있지만 05_ML 을 거쳐 나오지 않는다.
 *  경과 시간으로 어림한다. 1024·30스텝이 이 근방이다 */
const ETA_MS = 40_000

interface RealJob {
  startedAt: number
  done?: { workId: string; mediumUrl: string; width: number; height: number; seed: number }
  failed?: string
}

const jobs = new Map<string, RealJob>()

/** 잡 번호. **`Date.now()` 만으로는 부족하다** — 배치로 여러 장을 뽑을 때
 *  같은 밀리초에 둘이 들어오면 jobId 가 겹치고, 뒤엣것이 앞엣것의 결과를
 *  덮어써 한 장은 영영 안 끝난다 */
let jobSeq = 0

interface MlImage {
  b64?: string
  url?: string
  width?: number
  height?: number
  seed?: number
}

/** 05_ML 을 부르고 결과를 잡에 꽂는다. **기다리지 않는다** —
 *  생성이 40초라 여기서 `await` 하면 202 가 40초 뒤에 나가고 화면이 멎는다 */
function fire(jobId: string, body: unknown) {
  void fetch(`${ML}/generate`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(body),
  })
    .then(async (r) => {
      const text = await r.text()
      if (!r.ok) throw new Error(`${r.status} ${text.slice(0, 300)}`)
      const j = JSON.parse(text) as { images?: MlImage[]; warning?: string }
      const img = j.images?.[0]
      if (!img?.b64 && !img?.url) throw new Error(j.warning || '그림이 비어 있습니다')

      const job = jobs.get(jobId)
      /* ⚠️ **여기서 조용히 사라지면 화면이 영영 못 받는다.**
         서버는 만들었는데 잡이 없어진 경우다 — 폴링이 먼저 포기했거나
         모듈이 다시 로드돼 Map 이 비워졌을 때 그렇다 */
      if (!job) {
        console.warn('[realGen] 그림은 왔는데 잡이 없다', jobId)
        return
      }
      job.done = {
        workId: jobId,
        mediumUrl: img.b64 ? `data:image/png;base64,${img.b64}` : img.url!,
        width: img.width ?? 1024,
        height: img.height ?? 1024,
        seed: img.seed ?? -1,
      }
    })
    .catch((e: unknown) => {
      const job = jobs.get(jobId)
      if (job) job.failed = e instanceof Error ? e.message : String(e)
      // 목이 삼키면 왜 실패했는지 화면에 안 남는다. 콘솔에는 남긴다
      console.error('[realGen]', jobId, e)
    })
}

export const realGenHandlers = !REAL_GEN
  ? []
  : [
      /* 카탈로그도 05_ML 것을 쓴다. **목 카탈로그와 id 가 다르다**
         (목은 `sdxl`·`flux-dev`, 05_ML 은 `sdxl-base`·`juggernaut-xl`).
         목 것을 그대로 두면 고른 모델 id 가 05_ML 에 없어서 400 이 난다 */
      http.get(url('/studio/models'), async () => {
        try {
          const r = await fetch(`${ML}/models`)
          const all = (await r.json()) as Array<{ isActive: boolean }>
          /* **꺼진 모델은 아예 빼고 준다.**
             화면은 목록의 첫 번째를 기본으로 잡으면서 `isActive` 를 보지 않는다
             (`StudioCreatePage` 의 `list?.[0]`). 05_ML 은 sort_order 순으로 주므로,
             가중치가 안 올라간 모델이 앞에 있으면 그게 기본으로 잡히고 만들자마자
             실패한다. 로컬에서는 **띄워둔 것만** 보이는 편이 낫다 */
          return HttpResponse.json(all.filter((m) => m.isActive))
        } catch (e) {
          console.error('[realGen] /models', e)
          return HttpResponse.json(
            { code: 'UPSTREAM', message: '05_ML 에 못 붙었습니다' },
            { status: 502 },
          )
        }
      }),

      http.post(url('/studio/generate'), async ({ request }) => {
        const b = (await request.json()) as {
          modelId: string
          prompt: string
          negative?: string
          aspect?: string
          resolution?: number
          seed?: number
          initB64?: string
        }

        const jobId = `r${Date.now()}-${(jobSeq += 1)}`
        jobs.set(jobId, { startedAt: Date.now() })

        fire(jobId, {
          model_id: b.modelId,
          prompt: b.prompt,
          negative_prompt: b.negative ?? '',
          aspect: b.aspect ?? '1:1',
          resolution: b.resolution ?? 1024,
          ...(b.seed === undefined ? {} : { seed: b.seed }),
          /* **기준 그림.** 있으면 05_ML 이 새로 안 그리고 이 그림을 고친다.
             로컬은 저장소가 없어 b64 로 보낸다 — 배포는 `init_key` 로 간다 */
          ...(b.initB64 ? { init_b64: b.initB64 } : {}),
          return_base64: true,
        })

        /* 토큰은 로컬에서 세지 않는다. 지갑을 안 붙였으므로 잔액도 없고,
           여기서 재보면 화면이 「부족」으로 막는다 — 확인하려는 건 그림이다 */
        return HttpResponse.json({ jobId, holdAmount: 0, balanceAfterHold: 0 }, { status: 202 })
      }),

      http.get(url('/studio/jobs/:id'), ({ params }) => {
        const job = jobs.get(String(params['id']))
        if (!job) {
          /* **이걸 받으면 화면은 곧바로 실패로 끝낸다.** 왜 없어졌는지가
             안 보이면 「만들지 못했습니다」만 남는다 */
          console.warn('[realGen] 잡을 못 찾음', params['id'], '살아있는 잡', [...jobs.keys()])
          return HttpResponse.json(
            { code: 'NOT_FOUND', message: '없는 작업입니다' },
            { status: 404 },
          )
        }

        if (job.failed) {
          jobs.delete(String(params['id']))
          return HttpResponse.json({ status: 'failed', code: 'GEN_FAILED', refunded: true })
        }

        if (!job.done) {
          const elapsed = Date.now() - job.startedAt
          return HttpResponse.json({
            status: 'running',
            progress: Math.min(95, Math.round((elapsed / ETA_MS) * 100)),
            etaSec: Math.max(1, Math.ceil((ETA_MS - elapsed) / 1000)),
          })
        }

        const d = job.done
        jobs.delete(String(params['id']))
        // 「오늘 만든 것」에도 쌓아둔다. 여러 장 뽑아 나란히 보려면 필요하다
        studioCreations.unshift({
          workId: d.workId,
          mediumUrl: d.mediumUrl,
          width: d.width,
          height: d.height,
          prompt: '',
          modelName: '',
          createdAt: new Date().toISOString(),
          submitted: false,
        })
        return HttpResponse.json({ status: 'done', ...d })
      }),
    ]
