import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { request } from '@/shared/api/client'
import {
  GenerateAckSchema,
  GenerateJobSchema,
  TxRequestSchema,
  TxConfirmSchema,
  StudioCreationListSchema,
  ClassificationSchema,
  UploadAckSchema,
  type Aspect,
  type ChainAction,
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

/** 유저가 직접 보낼 호출 데이터를 받는다. 인코딩은 서버 몫이다 */
export function fetchTxRequest(action: ChainAction, amount: number) {
  return request('/chain/tx', TxRequestSchema, { query: { action, amount } })
}

/** 보낸 거래를 서버에 알린다. 서버가 체인에서 직접 확인한다 */
export function confirmTx(action: ChainAction, txHash: string) {
  return request('/chain/confirm', TxConfirmSchema, {
    method: 'POST',
    body: { action, txHash },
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
