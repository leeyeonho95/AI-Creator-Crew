import { useRef } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { ApiError, request } from '@/shared/api/client'
import {
  CompleteUploadSchema,
  GenerateAckSchema,
  GenerateJobSchema,
  PrepareUploadSchema,
  SettleAckSchema,
  StudioCreationListSchema,
  ClassificationSchema,
  UploadAckSchema,
  type Aspect,
  type PrepareUpload,
  type Resolution,
} from '@/shared/api/schema'
import { meQueryKey } from '@/features/account/model/session'

/** 오늘 만든 것. 생성이 끝날 때마다 새로고침한다 */
/**
 * 오늘 만든 그림들.
 *
 * @param enabled 끄면 안 부른다. 등록 확인 화면이 **파일로 온 길**에서는 이 목록이
 *   필요 없어서 끈다 — 키가 같으므로 캐시는 갈리지 않고, 앞 화면이 이미 받아 뒀으면
 *   켜는 순간 그 값을 그대로 쓴다.
 */
export function useCreations(enabled = true) {
  return useQuery({
    queryKey: ['studio', 'creations'],
    queryFn: () => request('/studio/creations', StudioCreationListSchema),
    enabled,
  })
}

export function useClassification(workId: string | null) {
  return useQuery({
    queryKey: ['studio', 'classification', workId],
    queryFn: () => request(`/studio/works/${workId}/classification`, ClassificationSchema),
    enabled: workId !== null,
  })
}

/* 파일로 올릴 그림의 분류. 출품하기 **전에** 나와야 한다 —
 * 확인 화면이 대표 스타일을 적어야 하고, `POST /api/works` 가
 * `primaryStyleId` 를 필수로 받는다.
 *
 * 파일 이름과 크기로 키를 잡아서 다시 그려도 같은 결과가 나오게 한다 —
 * 렌더마다 화풍이 바뀌면 「AI 가 정한다」가 거짓말이 된다. */

/** 올리기 화면과 확인 화면이 **같은 캐시**를 보게 하는 키.
 *
 *  「올리기」에서 미리 받아두고 다음 화면이 그걸 읽는다. 키가 어긋나면
 *  같은 파일을 두 번 분류하고, 사용자는 넘어간 화면에서 또 기다린다. */
export const draftClassificationKey = (file: File) =>
  ['studio', 'classification', 'draft', file.name, file.size] as const

/** 파일을 **그대로** 서버로 보낸다.
 *
 *  ⚠️ 전에는 `{ filename, sizeBytes }` 만 보냈다. 목을 상대로 만든 요청이라
 *     바이트가 없었고, 그래서 서버가 붙은 뒤에도 분류가 될 수 없었다
 *     (`POST /api/studio/classify` 가 404 를 30번 받았다).
 *     서버는 작품을 만들지 않고 분류만 해서 돌려준다 — 등록은 그대로 presigned 3단계다. */
export function fetchDraftClassification(file: File) {
  const form = new FormData()
  form.append('file', file)
  return request('/studio/classify', ClassificationSchema, { method: 'POST', body: form })
}

export function useDraftClassification(file: File | null) {
  return useQuery({
    queryKey: file ? draftClassificationKey(file) : ['studio', 'classification', 'draft', null],
    queryFn: () => fetchDraftClassification(file!),
    enabled: file !== null,
    staleTime: Infinity,
    // 분류는 **도우미지 관문이 아니다.** 실패해도 사용자는 직접 고르고 등록할 수 있다.
    // 여기서 계속 다시 부르면 GPU 만 태우고 화면은 그대로다.
    retry: false,
  })
}

