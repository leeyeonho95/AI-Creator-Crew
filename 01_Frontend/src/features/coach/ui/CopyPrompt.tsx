import { useState } from 'react'

/** 만들어진 프롬프트를 클립보드로.
 *
 *  **다른 데 붙여 넣으려고 만든다.** 여기서 바로 그려볼 수도 있지만, 이미 쓰던
 *  도구가 따로 있는 사람은 문장만 가져가고 싶어 한다. 길어서 손으로 못 옮긴다.
 *
 *  ⚠️ `navigator.clipboard` 는 **https 나 localhost 에서만** 동작한다.
 *     사내 IP 로 열어보면 조용히 실패하므로 실패도 말해준다 —
 *     아무 반응이 없으면 눌렀는지도 알 수 없다. */
export function CopyPrompt({ text }: { text: string }) {
  const [state, setState] = useState<'idle' | 'done' | 'failed'>('idle')

  return (
    <button
      type="button"
      onClick={() => {
        void navigator.clipboard
          ?.writeText(text)
          .then(() => setState('done'))
          .catch(() => setState('failed'))
        if (!navigator.clipboard) setState('failed')
        window.setTimeout(() => setState('idle'), 1600)
      }}
      className="shrink-0 rounded-sm border border-line-2 px-2 py-1 text-xs text-ink-2 transition hover:border-accent hover:text-ink"
    >
      {state === 'done' ? '복사했어요' : state === 'failed' ? '복사하지 못했어요' : '복사'}
    </button>
  )
}
