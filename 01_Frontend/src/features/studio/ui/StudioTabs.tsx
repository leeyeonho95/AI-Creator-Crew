import { NavLink } from 'react-router'
import { PATH } from '@/shared/config/routes'

/* 만들기 · 올리기.
 *
 * 스튜디오는 **작품이 들어오는 유일한 입구**다. 만들거나 올리거나 둘 다 여기로
 * 들어와서 스타일 확인에서 합류한다. 별도 업로드 경로를 두지 않는다. §8.5
 *
 * 주소를 나눠 뒀으므로 탭 상태를 따로 들지 않는다. 새로고침해도 그 탭이다.
 */

const TABS = [
  { to: PATH.STUDIO, label: '만들기' },
  { to: PATH.STUDIO_UPLOAD, label: '올리기' },
]

export function StudioTabs() {
  return (
    <div className="flex gap-6 border-b border-line">
      {TABS.map((t) => (
        <NavLink
          key={t.to}
          to={t.to}
          end
          className={({ isActive }) =>
            [
              'relative -mb-px border-b-2 px-1 pb-3 text-sm transition',
              isActive ? 'border-accent text-ink' : 'border-transparent text-ink-2 hover:text-ink',
            ].join(' ')
          }
        >
          {t.label}
        </NavLink>
      ))}
    </div>
  )
}