export interface GenerateInput {
  modelId: string
  prompt: string
  negative: string
  aspect: Aspect
  resolution: Resolution
  /** 같은 그림을 다시 뽑고 싶을 때. **안 보내면 서버가 정한다.**
   *
   *  ⚠️ 시드가 같아도 `resolution` · 모델 · 서버 쪽 steps·cfg 가 하나라도 다르면
   *     다른 그림이 나온다. 재현하려면 나머지도 그대로 보내야 한다 */
  seed?: number
  /** **기준 그림으로 쓸 내 작품 id.** 있으면 새로 그리지 않고 **그 그림을 고친다.**
   *
   *  시드 고정으로는 구도가 안 남았다 — 화풍만 바꿔도 통째로 달라졌다
   *  (2026-09-26 실측). 그림이 연속성을 들고 있으면 그 문제가 사라진다.
   *
   *  **그림 자체(base64)를 보내지 않는다.** 1024급 PNG 는 base64 로 수 MB 라
   *  Spring 과 RabbitMQ 가 그 크기를 그대로 나른다. id 만 보내면 서버가 저장 키로
   *  바꿔 큐에 `init_key` 로 넣고, 05_ML 이 MinIO 에서 직접 꺼낸다.
   *
   *  ⚠️ **모델이 `canEdit` 일 때만 보낸다.** 못 고치는 모델에 보내면 서버가
   *     「새로 그렸습니다」 경고를 달고 새 그림을 준다.
   *
   *  ⚠️ 남의 작품 id 는 서버가 조용히 무시한다(`JdbcBaseImageKeyAdapter`). 거절이
   *     아니라 무시라, 그냥 새로 그린 그림이 온다 */
  baseWorkId?: string
  /** **로컬 직통 경로 전용**(`VITE_REAL_GEN`). 배포에서는 절대 채우지 않는다.
   *
   *  그 경로는 MSW 가 요청을 가로채 05_ML 로 바로 보내는데, 로컬에는 MinIO 가 없어
   *  `init_key` 로 꺼낼 데가 없다. 그래서 거기서만 그림을 실어 보낸다
   *  (`mocks/realGen.ts` 의 `init_b64`). 실서버로는 나가지 않는다 — MSW 가 먼저 잡는다 */
  initB64?: string
}

export function startGenerate(body: GenerateInput) {
  return request('/studio/generate', GenerateAckSchema, { method: 'POST', body })
}

export function pollJob(jobId: string) {
  return request(`/studio/jobs/${jobId}`, GenerateJobSchema)
}

/** 소각 트랜잭션을 서버에 알려 pending 홀드를 확정 차감으로 바꾼다 (기술 스펙 6-3-1 의 4a).
 *
 *  **서버가 스스로 알아낼 수 없어서 필요하다.** `CrewToken` 의 `Spent` 이벤트에는
 *  요청 식별자가 없다(`from`·`amount`·`reason` 뿐). 체인만 봐서는 이 소각이 어느
 *  생성 건인지 특정할 방법이 없으므로 jobId 를 함께 보낸다. */
export function settleGenerate(jobId: string, txHash: string) {
  return request(`/studio/jobs/${jobId}/settle`, SettleAckSchema, {
    method: 'POST',
    body: { txHash },
  })
}

/** ⚠ **스튜디오 전용이고 서버에 아직 없다.** 파일로 올리는 길은 아래
 *  `useSubmitNewWork` 의 presigned 3단계다 */
export function useUpload() {
  return useMutation({
    mutationFn: (file: File) => {
      const form = new FormData()
      form.append('file', file)
      return request('/studio/upload', UploadAckSchema, { method: 'POST', body: form })
    },
  })
}

/* ── 작품 등록: presigned 3단계 ─────────────────────────────
 *
 * `02_Backend/docs/frontend-api-contract.md` 「Artwork Presigned upload」
 */

/** 서버 `PrepareWorkUploadRequest` 와 같은 모양. 제목·프롬프트·모델은 **필수**다 */
export interface NewWorkInput {
  file: File
  title: string
  description: string | null
  prompt: string
  model: string
  seed?: string | null
  /** 요청은 **대문자** enum 이다. 응답(`PromptResponse.visibility`)만 소문자라 헷갈린다 */
  promptVisibility: 'PUBLIC' | 'FOR_SALE' | 'PRIVATE'
  /** 판매일 때만. 최소 단위 정밀도 때문에 문자열이다 */
  promptPriceRaw?: string | null
  primaryStyleId: string
  subStyleIds?: string[]
  hashtags?: string[]
}

