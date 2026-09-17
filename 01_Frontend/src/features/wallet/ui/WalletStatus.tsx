import { useState } from 'react'
import { Button } from '@/shared/ui/Button'
import { shortenAddress, toDisplayAddress } from '@/shared/lib/wallet'
import { useWalletInstalled } from '../model/useWalletInstalled'
import { useWalletConnection } from '../model/useWalletConnection'

/* 지갑 상태.
 *
 * 게이트(WalletRequired)는 **가입·로그인 앞을 막는** 물건이라 한 번 통과하면
 * 다시 안 보인다. 그 뒤로 「지금 어느 지갑에 붙어 있나」를 볼 자리가 없었다.
 * 이건 그 자리다 — 막지 않고 보여주기만 한다.
 *
 * 상태가 넷이다. 넷을 한 줄로 뭉치면 「연결 안 됨」과 「다른 네트워크」가
 * 같은 말로 보이는데, 사람이 해야 할 일은 완전히 다르다.
 *
 *   설치 안 됨     설치부터
 *   연결 안 됨     연결 버튼
 *   다른 네트워크   전환 버튼 (연결은 돼 있다)
 *   정상          주소와 해제
 */
export function WalletStatus() {
  const installed = useWalletInstalled()
  const w = useWalletConnection(installed === true)

  /* 판정 전에 무엇이든 띄우면 이미 갖춘 사람에게 한 번 번쩍인다.
   *
   * **복원 대기는 설치돼 있을 때만 본다.** useWalletConnection 은 enabled 가
   * false 면 복원 자체를 안 돌려서 restoring 이 true 로 남는다. 그걸 그대로
   * 기다리면 지갑이 없는 사람에게는 이 블록이 영영 안 나온다 */
  if (installed === null) return null
  if (installed && w.restoring) return null

  return (
    <div className="border-b border-line py-6">
      <div className="flex flex-col gap-3 sm:flex-row sm:items-start sm:gap-8">
        <p className="shrink-0 pt-1 text-xs uppercase text-ink-2 sm:w-32">지갑</p>

        <div className="min-w-0 flex-1">
          {!installed ? (
            <Row tone="warn" label="설치되지 않았습니다">
              <p className="text-sm text-ink-2">
                작품 등록과 토큰 사용에 필요합니다. 둘러보기와 투표는 없어도 됩니다
              </p>
            </Row>
          ) : !w.address ? (
            <Row tone="warn" label="연결되지 않았습니다">
              <Button size="sm" onClick={() => void w.connect()} disabled={w.busy}>
                {w.busy ? '지갑 창을 확인해주세요' : '지갑 연결'}
              </Button>
            </Row>
          ) : !w.onSsafyChain ? (
            /* 연결은 돼 있다. 네트워크만 다르다 — 여기서 주소를 숨기면
               「연결이 풀렸나」로 읽힌다 */
            <Row tone="warn" label="다른 네트워크에 연결돼 있습니다">
              <AddressLine address={w.address} />
              <p className="mt-2 text-sm text-ink-2">
                싸피 체인이 아니면 토큰이 보이지 않습니다. 작품을 만들 때 전환을 요청합니다
              </p>
            </Row>
          ) : (
            <Row tone="ok" label="연결됨">
              <AddressLine address={w.address} />
            </Row>
          )}

          {w.error && (
            <p role="alert" className="mt-3 text-sm text-accent">
              {w.error}
            </p>
          )}
        </div>

        {w.address && (
          <Button
            size="sm"
            variant="ghost"
            onClick={() => void w.disconnect()}
            disabled={w.busy}
            /* 지갑 쪽 권한 철회를 지원하지 않는 지갑이 있다. 그래도 이 사이트는
               주소를 잊으므로 「해제」라고 쓰되 무엇이 일어나는지 붙여둔다 */
            title="이 브라우저에서 주소를 잊습니다"
          >
            연결 해제
          </Button>
        )}
      </div>
    </div>
  )
}

function Row({
  tone,
  label,
  children,
}: {
  tone: 'ok' | 'warn'
  label: string
  children?: React.ReactNode
}) {
  return (
    <div>
      <p className="flex items-center gap-2 text-base text-ink">
        {/* 색만으로 구분하지 않는다. 옆의 글자가 같은 것을 말한다 */}
        <span
          aria-hidden="true"
          className={`size-1.5 shrink-0 rounded-full ${tone === 'ok' ? 'bg-ok' : 'bg-alert'}`}
        />
        {label}
      </p>
      <div className="mt-2">{children}</div>
    </div>
  )
}

/* 주소 한 줄.
 *
 * 줄여서 보여주되 **복사는 전체**다. 줄인 값을 복사하게 하면 어딘가에 붙였을 때
 * 쓸모가 없고, 앞뒤가 같은 주소를 만드는 건 어렵지 않아서 눈으로 대조하는 것도
 * 안전하지 않다. */
function AddressLine({ address }: { address: string }) {
  const [copied, setCopied] = useState(false)

  /* **보여주는 것도 복사하는 것도 체크섬 형태다.**
     서버는 소문자로 저장하고 지갑은 체크섬으로 보여줘서, 두 값을 그대로
     나란히 두면 같은 주소가 달라 보인다. 그릴 때 한 번 맞춘다.
     체크섬은 대소문자만 다를 뿐 같은 주소라 어디에 붙여도 통한다 */
  const shown = toDisplayAddress(address)

  async function copy() {
    try {
      await navigator.clipboard.writeText(shown)
      setCopied(true)
      window.setTimeout(() => setCopied(false), 1500)
    } catch {
      // 권한이 없거나 http 라 클립보드가 막혔다. title 로 전체를 보여주고 있으므로
      // 손으로 고를 수 있다 — 실패를 따로 알리지 않는다
    }
  }

  return (
    <div className="flex flex-wrap items-center gap-2">
      <code className="font-mono text-sm text-ink" title={shown}>
        {shortenAddress(address)}
      </code>
      <button
        type="button"
        onClick={() => void copy()}
        className="border border-line-2 px-2 py-0.5 text-xs text-ink-2 transition hover:border-ink hover:text-ink"
      >
        {copied ? '복사됨' : '전체 복사'}
      </button>
    </div>
  )
}
