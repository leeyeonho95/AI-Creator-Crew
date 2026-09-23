import { useEffect, useRef } from 'react'

export function EntranceStage({ onReady, onError }: { onReady: () => void; onError: () => void }) {
  const host = useRef<HTMLDivElement>(null)
  useEffect(() => {
    let cancelled = false
    let dispose: (() => void) | undefined
    import('../three/entranceScene')
      .then(({ mountEntranceScene }) => {
        if (cancelled || !host.current) return
        dispose = mountEntranceScene(host.current, onReady, onError)
      })
      .catch(() => {
        if (!cancelled) onError()
      })
    return () => {
      cancelled = true
      dispose?.()
    }
  }, [onReady, onError])
  return (
    <div ref={host} className="entrance-stage" data-testid="entrance-3d-stage" aria-hidden="true" />
  )
}
