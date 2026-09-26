import { z } from 'zod'
import { request } from '@/shared/api/client'
import type {
  Assembled,
  Classify,
  Composed,
  Parsed,
  PromptStyle,
  SubjectAsk,
  Taxonomy,
} from './schema'

/* 코칭 서버 호출.
 *
 * **기본은 BE 프록시(`/api/coach/*`)다.** 05_ML 을 직접 부르지 않는다 —
 * 세 엔드포인트가 `X-Internal-Key` 를 요구하는데 브라우저에 그 키를 둘 수 없다.
 * 프록시 계약은 `docs/coaching-api.md` 다.
 *
 * ── 왜 `request()` 위에 올렸나 ────────────────────────────────
 *
 * 전에는 맨 `fetch` 였다. **그대로 두면 POST 넷이 403 이다** — `SecurityConfig` 가
 * 쿠키 기반 CSRF 를 켜 두었는데 맨 fetch 는 `X-XSRF-TOKEN` 을 싣지 않는다.
 * 401 재발급·오류 코드 변환·`{data}` 벗기기도 `request()` 가 이미 하는 일이라,
 * 코칭만 그 밖에 두면 같은 것을 또 짜야 한다.
 *
 * **응답 모양은 검사하지 않는다.** 정본이 `05_ML/coaching/router.py` 이고 BE 는
 * 그대로 넘기기만 한다. 여기서 zod 로 다시 적으면 ML 이 키를 하나 늘릴 때마다
 * 화면이 먼저 깨진다 — 그건 우리가 원하는 실패가 아니다.
 *
 * ── 개발용 직통 ───────────────────────────────────────────────
 *
 * `VITE_COACH_BASE` 를 주면 BE 를 건너뛰고 05_ML 을 직접 부른다. **확인용이다.**
 *
 *     cd 05_ML
 *     $env:ALLOW_CORS="1"
 *     python -m uvicorn app:app --port 8000
 *
 *     # 01_Frontend/.env.local
 *     VITE_COACH_BASE=http://127.0.0.1:8000/coach
 *
 * 이 길에는 CSRF 도 쿠키도 없다. ML 의 `INTERNAL_KEY` 가 비어 있어야 통과한다.
 */

const DIRECT_BASE = import.meta.env.VITE_COACH_BASE

/** 코칭이 BE 를 건너뛰고 05_ML 을 직접 보고 있나. 화면에 표시해 헷갈리지 않게 한다 */
export const IS_DIRECT = Boolean(DIRECT_BASE)

/** 모양을 검사하지 않고 그대로 통과시킨다. 위 주석의 이유다 */
function passthrough<T>() {
  return z.custom<T>(() => true)
}

/** 개발용 직통. BE 를 거치지 않으므로 봉투도 CSRF 도 없다 */
async function direct<T>(path: string, body?: unknown): Promise<T> {
  const res = await fetch(`${DIRECT_BASE}${path}`, {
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

export const taxonomy = (category?: string) => {
  if (DIRECT_BASE) {
    return direct<Taxonomy>(
      `/taxonomy${category ? `?category=${encodeURIComponent(category)}` : ''}`,
    )
  }
  return request<Taxonomy>('/coach/taxonomy', passthrough<Taxonomy>(), { query: { category } })
}

export const parse = (text: string) => {
  const body = { text }
  if (DIRECT_BASE) return direct<Parsed>('/parse', body)
  return request<Parsed>('/coach/parse', passthrough<Parsed>(), { method: 'POST', body })
}

export const classify = (text: string, askedAxis: string | null, allowAskback = true) => {
  const body = { text, asked_axis: askedAxis, allow_askback: allowAskback }
  if (DIRECT_BASE) return direct<Classify>('/classify', body)
  return request<Classify>('/coach/classify', passthrough<Classify>(), { method: 'POST', body })
}

/* 2026-09-22 에 BE 프록시가 들어갔다(`CoachController.subjectAsk`).
   그 전에는 404 라 화면이 되묻기를 건너뛰고 그냥 진행했다. */
/* `valueEn` 은 `parse` 가 이미 옮긴 주제다. 모델에 보내는 게 아니라 **서버가
   선택지를 검증하는 데** 쓴다 — 7B 가 「골목에서 밥 먹는 고양이」에서 「밥」을
   흘려 `a cat eating` 으로 만들던 것을 대조로 막는다 (2026-09-26). */
export const subjectAsk = (valueKo: string, category?: string, valueEn?: string) => {
  const body = { value_ko: valueKo, category: category ?? null, value_en: valueEn ?? '' }
  if (DIRECT_BASE) return direct<SubjectAsk>('/subject-ask', body)
  return request<SubjectAsk>('/coach/subject-ask', passthrough<SubjectAsk>(), {
    method: 'POST',
    body,
  })
}

export const subjectCount = (valueKo: string, countKo: string) => {
  const body = { value_ko: valueKo, count_ko: countKo }
  type Counted = { en: string | null }
  if (DIRECT_BASE) return direct<Counted>('/subject-count', body)
  return request<Counted>('/coach/subject-count', passthrough<Counted>(), { method: 'POST', body })
}

/* **대화형 스튜디오**가 쓴다. 가이드는 안 쓴다.
 *
 * `/coach/*` 아래에 둔 건 서버가 그렇게 뒀기 때문이다 — 같은 LLM 을 타고
 * 프록시·인증·타임아웃이 전부 코칭과 같다. 화면에서는 `features/imagechat` 이 부른다.
 *
 * 2026-09-22 에 BE 프록시가 들어갔다(`CoachController.compose`). 그 전에는 404 라
 * 대화 한 턴이 통째로 죽었다. 계약은 `docs/studio-chat-api.md` 에 있다 */
export const compose = (
  instructionKo: string,
  prevPrompt = '',
  /** 직전 그림을 VLM 이 읽은 것. **지금은 늘 비워 보낸다** — 판독은 2단계다 */
  prevFacts: Record<string, unknown> | null = null,
) => {
  const body = { instruction_ko: instructionKo, prev_prompt: prevPrompt, prev_facts: prevFacts }
  if (DIRECT_BASE) return direct<Composed>('/compose', body)
  return request<Composed>('/coach/compose', passthrough<Composed>(), { method: 'POST', body })
}

export const assemble = (axes: Record<string, unknown>, promptStyle: PromptStyle = 'narrative') => {
  const body = { axes, prompt_style: promptStyle }
  if (DIRECT_BASE) return direct<Assembled>('/assemble', body)
  return request<Assembled>('/coach/assemble', passthrough<Assembled>(), { method: 'POST', body })
}
