import type { ReactNode } from 'react'
import { Link, useLocation, useSearchParams } from 'react-router'
import { Chip } from '@/shared/ui/Chip'
import { ExhibitBar, ExhibitHead } from '@/shared/ui/Exhibit'
import { PATH } from '@/shared/config/routes'
import { useStyles } from '@/features/gallery/api/queries'
import { MyPosition } from './MyPosition'

/* 랭킹 네 화면의 껍데기.
 *
 * ── 축이 둘이다 ───────────────────────────────────────────
 *
 *              작품          창작자
 *   월별       /rank         /rank/users            ← 기본
 *   누적       /rank/total   /rank/total/users
 *
 * **세로축이 먼저다.** 월별과 누적은 세는 값 자체가 다르다 —
 * 그 달에 받은 표냐, 쌓인 레이팅이냐. 표의 열까지 바뀐다.
 * 작품·창작자는 같은 값을 누구 기준으로 묶느냐일 뿐이다.
 * 그래서 위 탭이 기간이고, 아래 탭이 대상이다.
 *
 * **월별이 앞이고 기본이다.** 이번 달에 무슨 일이 벌어지는지가 먼저 보여야
 * 다시 올 이유가 생긴다 — 누적은 한 번 굳으면 잘 안 바뀐다.
 *
 * 두 탭이 같은 모양이면 어느 쪽이 위인지 안 보인다. 기간은 제호 옆에서
 * 크게 밑줄로, 대상은 도구막대 왼쪽에서 작게 진하기로 가른다.
 *
 * **기본 단위는 작품이다.** 레이팅이 작품마다 쌓이므로 순위도 작품으로 나온다.
 * 창작자는 그것을 집계한 파생 지표라 탭으로 분리한다. SC-17
 *
 * **스타일은 항상 하나가 골라져 있다.** 「전체」를 두면 서로 한 경기도 안 한
 * 스타일들을 한 줄로 세우게 된다. 자세한 이유는 useRankStyle 참조.
 *
 * ── 지면 ──────────────────────────────────────────────────
 *
 * 순위표인데 **순위가 안 보였다.** 제호(150px) + 탭(56px) + 스타일 띠(150px)
 * 로 상단 400px 을 쓰는 바람에 1위 액자가 화면 끝에 걸쳐서 이름과 레이팅이
 * 잘렸고, 하단에 띄운 「내 위치」가 남은 것마저 덮었다.
 *
 * 탭 두 층을 새로 얹으면서도 **줄은 안 늘렸다.** 기간은 제목 줄 오른쪽,
 * 대상은 스타일 띠 왼쪽에 끼운다. 상위 3작이 통째로 첫 화면에 들어온다.
 */

interface RankShellProps {
  styleId: string | null
  onStyle: (id: string) => void
  /** 제목 옆 한 줄. 월별 화면이 「2026년 9월 · 집계 중」을 넘긴다 */
  lead?: ReactNode
  children: ReactNode
}

export function RankShell({ styleId, onStyle, lead, children }: RankShellProps) {
  const styles = useStyles()
  const { pathname } = useLocation()
  const [params] = useSearchParams()

  // `/rank/total`·`/rank/total/users` 만 누적이다. 나머지는 월별
  const total = pathname.startsWith(PATH.RANK_TOTAL)
  const onUsers = pathname.endsWith('/users')

  /* 고른 스타일을 탭 사이로 들고 다닌다. 안 붙이면 월별로 넘어갈 때마다
     첫 스타일로 되돌아가서, 보던 스타일을 매번 다시 고르게 된다 */
  const qs = params.toString()
  const href = (to: string) => (qs ? `${to}?${qs}` : to)

  /* 기간을 바꿔도 보던 대상은 유지한다 — 창작자를 보다가 월별을 누르면
     월별 창작자로 간다. 작품으로 떨어뜨리면 한 번 더 눌러야 한다 */
  const periods = [
    { label: '월별', to: onUsers ? PATH.RANK_USERS : PATH.RANK, active: !total },
    {
      label: '누적',
      to: onUsers ? PATH.RANK_TOTAL_USERS : PATH.RANK_TOTAL,
      active: total,
    },
  ]

  const subjects = [
    { label: '작품', to: total ? PATH.RANK_TOTAL : PATH.RANK, active: !onUsers },
    { label: '창작자', to: total ? PATH.RANK_TOTAL_USERS : PATH.RANK_USERS, active: onUsers },
  ]

  return (
    /* **넓게 쓴다.** 1024 로 묶어두면 1440 화면에서 좌우 200px 씩이 그냥 빈다.
       여기 주인공은 상위 3작 액자라 폭이 곧 작품 크기다 */
    <div className="mx-auto max-w-7xl">
      <ExhibitHead
        title="순위표"
        lead={lead}
        aside={
          <div className="flex gap-5">
            {periods.map((p) => (
              <Link
                key={p.to}
                to={href(p.to)}
                aria-current={p.active ? 'page' : undefined}
                className={[
                  'border-b-2 pb-0.5 transition',
                  p.active
                    ? 'border-accent text-ink'
                    : 'border-transparent text-ink-2 hover:text-ink',
                ].join(' ')}
              >
                {p.label}
              </Link>
            ))}
          </div>
        }
      />

      {/* 내 위치가 막대 오른쪽 끝에 앉는다. 전에는 화면 아래에 띄워서
          1~3위 액자의 이름과 레이팅을 덮고 있었다.

          **누적에만 붙인다.** /rankings/me 는 누적 레이팅 순위라 월별 옆에
          두면 월별 순위인 줄로 읽힌다. 월별 내 위치는 서버에 아직 없다 */}
      <ExhibitBar
        lead={subjects.map((t) => (
          <Link
            key={t.to}
            to={href(t.to)}
            aria-current={t.active ? 'page' : undefined}
            className={[
              'text-sm transition',
              t.active ? 'font-display text-ink' : 'text-mute hover:text-ink-2',
            ].join(' ')}
          >
            {t.label}
          </Link>
        ))}
        aside={total ? <MyPosition styleId={styleId} /> : undefined}
      >
        {styles.data?.map((s) => (
          // 고른 것을 다시 눌러도 해제되지 않는다. 빈 상태가 없는 필터다
          <Chip key={s.id} selected={styleId === s.id} onClick={() => onStyle(s.id)}>
            {s.name}
          </Chip>
        ))}
      </ExhibitBar>

      <div className="space-y-5 pt-6">{children}</div>
    </div>
  )
}
