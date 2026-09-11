import { Link } from 'react-router'
import { useQuery } from '@tanstack/react-query'
import { z } from 'zod'
import { request } from '@/shared/api/client'
import { Button } from '@/shared/ui/Button'
import { to } from '@/shared/config/routes'
import { RPC_URL, SEASON_REGISTRY } from '@/features/verify/api/chain'

/* SC-28 투명성 검증 — 들머리.
 *
 * **레이팅이 조작되지 않았음을 우리가 아닌 것으로 증명한다.**
 * 그래서 이 화면의 모든 숫자는 공개 RPC 에서 직접 읽는다. 우리 API 로 읽으면
 * 검증이 아니라 「우리가 그렇다고 말하는 것」이 된다.
 *
 * 절차를 먼저 적어둔다. 무엇을 하는지 모르는 채로 버튼을 누르면 결과가
 * 초록색이든 빨간색이든 믿을 이유가 없다.
 */

const SeasonSchema = z.object({
  styleId: z.string(),
  styleSlug: z.string(),
  styleName: z.string(),
  seasonNo: z.number(),
  sealedAt: z.string().nullable(),
  txHash: z.string().nullable(),
  matchCount: z.number(),
})
const SeasonListSchema = z.array(SeasonSchema)

const STEPS = [
  '경기 로그를 내려받는다',
  '브라우저에서 머클 루트를 계산한다',
  '공개 RPC 로 체인에 봉인된 루트를 읽는다',
  '두 값을 대조한다',
  '로그로 Elo 를 처음부터 다시 계산한다',
  '확정 순위와 대조한다',
]

export default function VerifyPage() {
  const list = useQuery({
    queryKey: ['verify', 'seasons'],
    queryFn: () => request('/verify/seasons', SeasonListSchema),
  })

  return (
    <div className="mx-auto max-w-4xl space-y-5">
      <div>
        <h1 className="text-lg text-ink">직접 확인하세요</h1>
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
        {/* 탐색기가 없으니 그 사실을 숨기지 않는다 */}
        <p className="mt-2 text-xs text-mute">
          사내 체인이라 블록 탐색기가 없습니다. 대신 검증 화면이 보낸 요청과 받은 응답을 그대로
          보여줍니다.
        </p>
      </div>

      <div className="grid gap-x-8 gap-y-4 lg:grid-cols-2">
        <section className="space-y-1.5">
          <h2 className="font-mono text-[11px] tracking-widest text-mute">어떻게 확인하나</h2>
          <ol className="divide-y divide-line overflow-hidden rounded-sm border border-line bg-surface">
            {STEPS.map((s, i) => (
              <li key={s} className="flex gap-3 px-3 py-2 text-sm">
                <span className="w-4 shrink-0 text-right font-mono text-xs text-mute">{i + 1}</span>
                <span className="text-ink-2">{s}</span>
              </li>
            ))}
          </ol>
          <p className="text-xs text-mute">
            계산은 전부 이 브라우저 안에서 일어납니다. 서버가 계산한 결과를 받아오지 않습니다.
          </p>
        </section>

        <section className="space-y-1.5">
          <h2 className="font-mono text-[11px] tracking-widest text-mute">시즌</h2>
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
              {list.data.map((s) => (
                <li key={s.styleSlug} className="flex items-center gap-3 px-3 py-2.5">
                  <div className="min-w-0 flex-1">
                    <p className="text-sm text-ink">
                      {s.styleName} · 시즌 {s.seasonNo}
                    </p>
                    <p className="font-mono text-xs text-mute">
                      {s.matchCount.toLocaleString()}경기 ·{' '}
                      {s.sealedAt
                        ? `${new Date(s.sealedAt).toLocaleDateString('ko-KR')} 봉인`
                        : '봉인 대기 중'}
                    </p>
                  </div>
                  <Link to={to.verifySeason(s.styleSlug, s.seasonNo)} className="shrink-0">
                    <Button variant="ghost" size="sm">
                      확인하기
                    </Button>
                  </Link>
                </li>
              ))}
            </ul>
          )}
          <p className="text-xs text-mute">
            봉인 전 시즌도 열립니다. 체인에서 빈 값이 오는 것까지 그대로 보여줍니다.
          </p>
        </section>
      </div>
    </div>
  )
}
