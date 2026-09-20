/* 코칭 API 를 **한 곳에서** 갈아끼운다.
 *
 * `useCoach` 는 여기만 보고, mock 인지 실서버인지 모른다.
 * 월요일에 BE 프록시가 붙으면 `.env.local` 의 `VITE_COACH_BASE` 를 지우면
 * `/api/coach` 로 돌아간다 — **화면 코드는 한 줄도 안 바뀐다.**
 *
 *   없음                            mock (고정 응답)
 *   VITE_COACH_BASE=http://…:8000/coach   05_ML 직통 (확인용)
 *   VITE_COACH_BASE 지움 + BE 프록시       /api/coach  (실제)
 *
 * 테스트는 mock 을 쓴다 — 망을 타면 CI 에서 죽는다.
 */
import * as mock from './mock'
import * as server from './client'

/* 테스트는 **무조건 mock 이다.**
 *
 * vitest 도 `.env.local` 을 읽는다. 그래서 확인용으로 `VITE_COACH_BASE` 를 켜두면
 * 테스트가 실서버를 부르러 나가고, 서버가 없는 CI 에서 통째로 죽는다.
 * 실제로 그렇게 한 번 깨졌다 — 내 노트북에서만 통과하는 테스트가 된다. */
const IN_TEST = import.meta.env.MODE === 'test'

export const USE_SERVER = !IN_TEST && Boolean(import.meta.env.VITE_COACH_BASE)

export const api = USE_SERVER ? server : mock

/** 화면에 「지금 무엇을 보고 있나」를 알린다. mock 결과를 실물로 착각하면
 *  판정 품질을 잘못 판단하게 된다 */
export const SOURCE_LABEL = USE_SERVER ? 'AI 서버' : '목 데이터'
