interface ScreenStubProps {
  /** 기능명세서 §8 의 화면 번호 */
  sc: string
  title: string
  path: string
}

/** 아직 안 만든 화면의 자리표시.
 *
 *  구현이 끝나면 이 컴포넌트를 지운다.
 *  화면을 열었을 때 어느 명세를 봐야 하는지 바로 알 수 있게 SC 번호를 띄운다. */
export function ScreenStub({ sc, title, path }: ScreenStubProps) {
  return (
    <div className="flex min-h-[60vh] flex-col items-center justify-center gap-3 text-center">
      <span className="font-mono text-xs tracking-widest text-mute">{sc}</span>
      <h1 className="text-2xl text-ink">{title}</h1>
      <code className="rounded-full border border-line bg-surface px-3 py-1 font-mono text-xs text-ink-2">
        {path}
      </code>
      <p className="mt-2 text-sm text-mute">아직 만들지 않았다</p>
    </div>
  )
}