/** 스타일 id 는 서버에서 `Long` 이다. 문자열로 보내면 Jackson 이 받아주긴 하지만
 *  숫자가 아닌 값이 섞이면 그때 500 이 된다 — 여기서 먼저 막는다 */
function numericId(id: string): number {
  const n = Number(id)
  if (!Number.isSafeInteger(n) || n <= 0) throw new Error(`스타일 id 가 숫자가 아니다: ${id}`)
  return n
}

export function prepareWork(input: NewWorkInput) {
  return request('/works', PrepareUploadSchema, {
    method: 'POST',
    body: {
      title: input.title.trim(),
      description: input.description?.trim() || null,
      prompt: input.prompt.trim(),
      model: input.model.trim(),
      seed: input.seed?.trim() || null,
      promptVisibility: input.promptVisibility,
      promptPriceRaw: input.promptVisibility === 'FOR_SALE' ? (input.promptPriceRaw ?? '0') : null,
      primaryStyleId: numericId(input.primaryStyleId),
      subStyleIds: (input.subStyleIds ?? []).map(numericId),
      hashtags: input.hashtags ?? [],
      file: {
        filename: input.file.name,
        contentType: input.file.type,
        sizeBytes: input.file.size,
      },
    },
  })
}

/** 2단계. **우리 서버가 아니다.**
 *
 *  `request()` 를 태우면 `/api` 가 앞에 붙고 쿠키와 CSRF 헤더가 실린다.
 *  Storage 로 자격증명을 보낼 이유가 없고, 보내면 서명 검증이 깨지는 구현도 있다.
 *  헤더는 서버가 준 것을 **그대로** 쓴다 — 고정 목록으로 가정하지 않는다. */
export async function putToStorage(upload: PrepareUpload['upload'], file: File) {
  const res = await fetch(upload.url, {
    method: upload.method,
    headers: upload.requiredHeaders,
    body: file,
    credentials: 'omit',
  })
  if (!res.ok) throw new Error(`storage ${res.status}`)
}

export function completeWork(workId: string) {
  return request(`/works/${workId}/upload-complete`, CompleteUploadSchema, { method: 'POST' })
}

/** 같은 작품·같은 object key 로 Presigned URL 만 다시 받는다.
 *
 *  서버 `refreshUploadUrl` 이 1단계와 **같은 DTO**(`PrepareWorkUploadResponse`)를
 *  돌려주므로 스키마를 같이 쓴다.
 *
 *  ⚠ 이미 ACTIVE 인 작품에는 409 `UPLOAD_ALREADY_COMPLETED` 가 온다. 그건 실패가
 *    아니라 「PUT 은 갔고 완료 응답만 못 받았다」는 뜻이다 — 부르는 쪽이 3단계로
 *    넘어가면 된다. `complete` 는 ACTIVE 를 그대로 돌려주는 멱등 호출이다 */
export function reissueUpload(workId: string) {
  return request(`/works/${workId}/upload-url`, PrepareUploadSchema, { method: 'POST' })
}

/* 세 걸음을 한 번에 돈다.
 *
 * **1단계에서 이미 `UPLOAD_PENDING` 작품이 만들어진다.** 2·3단계가 실패해도
 * 그 행은 서버에 남아 있다가 15분 뒤 `UPLOAD_EXPIRED` 가 된다. 그래서 다시
 * 눌렀을 때 `POST /works` 를 또 부르면 **유령 작품이 하나씩 쌓인다.**
 * 같은 작품으로 이어서 해야 한다 — 계약서가 그러라고 적어놨다.
 * `02_Backend/docs/frontend-api-contract.md` 「Artwork Presigned upload」
 *
 * 그래서 1단계에서 받은 `workId` 를 들고 있다가, 같은 파일로 다시 부르면
 * `upload-url` 로 URL 만 재발급받아 2·3단계를 다시 돈다.
 *
 * ⚠ 파일이 **바뀌면 이어가지 않는다.** 다른 그림을 같은 작품 행에 올리면
 *   3단계 검증(`UPLOAD_DECLARATION_MISMATCH`)에서 걸린다. 앞 화면에서 다시
 *   고른 경우가 여기 해당한다.
 */
