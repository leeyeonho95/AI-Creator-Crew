import { NavLink } from 'react-router'
import { Chip } from '@/shared/ui/Chip'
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
    <div className="mx-auto max-w-4xl space-y-5">
      <div className="flex gap-6 border-b border-line">
        {TABS.map((t) => (
          <NavLink
            key={t.to}
            to={t.to}
            end
            className={({ isActive }) =>
              [
                '-mb-px border-b-2 px-1 pb-3 text-sm transition',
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

      <div className="flex flex-wrap gap-2">
        {styles.data?.map((s) => (
          // 고른 것을 다시 눌러도 해제되지 않는다. 빈 상태가 없는 필터다
          <Chip key={s.id} selected={styleId === s.id} onClick={() => onStyle(s.id)}>
            {s.name}
          </Chip>
        ))}
      </div>

      {children}

      {/* 내 위치는 맨 아래에 붙여둔다. 남의 순위를 보다가 눈을 내리면 내가 있다 */}
      <MyPosition styleId={styleId} />
    </div>
  )
}
