import { NavLink, Outlet } from 'react-router'
import { ADMIN_NAV, PATH } from '@/shared/config/routes'

/** 운영 레이아웃.
 *
 *  서비스와 섞지 않는다. 실수로 제재 버튼을 누르는 걸 막고,
 *  관리자는 감상하러 온 게 아니라 대기열을 비우러 왔기 때문이다. 명세 §7.3 */
export function AdminLayout() {
  return (
    <div className="min-h-full bg-sunken">
      <nav className="flex items-center gap-6 bg-admin-bg px-6 py-3 text-admin-fg">
        <div className="flex items-center gap-2">
          <span className="text-lg tracking-tight">아크크</span>
          <span className="rounded-full bg-accent px-2 py-0.5 font-mono text-[10px] text-accent-fg">
            ADMIN
          </span>
        </div>

        <div className="flex items-center gap-5">
          {ADMIN_NAV.map((item) => (
            <NavLink
              key={item.path}
              to={item.path}
              end={item.path === PATH.ADMIN}
              className={({ isActive }) =>
                `text-sm ${isActive ? 'text-admin-fg' : 'text-admin-fg/60 hover:text-admin-fg'}`
              }
            >
              {item.label}
            </NavLink>
          ))}
        </div>

        <NavLink to={PATH.HOME} className="ml-auto text-sm text-admin-fg/60 hover:text-admin-fg">
          서비스로 돌아가기
        </NavLink>
      </nav>

      <main className="mx-auto max-w-6xl px-6 py-8">
        <Outlet />
      </main>
    </div>
  )
}
