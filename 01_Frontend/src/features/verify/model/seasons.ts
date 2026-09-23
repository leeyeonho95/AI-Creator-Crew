import type { SealedSeasonRow } from '../api/chain'

/* 시연용 시즌을 화면에서 어떻게 부를 것인가.
 *
 * 봉인된 시즌이 전부 `styleId 255` 다. 실제 화풍은 서버가 주는 1·2·3·4·5·6·9 라
 * **범위 밖**이고, 체인 파트가 일부러 그렇게 잡았다 — 진짜 화풍의 이력에
 * 데모가 섞이면 `SeasonSealed` 를 화풍으로 긁을 때 가짜가 딸려 온다.
 *
 * 그래서 화면에서도 섞지 않는다. 진짜 화풍 이름을 붙이면 **「아무것도 안
 * 속였다」를 보여주는 화면이 첫 줄부터 거짓말을 한다.**
 *
 * ⚠ 이 상수는 `features/verify` 밖으로 내보내지 않는다. 화풍 고르는 자리로
 *   새면 그때부터 `demo` 가 여덟 번째 화풍이 된다. (2026-09-21 차민지님과 합의)
 */
export const DEMO_STYLE_ID = 255
const DEMO_SLUG = 'demo'
const DEMO_NAME = '시연용 시즌'

/** 실제 화풍 슬러그는 `style-1` 꼴이라 `demo` 와 안 겹친다 */
export function slugOfStyle(styleId: number): string {
  return styleId === DEMO_STYLE_ID ? DEMO_SLUG : `style-${styleId}`
}

export function isDemoStyle(styleId: number): boolean {
  return styleId === DEMO_STYLE_ID
}

/** 화면에 쓸 이름. 실제 화풍은 `GET /api/styles` 가 준 이름을 쓴다 */
export function nameOfStyle(styleId: number, fromServer: string | undefined): string {
  if (styleId === DEMO_STYLE_ID) return DEMO_NAME
  return fromServer ?? `화풍 ${styleId}`
}

/* 경기 로그를 어디서 가져오나.
 *
 * 데모 시즌은 저장소의 고정 CSV를, 실제 시즌은 `-223`의 공개 경기 로그 API를 쓴다.
 * 봉인값은 언제나 공개 RPC에서 직접 읽으므로 서버가 로그를 주더라도 검증 의미는 유지된다.
 *
 * ⚠ **번호에서 파일 이름을 만들 수 없다.** `9999` 와 `999001` 이 **같은 골든
 *   픽스처**를 봉인한 것이라 파일 하나를 둘이 나눠 쓴다. 그래서 표다.
 *
 * ⚠ 주소에 `import.meta.env.BASE_URL` 을 붙인다. dev 배포가 `/dev/` 밑이라
 *   안 붙이면 404 다 — 로고가 안 보이던 것과 같은 함정이다.
 *
 * ⚠ **폴더 이름이 `verify` 면 안 된다.** 화면 주소도 `/verify` 라서 웹서버가
 *   같은 이름의 **실제 디렉터리**를 먼저 찾아낸다. nginx 는 디렉터리를 만나면
 *   슬래시를 붙이려고 301 을 쏘는데, alias 밑이라 그 주소에서 `/dev` 가
 *   떨어지고 https 도 http 로 내려간다 — `/dev/verify` 가 통째로
 *   `http://도메인/verify/` 로 날아가 502 가 됐다. 폴더는 `season-logs` 다.
 */
const LOG_FILE: Readonly<Record<number, string>> = {
  9001: 'demo-season-9001.csv',
  9002: 'demo-season-9002.csv',
  9003: 'demo-season-9003.csv',
  9999: 'golden.csv',
  999001: 'golden.csv',
}

type LogSeason = Pick<SealedSeasonRow, 'styleId' | 'seasonNo' | 'startsAt' | 'endsAt'>

const KST_OFFSET_SECONDS = 9 * 60 * 60

/**
 * 실제 시즌이 KST 달력 월과 정확히 일치할 때만 월별 경기 로그 API를 사용한다.
 *
 * `-223`의 임시 API는 아직 season_id가 아니라 `style + month`로 자른다. 경계가 다른
 * 시즌에 이 API를 쓰면 정상 데이터를 받아도 봉인 루트와 달라져 "조작됨"이라는 거짓
 * 경보가 난다. 시즌 테이블이 생기기 전까지는 정확한 달력 월만 열어야 한다.
 */
function calendarMonthOf(startsAt: number, endsAt: number): string | null {
  const shifted = new Date((startsAt + KST_OFFSET_SECONDS) * 1000)
  const year = shifted.getUTCFullYear()
  const monthIndex = shifted.getUTCMonth()
  const expectedStart = Date.UTC(year, monthIndex, 1) / 1000 - KST_OFFSET_SECONDS
  const expectedEnd = Date.UTC(year, monthIndex + 1, 1) / 1000 - KST_OFFSET_SECONDS

  if (startsAt !== expectedStart || endsAt !== expectedEnd) return null
  return `${year}-${String(monthIndex + 1).padStart(2, '0')}`
}

export type SeasonLogSource =
  { kind: 'static'; url: string } | { kind: 'api'; style: number; month: string }

export function logSourceOf(season: LogSeason): SeasonLogSource | null {
  const file = LOG_FILE[season.seasonNo]
  if (season.styleId === DEMO_STYLE_ID) {
    return file ? { kind: 'static', url: `${import.meta.env.BASE_URL}season-logs/${file}` } : null
  }

  const month = calendarMonthOf(season.startsAt, season.endsAt)
  if (!month) return null
  return { kind: 'api', style: season.styleId, month }
}

export function hasLog(season: LogSeason): boolean {
  return logSourceOf(season) !== null
}

/** 이 시즌을 끝까지 검증할 수 있나. 못 하면 왜 못 하는지 한 줄로 말한다 */
export function limitOf(
  season: Pick<SealedSeasonRow, 'styleId' | 'seasonNo' | 'startsAt' | 'endsAt' | 'rankingHash'>,
): string | null {
  if (!hasLog(season)) return '경기 로그가 아직 공개되지 않았습니다'
  if (/^0x0+$/.test(season.rankingHash)) {
    return '순위 해시 규칙이 정해지기 전에 봉인된 시즌입니다'
  }
  return null
}
