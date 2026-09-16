import { useEffect, useState } from 'react'
import { Button } from '@/shared/ui/Button'

/* 링크 복사.
 *
 * **눌렀는지 알려줘야 한다.** 클립보드는 눈에 보이는 변화가 없어서, 표시가
 * 없으면 사용자가 두 번 세 번 누른다.
 *
 * `navigator.clipboard` 는 보안 컨텍스트에서만 있다. 사내망 http 로 열면
 * 아예 없어서 그냥 던진다 — 그때는 주소를 보여주고 직접 고르게 한다.
 */
export function CopyLink({ url, label = '링크 복사' }: { url: string; label?: string }) {
  const [state, setState] = useState<'idle' | 'done' | 'failed'>('idle')

  // 표시는 잠깐이면 된다. 남겨두면 다음에 눌렀을 때 바뀐 게 없어 보인다
  useEffect(() => {
    if (state === 'idle') return
    const t = setTimeout(() => setState('idle'), 2000)
    return () => clearTimeout(t)
  }, [state])

  async function copy() {
    try {
      await navigator.clipboard.writeText(url)
      setState('done')
    } catch {
      setState('failed')
    }
  }

  return (
    <span className="flex min-w-0 items-center gap-2">
      <span className="min-w-0 truncate font-mono text-xs text-mute">{url}</span>
      <Button variant="ghost" size="sm" onClick={() => void copy()}>
        {state === 'done' ? '복사됨' : state === 'failed' ? '직접 복사해주세요' : label}
      </Button>
    </span>
  )
}
