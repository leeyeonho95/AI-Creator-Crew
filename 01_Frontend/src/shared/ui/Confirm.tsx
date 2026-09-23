import { useEffect, useRef } from 'react'
import { Button } from './Button'

/* 되돌리기 어려운 일 앞에서 한 번 묻는 창.
 *
 * ── 네이티브 `<dialog>` 위에 얹는다 ──────────────────────
 *
 * 직접 그리면 **초점 가두기·Esc·바깥 클릭·배경 스크롤 막기·읽어주는 기계의
 * 「창이 열렸다」 알림**을 전부 다시 만들어야 한다. 그걸 빼먹은 창은 키보드로
 * 쓰면 뒤쪽 버튼에 초점이 새어 나간다. `showModal()` 이 다 해준다.
 *
 * 쌓임 순서도 공짜다 — top layer 라 `--z-*` 어느 값보다 위에 뜬다.
 * 네브바 위로 올리려고 z-index 를 다투지 않아도 된다.
 *
 * ── 왜 confirm() 이 아닌가 ───────────────────────────────
 *
 * `window.confirm` 은 글자만 넣을 수 있다. 여기서는 **값과 동의 체크**를
 * 같이 보여줘야 한다 — 얼마가 나가는지 안 보이는 확인 창은 확인이 아니다.
 *
 * ⚠ 취소로 닫히는 길이 셋이다(닫기 버튼·Esc·바깥). 셋 다 `onCancel` 로
 *   모은다. `close` 이벤트 하나만 듣는다 — Esc 는 React 이벤트로 안 온다.
 *
 * ⚠ **`showModal`·`close` 가 없는 곳이 있다.** jsdom 30 이 아직 둘 다 구현을
 *   안 했다(`el.showModal is not a function`). 없으면 `open` 속성으로 여닫는다 —
 *   초점 가두기와 배경 막기는 못 하지만 창은 뜬다. 브라우저에서는 늘 네이티브
 *   쪽이 쓰인다(2022년부터 전 브라우저 지원).
 */

/** `showModal` 이 없는 환경에서도 열린다 */
function openDialog(el: HTMLDialogElement) {
  if (typeof el.showModal === 'function') el.showModal()
  else el.setAttribute('open', '')
}

/** 닫고 `close` 를 흘린다. 네이티브가 없으면 직접 쏜다 */
function closeDialog(el: HTMLDialogElement) {
  if (typeof el.close === 'function') el.close()
  else {
    el.removeAttribute('open')
    el.dispatchEvent(new Event('close'))
  }
}

export function Confirm({
  open,
  title,
  children,
  confirmLabel,
  cancelLabel = '취소',
  confirmVariant = 'primary',
  confirmDisabled,
  busy,
  onConfirm,
  onCancel,
}: {
  open: boolean
  title: string
  children: React.ReactNode
  confirmLabel: string
  /** 「계속 투표하기」처럼 취소했을 때 벌어지는 일을 구체적으로 말한다 */
  cancelLabel?: string
  /** 삭제·중단처럼 되돌리기 어려운 확인은 경고색으로 구분한다 */
  confirmVariant?: 'primary' | 'danger'
  /** 동의 체크 전처럼, 아직 누르면 안 될 때 */
  confirmDisabled?: boolean
  busy?: boolean
  onConfirm: () => void
  onCancel: () => void
}) {
  const ref = useRef<HTMLDialogElement>(null)

  useEffect(() => {
    const el = ref.current
    if (!el) return
    if (open && !el.open) openDialog(el)
    if (!open && el.open) closeDialog(el)
  }, [open])

  /* Esc 와 바깥 클릭은 브라우저가 닫아준다. 닫힌 사실만 위로 올린다 —
     안 올리면 `open` 이 true 로 남아서 다시 못 연다 */
  useEffect(() => {
    const el = ref.current
    if (!el) return
    const onClose = () => onCancel()
    el.addEventListener('close', onClose)
    return () => el.removeEventListener('close', onClose)
  }, [onCancel])

  return (
    <dialog
      ref={ref}
      /* 바깥을 누르면 닫는다. `<dialog>` 자체가 배경까지 포함하는 상자라
       **여기서 눌린 것이 곧 바깥**이다 — 안쪽 상자는 전파를 멈춘다 */
      onClick={() => ref.current && closeDialog(ref.current)}
      className="m-auto w-[min(28rem,calc(100vw-2rem))] bg-transparent p-0 backdrop:bg-ink/45"
    >
      <div
        onClick={(e) => e.stopPropagation()}
        className="space-y-4 border border-line-2 bg-surface px-6 py-5"
      >
        <h2 className="font-display text-xl text-ink">{title}</h2>

        <div className="space-y-3 text-sm text-ink-2">{children}</div>

        {/* 되돌리는 쪽이 왼쪽, 진행하는 쪽이 오른쪽이다 */}
        <div className="flex justify-end gap-2 border-t border-line pt-4">
          <Button variant="ghost" size="sm" onClick={() => ref.current && closeDialog(ref.current)}>
            {cancelLabel}
          </Button>
          <Button
            variant={confirmVariant}
            size="sm"
            onClick={onConfirm}
            disabled={confirmDisabled || busy}
          >
            {busy ? '보내는 중' : confirmLabel}
          </Button>
        </div>
      </div>
    </dialog>
  )
}
