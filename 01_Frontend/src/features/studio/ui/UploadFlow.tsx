import type { ReactNode } from 'react'
import { useLocation } from 'react-router'
import { PATH } from '@/shared/config/routes'

/* 작업형 골격 — 올리기 세 걸음.
 *
 * **작품이 리그에 들어오는 길은 하나다.** 어디서 왔든(스튜디오에서 만들었든
 * 다른 도구로 만든 파일이든) 여기를 거친다.
 *
 *   ① 무엇을 올릴지    /upload
 *   ② 분류를 확인한다  /upload/review?work=N
 *   ③ 출품한다        → 작품 상세로 나간다
 *
 * 그런데 화면 어디에도 **지금 몇 걸음째인지가 없었다.** 분류 확인에 들어가면
 * 흐름에서 튕겨나온 것처럼 보였고, 여기가 끝인지 더 남았는지 알 길이 없었다.
 * 폼을 채우다 말고 「이거 하면 올라가는 건가」를 묻게 된다.
 *
 * 전시형(ExhibitHead/Bar)과 무엇이 다른가 — 저쪽은 **다 차려진 것을 훑는**
 * 화면이라 도구를 얇게 눌러 작품에 자리를 내준다. 여기는 **거쳐 가는** 화면이라
 * 남은 걸음이 먼저 보여야 한다. 그래서 제호 대신 걸음을 머리에 둔다.
 *
 * **폭을 둘이 같이 쓴다.** 고르기 672 · 분류 확인 1024 로 제각각이라 한 흐름
 * 안에서 지면이 덜컥거렸다. 바깥을 하나로 묶고 좁아야 하는 것(드롭존 같은)은
 * 제 안에서 잡는다.
 *
 * ⚠ 스튜디오는 이 골격을 안 쓴다. 거기는 **걸음이 아니라 머무는 화면**이다 —
 *   프롬프트를 고쳐가며 몇 번이고 다시 만드는 자리라 「3걸음 중 1」이 틀린 말이
 *   된다. 만든 것을 올리기로 하는 순간 여기로 넘어온다.
 */

const STEPS = [
  { no: 1, label: '고르기' },
  { no: 2, label: '분류 확인' },
  { no: 3, label: '출품' },
] as const

/** 지금 몇 걸음째인가. 주소로 정한다 — 화면이 따로 들고 있으면 어긋난다 */
function useUploadStep(): 1 | 2 | 3 {
  const { pathname } = useLocation()
  if (pathname.startsWith(PATH.UPLOAD_REVIEW)) return 2
  return 1
}

export function UploadSteps() {
  const current = useUploadStep()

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
            {here && <span className="sr-only">, 지금 여기</span>}
          </li>
        )
      })}
    </ol>
  )
}

/** 올리기 두 화면의 공통 껍데기. 걸음 표시와 폭을 한군데서 준다. */
export function UploadFlow({ children }: { children: ReactNode }) {
  return (
    <div className="mx-auto max-w-7xl">
      <UploadSteps />
      <div className="pt-6">{children}</div>
    </div>
  )
}