function fileKey(f: File) {
  return `${f.name}:${f.size}:${f.lastModified}`
}

export function useSubmitNewWork() {
  const qc = useQueryClient()
  /* 렌더 사이에 살아남아야 한다. 상태로 두면 다시 그려지고, 다시 그릴 이유가
     없다 — 화면에 안 나오는 값이다 */
  const pending = useRef<{ key: string; workId: string } | null>(null)

  return useMutation({
    mutationFn: async (input: NewWorkInput) => {
      const key = fileKey(input.file)
      const resume = pending.current?.key === key ? pending.current.workId : null

      let workId: string
      let upload: PrepareUpload['upload'] | null = null

      if (resume === null) {
        const prepared = await prepareWork(input)
        workId = prepared.workId
        upload = prepared.upload
      } else {
        workId = resume
        try {
          upload = (await reissueUpload(resume)).upload
        } catch (e) {
          // 이미 다 올라가 있었다. 2단계를 건너뛰고 완료만 다시 부른다
          if (!(e instanceof ApiError) || e.serverCode !== 'UPLOAD_ALREADY_COMPLETED') throw e
        }
      }

      // 실패해도 이 작품으로 이어갈 수 있게 먼저 적어둔다
      pending.current = { key, workId }
      if (upload !== null) await putToStorage(upload, input.file)
      const done = await completeWork(workId)
      pending.current = null
      return done
    },
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: ['works'] })
      void qc.invalidateQueries({ queryKey: ['me', 'works'] })
      void qc.invalidateQueries({ queryKey: ['styles'] })
    },
  })
}

/* 출품할 때 같이 보내는 것.
 *
 * **전에는 workId 만 보냈다.** SC-14 에서 스타일을 고르고 태그를 달고 설명을
 * 쓰게 해놓고 그 값을 아무 데도 안 보내고 있었다 — 화면만 있고 배선이 없었다.
 *
 * `workId` 말고는 전부 선택이다. 보관함에서 바로 출품하는 길(SC-15)은
 * 확인 화면을 안 거치므로 붙일 값이 없다.
 *
 * 🟡 **요청 몸통 모양은 아직 BE 와 확정 전이다.** 응답 쪽 `PromptSchema` 는
 *    공개일 때 text·model, 판매일 때 price 로 갈라지는데, 요청은 무엇을
 *    보내든 서버가 갈라 담아야 해서 여기서는 평평하게 보낸다. */
export interface SubmitInput {
  workId: string
  /** 올리는 사람이 붙인 이름. 안 보내면 서버가 생성 때 값(프롬프트)을 그대로 둔다 */
  title?: string | null
  styleId?: string
  tags?: string[]
  description?: string | null
  /** 생성 정보. 파일로 올린 작품은 **자진 신고**다. 명세 §8.5 SC-11 */
  model?: string | null
  prompt?: string | null
  promptVisibility?: 'public' | 'for_sale' | 'private'
  /** 판매일 때만. 최소 단위 정밀도 때문에 문자열이다 */
  promptPrice?: string | null
}

export function useSubmitWork() {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: ({ workId, ...body }: SubmitInput) =>
      request(`/studio/works/${workId}/submit`, UploadAckSchema.partial(), {
        method: 'POST',
        body,
      }),
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: ['studio', 'creations'] })
      // 출품하면 내 작품 목록이 달라진다. 안 비우면 방금 낸 것이 안 보인다
      void qc.invalidateQueries({ queryKey: ['me', 'works'] })
      void qc.invalidateQueries({ queryKey: meQueryKey })
    },
  })
}
