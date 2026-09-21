import type { Assembled, Classify, Parsed, PromptStyle, SubjectAsk, Taxonomy } from './schema'

/* 코칭 서버 호출.
 *
 * **지금은 05_ML 을 직접 부른다.** 임시다 — 원래는 `FE → BE → ML` 이고
 * BE 프록시 6개(`/api/coach/*`)가 붙으면 `VITE_COACH_BASE` 를 지우기만 하면
 * `/api/coach` 로 돌아간다. **코드는 안 바뀐다.**
 *
 * 직통으로 부르려면 05_ML 이 CORS 를 열어야 한다.
 *
 *     cd 05_ML
 *     $env:ALLOW_CORS="1"
 *     python -m uvicorn app:app --port 8000
 *
 * 그리고 `01_Frontend/.env.local` 에
 *
 *     VITE_COACH_BASE=http://127.0.0.1:8000/coach
 *
 * ⚠️ 이 경로는 **확인용이다.** 실제로는 BE 를 거쳐야 한다 —
 *    05_ML 은 `INTERNAL_KEY` 로 막히고 브라우저에 그 키를 둘 수 없다.
 *    (지금은 키가 비어 있어 인증이 꺼진 상태라 통과한다)
 */

const BASE = import.meta.env.VITE_COACH_BASE ?? '/api/coach'

/** 코칭이 실제 서버를 보고 있나. 화면에 표시해 mock 과 헷갈리지 않게 한다 */
export const IS_DIRECT = Boolean(import.meta.env.VITE_COACH_BASE)

async function call<T>(path: string, body?: unknown): Promise<T> {
  const res = await fetch(`${BASE}${path}`, {
    method: body === undefined ? 'GET' : 'POST',
    headers: body === undefined ? undefined : { 'Content-Type': 'application/json' },
    body: body === undefined ? undefined : JSON.stringify(body),
  })
  if (!res.ok) {
    /* 서버가 이유를 적어 보낸다. 삼키면 「왜 안 되지」로 한참 헤맨다 */
    const detail = await res.text().catch(() => '')
    throw new Error(`coach ${path} ${res.status} ${detail.slice(0, 160)}`)
  }
  return (await res.json()) as T
}

export const taxonomy = (category?: string) =>
  call<Taxonomy>(`/taxonomy${category ? `?category=${encodeURIComponent(category)}` : ''}`)

export const parse = (text: string) => call<Parsed>('/parse', { text })

export const classify = (text: string, askedAxis: string | null, allowAskback = true) =>
  call<Classify>('/classify', { text, asked_axis: askedAxis, allow_askback: allowAskback })

export const subjectAsk = (valueKo: string, category?: string) =>
  call<SubjectAsk>('/subject-ask', { value_ko: valueKo, category: category ?? null })

export const subjectCount = (valueKo: string, countKo: string) =>
  call<{ en: string | null }>('/subject-count', { value_ko: valueKo, count_ko: countKo })

export const assemble = (axes: Record<string, unknown>, promptStyle: PromptStyle = 'narrative') =>
  call<Assembled>('/assemble', { axes, prompt_style: promptStyle })
