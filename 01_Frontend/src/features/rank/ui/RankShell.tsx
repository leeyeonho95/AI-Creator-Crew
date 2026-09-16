import { NavLink } from 'react-router'
import { Chip } from '@/shared/ui/Chip'
import { ExhibitBar, ExhibitHead } from '@/shared/ui/Exhibit'
import { PATH } from '@/shared/config/routes'
import { useStyles } from '@/features/gallery/api/queries'
import { MyPosition } from './MyPosition'

/* 랭킹 두 탭의 껍데기.
 *
 * **기본 단위는 작품이다.** 레이팅이 작품마다 쌓이므로 순위도 작품으로 나오는
 * 게 맞다. 창작자는 그것을 집계한 파생 지표라 탭으로 분리한다. SC-17
 *
 * **스타일은 항상 하나가 골라져 있다.** 「전체」를 두면 서로 한 경기도 안 한
 * 스타일들의 레이팅을 한 줄로 세우게 된다. 자세한 이유는 useRankStyle 참조.
 *
 * ── 지면 ──────────────────────────────────────────────────
 *
 * 순위표인데 **순위가 안 보였다.** 제호(150px) + 탭(56px) + 스타일 띠(150px)
 * 로 상단 400px 을 쓰는 바람에 1위 액자가 화면 끝에 걸쳐서 이름과 레이팅이
 * 잘렸고, 하단에 띄운 「내 위치」가 남은 것마저 덮었다.
 *
 * 탭은 제목 줄 오른쪽으로, 스타일과 내 위치는 따라오는 한 줄로 합쳤다.
 * 상위 3작이 통째로 첫 화면에 들어온다.
 */

const TABS = [
  { to: PATH.RANK, label: '작품' },
  { to: PATH.RANK_USERS, label: '창작자' },
]

interface RankShellProps {
  styleId: string | null
  onStyle: (id: string) => void
  children: React.ReactNode
}

export function RankShell({ styleId, onStyle, children }: RankShellProps) {
  const styles = useStyles()

  return (
    /* **넓게 쓴다.** 1024 로 묶어두면 1440 화면에서 좌우 200px 씩이 그냥 빈다.
       여기 주인공은 상위 3작 액자라 폭이 곧 작품 크기다 */
    <div className="mx-auto max-w-7xl">
      <ExhibitHead
        title="순위표"
        lead="시즌 1"
        aside={
          <div className="flex gap-5">
            {TABS.map((t) => (
              <NavLink
                key={t.to}
                to={t.to}
                end
                className={({ isActive }) =>
                  [
                    'border-b-2 pb-0.5 text-sm transition',
                    isActive
                      ? 'border-accent text-ink'
                      : 'border-transparent text-ink-2 hover:text-ink',
                  ].join(' ')
                }
              >
                {t.label}
              </NavLink>
            ))}
          </div>
        }
      />

      {/* 내 위치가 막대 오른쪽 끝에 앉는다. 전에는 화면 아래에 띄워서
          1~3위 액자의 이름과 레이팅을 덮고 있었다 */}
      <ExhibitBar aside={<MyPosition styleId={styleId} />}>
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
