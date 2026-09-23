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

/** 목을 쓸까 서버를 쓸까.
 *
 *  ⚠️ **배포 빌드는 늘 서버다.** 전에는 `VITE_COACH_BASE` 가 있을 때만 서버였는데,
 *     그 변수는 개발용 직통 주소라 **배포에는 없다.** 그래서 BE 가 프록시를 달아도
 *     화면은 계속 목으로 돌고, 「목 데이터」 배지만 보고 원인을 찾게 된다.
 *     `client.ts` 는 이미 `/api/coach` 를 기본으로 두고 있었으니 둘이 어긋나 있었다.
 *
 *    test        목  — 망을 타면 CI 에서 죽는다
 *    배포 빌드    서버 (`/api/coach`, BE 프록시)
 *    개발        기본은 목. `VITE_COACH_BASE` 를 주면 05_ML 직통 */
export const USE_SERVER =
  !IN_TEST && (!import.meta.env.DEV || Boolean(import.meta.env.VITE_COACH_BASE))

export const api = USE_SERVER ? server : mock

/** 화면에 「지금 무엇을 보고 있나」를 알린다. mock 결과를 실물로 착각하면
 *  판정 품질을 잘못 판단하게 된다 */
export const SOURCE_LABEL = USE_SERVER ? 'AI 서버' : '목 데이터'
