import { Link } from 'react-router'
import { to } from '@/shared/config/routes'
import { RANKING_THRESHOLD } from '@/shared/lib/rating'
import { useMyRank } from '../api/queries'

/* 내 위치.
 *
 * **절대 순위보다 변화량을 앞에 둔다.** 「전체 84등」이 먼저 보이면 그날로
 * 떠난다. 「지난주 대비 +23」이 먼저다. 명세 §7.4 초보 배려
 *
 * 랭킹에 오른 작품이 없으면 등수 대신 **얼마나 남았는지**를 말한다.
 * 빈 자리를 두면 자기가 왜 없는지 모른다.
 *
 * ── 자리 ──────────────────────────────────────────────────
 *
 * 전에는 `sticky bottom-4` 로 화면 아래에 띄워 뒀다. 「남의 순위를 보다가
 * 눈을 내리면 내가 있다」는 생각이었는데, **1~3위 액자의 이름과 레이팅을
 * 그대로 덮었다.** 순위표에서 순위를 가리고 있었던 셈이다.
 *
 * 그래서 도구막대 오른쪽 끝으로 올렸다. 늘 보이는 건 같고, 덮는 것은 없다.
 * 대신 폭이 좁으니 한 줄에 들어가게 줄인다 — 작품 한 장, 등수, 변화량.
 */

export function MyPosition({ styleId }: { styleId: string | null }) {
  const me = useMyRank(styleId)

  // 막대 안에 들어가므로 자리만 잡는다. 전처럼 h-16 을 쓰면 막대가 부푼다
  if (me.isPending) return <span className="h-5 w-24 animate-pulse bg-sunken" />
  if (!me.data) return null

  const { best, pending } = me.data

  if (!best) {
    if (pending.works === 0) {
      return <span className="whitespace-nowrap text-xs text-mute">내 작품 없음</span>
    }
    return (
      <span
        className="whitespace-nowrap text-xs text-ink-2"
        // 좁은 자리라 「왜 없는지」는 제목으로 넘긴다
        title={`${RANKING_THRESHOLD}경기부터 순위에 오릅니다 · ${pending.matchesNeeded}경기 남음`}
      >
        {pending.works}장 대기 중
      </span>
    )
  }

  return (
    <Link
      to={to.work(best.workId)}
      className="flex items-center gap-2 whitespace-nowrap"
      title={`내 작품 중 최고 · ${best.total}작 중 ${best.rank}위`}
    >
      <img src={best.thumbUrl} alt="" className="size-5 shrink-0 bg-sunken object-contain" />

      {/* 변화량이 먼저다. 등수는 그다음 */}
      {best.delta !== null && (
        <span
          className={`font-mono text-xs tabular-nums ${
            best.delta > 0 ? 'text-ok' : best.delta < 0 ? 'text-accent' : 'text-mute'
          }`}
        >
          {best.delta > 0 ? '+' : ''}
          {best.delta}
        </span>
      )}

      <span className="font-mono text-xs tabular-nums text-ink">
        {best.rank}위<span className="text-mute">/{best.total}</span>
      </span>
    </Link>
  )
}
