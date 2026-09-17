import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { request } from '@/shared/api/client'
import {
  GenerateAckSchema,
  GenerateJobSchema,
  SettleAckSchema,
  StudioCreationListSchema,
  ClassificationSchema,
  UploadAckSchema,
  type Aspect,
  type Resolution,
} from '@/shared/api/schema'
import { meQueryKey } from '@/features/account/model/session'

/** 오늘 만든 것. 생성이 끝날 때마다 새로고침한다 */
export function useCreations() {
  return useQuery({
    queryKey: ['studio', 'creations'],
    queryFn: () => request('/studio/creations', StudioCreationListSchema),
  })
}

export function useClassification(workId: string | null) {
  return useQuery({
    queryKey: ['studio', 'classification', workId],
    queryFn: () => request(`/studio/works/${workId}/classification`, ClassificationSchema),
    enabled: workId !== null,
  })
}

export interface GenerateInput {
  modelId: string
  prompt: string
  negative: string
  aspect: Aspect
  resolution: Resolution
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

export function useUpload() {
  return useMutation({
    mutationFn: (file: File) => {
      const form = new FormData()
      form.append('file', file)
      return request('/studio/upload', UploadAckSchema, { method: 'POST', body: form })
    },
  })
}

export function useSubmitWork() {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: (workId: string) =>
      request(`/studio/works/${workId}/submit`, UploadAckSchema.partial(), { method: 'POST' }),
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: ['studio', 'creations'] })
      void qc.invalidateQueries({ queryKey: meQueryKey })
    },
  })
}
