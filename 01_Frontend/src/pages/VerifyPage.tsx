import { Link } from 'react-router'
import { useQuery } from '@tanstack/react-query'
import { Button } from '@/shared/ui/Button'
import { to } from '@/shared/config/routes'
import { listSealedSeasons, RPC_URL, SEASON_REGISTRY } from '@/features/verify/api/chain'
import {
  hasLog,
  isDemoStyle,
  limitOf,
  nameOfStyle,
  slugOfStyle,
} from '@/features/verify/model/seasons'
import { useStyles } from '@/features/gallery/api/queries'

/* SC-28 투명성 검증 — 들머리.
 *
 * **레이팅이 조작되지 않았음을 우리가 아닌 것으로 증명한다.**
 * 그래서 이 화면의 모든 숫자는 공개 RPC 에서 직접 읽는다. 우리 API 로 읽으면
 * 검증이 아니라 「우리가 그렇다고 말하는 것」이 된다.
 *
 * 절차를 먼저 적어둔다. 무엇을 하는지 모르는 채로 버튼을 누르면 결과가
 * 초록색이든 빨간색이든 믿을 이유가 없다.
 */

/* ⛔ 예전에는 `GET /api/verify/seasons` 를 스키마로 받았다. 그 엔드포인트는
   **만들지 않기로 했다** — 검증 화면이 우리 서버가 준 목록을 쓰면 우리가 준
   값을 우리가 준 값과 대조하는 꼴이라 아무것도 증명하지 못한다.
   목록은 `listSealedSeasons()` 가 체인 로그에서 직접 만든다. */

const STEPS = [
  '경기 로그를 내려받는다',
  '브라우저에서 머클 루트를 계산한다',
  '공개 RPC 로 체인에 봉인된 루트를 읽는다',
  '두 값을 대조한다',
  '로그로 Elo 를 처음부터 다시 계산한다',
  '확정 순위와 대조한다',
]

export default function VerifyPage() {
  /* 실제 화풍 이름은 서버가 준다. 시연용(255)만 우리가 이름을 붙인다 */
  const styles = useStyles()
  const styleName = (id: number) => styles.data?.find((x) => x.id === String(id))?.name
  /* **서버에 물어보지 않는다.** 우리 서버가 준 목록으로 우리 서버가 준 값을
     대조하면 아무것도 증명하지 못한다. 체인 로그를 직접 긁는다.
     한 번 받으면 오래 쓴다 — 봉인은 되돌릴 수 없어서 바뀔 일이 없다 */
  const list = useQuery({
    queryKey: ['verify', 'seasons'],
    queryFn: listSealedSeasons,
    staleTime: 10 * 60 * 1000,
    retry: false,
  })

  return (
    <div className="mx-auto max-w-4xl space-y-5">
      <div>
        <h1 className="font-display text-2xl text-ink">직접 확인하세요</h1>
        <p className="mt-1 text-sm text-ink-2">
          순위는 블라인드 투표로 쌓이고, 시즌이 끝나면 결과가 체인에 봉인됩니다. 아래 시즌을 열면{' '}
          <span className="text-ink">브라우저가 직접</span> 다시 계산해 체인 값과 대조합니다.
        </p>
      </div>

      {/* 이 문장이 화면의 전부다. 명세 SC-28 이 명시를 요구한다 */}
      <div className="rounded-sm border border-line-2 bg-surface px-4 py-3">
        <p className="text-sm text-ink">
          체인 값은 <span className="font-mono">공개 RPC</span> 에서 직접 읽습니다. 우리 서버를
          거치지 않습니다.
        </p>
        <dl className="mt-2 space-y-0.5 font-mono text-xs text-mute">
          <div className="flex gap-2">
            <dt className="w-20 shrink-0">RPC</dt>
            <dd className="min-w-0 truncate">{RPC_URL}</dd>
          </div>
          <div className="flex gap-2">
            <dt className="w-20 shrink-0">컨트랙트</dt>
            <dd className="min-w-0 truncate">{SEASON_REGISTRY}</dd>
          </div>
        </dl>
      </div>

      <div className="grid gap-x-8 gap-y-4 lg:grid-cols-2">
        <section className="space-y-1.5">
          <h2 className="text-xs uppercase text-ink-2">어떻게 확인하나</h2>
          <ol className="divide-y divide-line overflow-hidden rounded-sm border border-line bg-surface">
            {STEPS.map((s, i) => (
              <li key={s} className="flex gap-3 px-3 py-2 text-sm">
                <span className="w-4 shrink-0 text-right font-mono text-xs text-mute">{i + 1}</span>
                <span className="text-ink-2">{s}</span>
              </li>
            ))}
          </ol>
        </section>

        <section className="space-y-1.5">
          <h2 className="text-xs uppercase text-ink-2">시즌</h2>
          {list.isPending ? (
            <div className="h-64 animate-pulse rounded-sm bg-sunken" />
          ) : list.isError || !list.data ? (
            <div className="space-y-2">
              <p className="text-sm text-ink-2">시즌 목록을 불러오지 못했습니다</p>
              <Button variant="ghost" size="sm" onClick={() => void list.refetch()}>
                다시 불러오기
              </Button>
            </div>
          ) : (
            <ul className="divide-y divide-line overflow-hidden rounded-sm border border-line bg-surface">
              {list.data.map((s) => {
                const slug = slugOfStyle(s.styleId)
                const limit = limitOf(s)
                return (
                  <li
                    key={`${s.styleId}-${s.seasonNo}`}
                    className="flex items-center gap-3 px-3 py-2.5"
                  >
                    <div className="min-w-0 flex-1">
                      <p className="text-sm text-ink">
                        {nameOfStyle(s.styleId, styleName(s.styleId))} · 시즌 {s.seasonNo}
                        {isDemoStyle(s.styleId) && (
                          <span className="ml-2 rounded-full bg-sunken px-2 py-0.5 text-xs text-ink-2">
                            시연용
                          </span>
                        )}
                      </p>
                      <p className="font-mono text-xs text-mute">
                        {s.matchCount.toLocaleString()}경기 ·{' '}
                        {s.sealedAt
                          ? `${new Date(s.sealedAt * 1000).toLocaleDateString('ko-KR')} 봉인`
                          : '봉인 대기 중'}
                      </p>
                      {/* **못 여는 줄도 숨기지 않는다.** 봉인은 다섯인데 셋만
                          보여주면 그것부터가 고른 것이다. 왜 못 여는지를 적는다 */}
                      {limit && <p className="mt-0.5 text-xs text-alert">{limit}</p>}
                    </div>
                    {hasLog(s.seasonNo) ? (
                      <Link to={to.verifySeason(slug, s.seasonNo)} className="shrink-0">
                        <Button variant="ghost" size="sm">
                          확인하기
                        </Button>
                      </Link>
                    ) : (
                      <span className="shrink-0 px-3 text-xs text-mute">열 수 없음</span>
                    )}
                  </li>
                )
              })}
            </ul>
          )}
        </section>
      </div>
    </div>
  )
}
