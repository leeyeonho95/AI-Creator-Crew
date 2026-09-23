/* 코칭을 켜고 끄는 자리.
 *
 * **프롬프트 바 바로 위에 둔다.** 좌측 패널은 모델·비율 같은 **이미지 파라미터**이고
 * 코칭은 **프롬프트에 관한 것**이라 성격이 다르다 (`docs/ai-coaching.md` §2).
 *
 * 설계 문서는 「프롬프트 바에 버튼 하나」였는데 그 파일(`features/studio/ui/PromptBar.tsx`)이
 * 스튜디오 담당 영역이라 **건드리지 않았다.** 바로 위에 따로 두어 의도는 지키고
 * 충돌 면적을 0 으로 했다. 나중에 같이 앉아서 PromptBar 안으로 옮기면 된다.
 *
 * **기본값은 꺼짐이다.** 꺼진 동안은 평소 스튜디오와 완전히 같고 추가 호출이 없다.
 *
 * 켜졌을 때는 **눌렀다는 게 눈에 띄어야 한다.** 캔버스가 대화로 바뀌는 큰 변화라,
 * 테두리 색만 살짝 바뀌면 토글이 먹었는지 모르고 다시 누르게 된다.
 */

import { ASSET } from '@/shared/config/asset'

interface CoachToggleProps {
  on: boolean
  onChange: (v: boolean) => void
}

/** 마스코트. **꺼져 있어도 눈에 띄게 하는 장치다** — 회색 테두리 알약 하나로는
 *  있는 줄도 모르고 지나친다. 우리가 내세우는 차별점인데 그러면 아깝다.
 *
 *  ⚠️ `ASSET` 을 붙인다. 절대경로를 박으면 개발에서는 멀쩡하고 **배포에서만** 깨진다
 *     (`shared/config/asset.ts`). */
const MASCOT = `${ASSET}brand/mascot-painter-wave.webp`

export function CoachToggle({ on, onChange }: CoachToggleProps) {
  return (
    <div className="flex items-center gap-2.5">
      <img
        src={MASCOT}
        alt=""
        aria-hidden
        className={['flex-none transition-all', on ? 'size-16' : 'size-12'].join(' ')}
      />
      <button
        type="button"
        role="switch"
        aria-checked={on}
        onClick={() => onChange(!on)}
        className={[
          'flex items-center gap-2 rounded-full border px-3 py-1.5 text-sm transition',
          on
            ? 'border-accent bg-accent text-accent-fg'
            : /* 꺼진 상태에도 빛 바탕을 깐다. 회색 테두리면 눈이 안 간다 */
              'border-accent bg-accent-soft text-ink hover:opacity-90',
        ].join(' ')}
      >
        <span
          aria-hidden
          className={[
            'size-1.5 rounded-full transition',
            on ? 'animate-pulse bg-accent-fg' : 'bg-accent',
          ].join(' ')}
        />
        AI 가이드
        {on && <span className="text-xs opacity-80">켜짐</span>}
      </button>

      <span className="ml-auto text-xs text-mute">
        {on ? '끄면 평소 스튜디오로 돌아갑니다' : '뭘 적을지 막막하면 켜보세요'}
      </span>
    </div>
  )
}
