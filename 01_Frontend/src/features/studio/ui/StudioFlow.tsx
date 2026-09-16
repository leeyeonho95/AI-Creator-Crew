import type { ReactNode } from 'react'
import { useLocation } from 'react-router'
import { PATH } from '@/shared/config/routes'
import { StudioTabs } from './StudioTabs'

/* 작업형 골격 — 스튜디오 세 걸음.
 *
 * 스튜디오는 **작품이 들어오는 유일한 입구**이고, 들어오는 길은 하나의 흐름이다.
 *
 *   ① 만들거나 올린다      /studio · /studio/upload
 *   ② 분류를 확인한다      /studio/review?work=N
 *   ③ 출품한다            → 작품 상세로 나간다
 *
 * 그런데 화면 어디에도 **지금 몇 걸음째인지가 없었다.** 분류 확인에 들어가면
 * 탭마저 사라져서 흐름에서 튕겨나온 것처럼 보였고, 여기가 끝인지 더 남았는지
 * 알 길이 없었다. 폼을 채우다 말고 「이거 하면 올라가는 건가」를 묻게 된다.
 *
 * 전시형(ExhibitHead/Bar)과 무엇이 다른가 — 저쪽은 **다 차려진 것을 훑는**
 * 화면이라 도구를 얇게 눌러 작품에 자리를 내준다. 여기는 **거쳐 가는** 화면이라
 * 남은 걸음이 먼저 보여야 한다. 그래서 제호 대신 걸음을 머리에 둔다.
 *
 * **폭을 셋이 같이 쓴다.** 만들기 1392 · 올리기 672 · 분류 확인 1024 로
 * 제각각이라 한 흐름 안에서 지면이 계속 덜컥거렸다. 바깥을 하나로 묶고
 * 좁아야 하는 것(드롭존 같은)은 제 안에서 잡는다.
 */

const STEPS = [
  { no: 1, label: '만들기 · 올리기' },
  { no: 2, label: '분류 확인' },
  { no: 3, label: '출품' },
] as const

/** 지금 몇 걸음째인가. 주소로 정한다 — 화면이 따로 들고 있으면 어긋난다 */
function useStudioStep(): 1 | 2 | 3 {
  const { pathname } = useLocation()
  if (pathname.startsWith(PATH.STUDIO_REVIEW)) return 2
  return 1
}

export function StudioSteps() {
  const current = useStudioStep()

  return (
    <ol className="flex flex-wrap items-center gap-x-3 gap-y-2 border-b border-line pb-3">
      {STEPS.map((s, i) => {
        const done = s.no < current
        const here = s.no === current

        return (
          <li key={s.no} className="flex items-center gap-3">
            {/* 걸음 사이를 선으로 잇는다. 나란한 딱지 셋으로 두면
                순서가 아니라 고르는 것으로 읽힌다 */}
            {i > 0 && <span aria-hidden="true" className="h-px w-6 bg-line-2" />}

            <span className="flex items-center gap-2">
              <span
                className={[
                  'flex size-6 shrink-0 items-center justify-center font-mono text-xs',
                  here ? 'bg-ink text-bg' : done ? 'bg-sunken text-ink-2' : 'bg-sunken text-mute',
                ].join(' ')}
                aria-hidden="true"
              >
                {s.no}
              </span>

              <span
                className={`whitespace-nowrap text-sm ${here ? 'text-ink' : done ? 'text-ink-2' : 'text-mute'}`}
              >
                {s.label}
              </span>
            </span>

            {/* 읽어주는 쪽에는 눈에 보이는 굵기 대신 말로 알린다 */}
            {here && <span className="sr-only">— 지금 여기</span>}
          </li>
        )
      })}
    </ol>
  )
}

/** 스튜디오 세 화면의 공통 껍데기. 걸음 표시와 폭을 한군데서 준다. */
export function StudioFlow({ children, tabs }: { children: ReactNode; tabs?: boolean }) {
  return (
    <div className="mx-auto max-w-7xl">
      <StudioSteps />

      {/* 만들기와 올리기는 **같은 걸음의 두 입구**다. 걸음이 아니라
          방법을 고르는 것이라 걸음 표시 아래에 따로 둔다 */}
      {tabs && (
        <div className="pt-4">
          <StudioTabs />
        </div>
      )}

      <div className="pt-6">{children}</div>
    </div>
  )
}
