import {
  createContext,
  useContext,
  useRef,
  useState,
  type CSSProperties,
  type ReactNode,
} from 'react'
import { Link } from 'react-router'
import { Button } from '@/shared/ui/Button'
import { PATH } from '@/shared/config/routes'
import { useMyTokens } from '@/features/wallet/api/balance'
import { useStudioModels } from '@/features/studio/api/queries'
import { useWalletInstalled } from '@/features/wallet/model/useWalletInstalled'
import { useWalletConnection } from '@/features/wallet/model/useWalletConnection'
import { METAMASK_DOWNLOAD_URL } from '@/shared/lib/wallet'
import { ASSET } from '@/shared/config/asset'
import './StudioGate.css'
import { NO_VALUE } from '@/shared/lib/glyph'

/** 작업실 배경. **CSS 로 다시 그리지 않는다** — 나뭇결도 초록 벽의 수채
 *  얼룩도 그림에 있다. 캔버스(흰 종이)가 이 그림 가운데에 있고, 그 위에
 *  글을 얹는다 */
const STUDIO_BACKDROP = `${ASSET}brand/studio-easel.webp`

/* 작업실 문.
 *
 * **다른 화면과 성격이 다르다 — 여기서만 토큰이 나간다.**
 * 그냥 들어가서 프롬프트를 쓰고 보내면 그제야 「10 T 부족」이 뜬다.
 * 지갑이 없으면 거기서 또 막힌다. 들어가기 전에 셋을 한 번 보여준다 —
 * 잔액, 한 장 값, 지갑.
 *
 * ── 장애물이 되지 않게 ────────────────────────────────────
 *
 * 매번 뜨면 두 번째부터는 연출이 아니라 방해물이다. 그래서 조건을 건다.
 *
 *   한 세션에 한 번    랜딩 입장과 같은 방식이다
 *   들어가기는 항상     막지 않는다. 지갑 없이도 지난 생성은 볼 수 있다
 *   움직임을 끈 사람    연출 목적이면 건너뛴다
 *
 * **막힌 상태는 예외다.** 지갑이 없거나 잔액이 모자라면 매번 보여준다.
 * 그건 연출이 아니라 「지금 만들 수 없는 이유」라서, 한 번 보고 잊으면
 * 안으로 들어가 같은 벽에 다시 부딪친다.
 */

const SEEN_KEY = 'arc:studio-entered'

function alreadyEntered() {
  try {
    return globalThis.sessionStorage?.getItem(SEEN_KEY) === '1'
  } catch {
    return false
  }
}

/* 안쪽 화면에서 이젤로 돌아가는 길.
 *
 * 나가기 버튼이 작업 화면(`children`) 안에 있어야 하는데 문을 여닫는 상태는
 * 여기 있다. 그래서 함수만 내려보낸다.
 *
 * 기본값이 빈 함수라 `StudioGate` 밖에서 불러도 터지지 않는다 — 버튼이
 * 딴 데로 옮겨가도 화면이 죽지는 않는다. */
const LeaveContext = createContext<() => void>(() => {})

/** 작업 화면에서 이젤로 돌아간다. `StudioGate` 안에서만 뜻이 있다. */
export function useStudioLeave() {
  return useContext(LeaveContext)
}

function prefersReducedMotion() {
  try {
    return globalThis.matchMedia?.('(prefers-reduced-motion: reduce)').matches ?? false
  } catch {
    return false
  }
}

export function StudioGate({ children }: { children: ReactNode }) {
  const models = useStudioModels()
  const tokens = useMyTokens()
  const installed = useWalletInstalled()
  const wallet = useWalletConnection(installed === true)

  /* 두 가지를 갈라 둔다.
     passed  이번에 「들어가기」를 눌렀는가 — 누르면 무조건 통과한다
     seen    이 세션에 이미 지난 적이 있는가 — 막힌 게 없을 때만 통과 근거다 */
  const [passed, setPassed] = useState(false)
  /* **나가기를 누르면 이 값이 문을 다시 닫는다.**
     `seen` 과 `prefersReducedMotion()` 을 이겨야 한다 — 둘 중 하나라도 참이면
     아래에서 곧바로 안쪽 화면을 그려버려서, 나가도 제자리로 돌아온다 */
  const [left, setLeft] = useState(false)
  /** 한 번이라도 안쪽을 그렸는가. **작업 중에 문이 다시 닫히지 않게** 한다 —
   *  상태가 아니라 ref 인 이유는 이 값 때문에 다시 그릴 필요가 없어서다 */
  const entered = useRef(false)
  const seen = alreadyEntered()

  /* **보여주는 숫자는 체인 잔액이다.** 전에는 홀드를 뺀 값을 「잔액」이라 적어서,
     네브바와 여기가 서로 다른 수를 말했다. `null` 은 「모른다」다 — 지갑 미연결·
     조회 실패가 여기 해당한다. 0 으로 치면 지갑을 연결하러 가야 할 사람을
     투표하러 보낸다 */
  const { balance, held, available } = tokens
  /* 가장 싼 모델 값을 쓴다. 「한 장에 얼마」를 묻는 사람에게는 최저가가
     답이다 — 비싼 모델을 기준으로 「모자라다」고 하면 만들 수 있는데도 막힌다 */
  const cheapest = models.data?.reduce<number | null>(
    (min, m) => (min === null || m.priceToken < min ? m.priceToken : min),
    null,
  )

  const noWallet =
    installed === false || (installed === true && !wallet.restoring && !wallet.address)
  /* **막는 판단은 쓸 수 있는 몫으로 한다.** 홀드가 잡혀 있으면 체인 잔액이
     넉넉해도 실제로는 못 만든다 */
  const poor =
    available !== null && cheapest !== null && cheapest !== undefined && available < cheapest
  const blocked = noWallet || poor

  /* 판정이 끝나기 전에 문을 그리면, 이미 갖춘 사람에게 한 번 번쩍인다.
     지갑 설치 여부는 처음에 null 이다 */
  if (installed === null) return null

  /* **누른 사람은 언제나 들어간다.** 막힌 상태여도 막지 않는다 —
     지갑이 없어도 지난 생성은 볼 수 있고, 안에서 다시 안내한다.

     ⚠️ **한 번 들어왔으면 「나가기」 전까지 안 닫는다.**

     전에는 `blocked` 가 바뀌면 문 화면으로 되돌아갔다. `blocked` 는 지갑과
     잔액으로 계산되는데 **생성 중에 잔액이 갱신되면서 흔들린다.** 그때마다
     안쪽 화면이 통째로 언마운트됐다 — AI 가이드의 대화도 고른 것도 사라지고,
     주제 없는 문장(`an image`)이 조립되어 엉뚱한 그림이 나왔다 (2026-09-26).

     작업 중에 문이 다시 닫히는 건 어느 경우든 버그다. 잔액이 모자라면
     **안쪽에서** 알린다 — 그 자리가 이미 있다(`blockedReason`). */
  const canEnter = passed || (!left && !blocked && (seen || prefersReducedMotion()))
  if (canEnter) entered.current = true
  if (entered.current && !left) {
    return <LeaveContext value={leave}>{children}</LeaveContext>
  }

  /* 나간다. **세션 기록도 지운다** — 남겨두면 `seen` 이 참이라 문이 다시
     열려버린다. 다음에 스튜디오에 오면 이젤을 한 번 더 본다 */
  function leave() {
    try {
      globalThis.sessionStorage?.removeItem(SEEN_KEY)
    } catch {
      // 지우기가 막혀도 나가는 것은 된다. left 가 문을 닫는다
    }
    setPassed(false)
    setLeft(true)
    /* **들어왔던 기록도 지운다.** 안 그러면 문이 다시 안 닫힌다 */
    entered.current = false
  }

  function enter() {
    setLeft(false)
    try {
      globalThis.sessionStorage?.setItem(SEEN_KEY, '1')
    } catch {
      // 저장이 막혀 있어도 들어가는 것은 된다. 다음에 한 번 더 볼 뿐이다
    }
    setPassed(true)
  }

  return (
    <div
      className="studio-stage"
      /* 뒤에 깔 흐린 배경이 같은 그림을 쓴다. `public/` 파일이라 CSS 에 경로를
         직접 못 적는다(배포 base 가 안 붙는다) — 변수로 내려준다 */
      style={{ '--studio-backdrop': `url(${STUDIO_BACKDROP})` } as CSSProperties}
    >
      {/* 배경은 **그림 한 장**이다. 글과 버튼은 전부 그 위에 얹은 HTML 이라
          잔액이 바뀌어도 지갑을 연결해도 그대로 따라 바뀐다 */}
      <div className="studio-plane">
        <img
          className="studio-image"
          src={STUDIO_BACKDROP}
          alt=""
          draggable={false}
          fetchPriority="high"
          decoding="async"
        />

        <div className="arc-rise studio-content">
          <header className="studio-head">
            <h1 className="studio-title font-display">작업실</h1>
            <p className="studio-lead">※ 들어가기 전에 확인해주세요</p>
          </header>

          <div className="studio-rule" aria-hidden="true" />

          <dl>
            <Row label="잔액">
              {balance === null ? (
                // 지갑 미연결이거나 조회 실패다. 0 을 그리면 없는 것과 모르는 것이 구분되지 않는다
                <span className="text-mute">{NO_VALUE}</span>
              ) : (
                <span className={poor ? 'text-accent' : ''}>{balance.toLocaleString()} T</span>
              )}
            </Row>

            {/* **숫자가 다른 이유를 감추지 않는다.** 위 잔액은 체인 값이라 네브바와
                같은데, 홀드가 있으면 그만큼은 지금 못 쓴다. 이 줄이 없으면
                「잔액이 있는데 왜 못 만드냐」가 된다 */}
            {held > 0 && (
              <Row label="생성 중">
                <span className="text-mute">{held.toLocaleString()} T 잡혀 있습니다</span>
              </Row>
            )}

            <div className="studio-rule" aria-hidden="true" />

            <Row label="한 장 만들기">
              {cheapest === null || cheapest === undefined ? (
                <span className="text-mute">{NO_VALUE}</span>
              ) : (
                <span>{cheapest} T 부터</span>
              )}
            </Row>

            <div className="studio-rule" aria-hidden="true" />

            <Row label="지갑">
              {installed === false ? (
                <span className="text-accent">설치되지 않았습니다</span>
              ) : wallet.restoring ? (
                <span className="text-mute">확인 중</span>
              ) : !wallet.address ? (
                <span className="text-accent">연결되지 않았습니다</span>
              ) : !wallet.onSsafyChain ? (
                <span className="text-accent">다른 네트워크</span>
              ) : (
                <span className="text-ok">연결됨</span>
              )}
            </Row>
          </dl>

          <div className="studio-rule" aria-hidden="true" />

          {/* **버튼은 하나다.** 「들어가기」 옆에 「MetaMask 설치」를 나란히 두었더니
              둘 중 무엇을 눌러야 하는지가 안 보였다 — 지갑이 없으면 들어가 봐야
              아무것도 못 만드는데 들어가기가 더 커서 그쪽으로 손이 갔다.

              지금 막고 있는 것 하나만 골라 그 일을 시킨다. 다 갖췄을 때만
              「스튜디오 입장」이 된다.

                설치 안 됨      MetaMask 설치      → 받으러 보낸다
                연결 안 됨      MetaMask 연결      → 연결 창을 연다
                다른 네트워크   싸피 체인으로 전환  → 전환을 요청한다
                다 갖춤        스튜디오 입장      → 들어간다 */}
          <div className="studio-actions">
            {installed === false ? (
              /* **버튼이 아니라 링크다.** 바깥으로 나가는 길이라 가운데 클릭도
                 새 탭도 되어야 한다. 생김새만 버튼과 같게 입힌다 */
              <a
                href={METAMASK_DOWNLOAD_URL}
                target="_blank"
                rel="noreferrer"
                className="studio-cta bg-accent text-accent-fg hover:brightness-115 active:brightness-95"
              >
                MetaMask 설치
              </a>
            ) : wallet.restoring ? (
              /* 아직 지갑을 확인하는 중이다. 이 몇 백 밀리초에 「연결」을 띄우면
                 이미 연결해 둔 사람에게 한 번 번쩍인다 */
              <Button disabled>확인 중</Button>
            ) : !wallet.address ? (
              <Button onClick={() => void wallet.connect()} disabled={wallet.busy}>
                {wallet.busy ? '지갑 창을 확인해주세요' : 'MetaMask 연결'}
              </Button>
            ) : !wallet.onSsafyChain ? (
              /* 전환만 하는 함수가 이 훅에는 없다. `connect()` 가 계정 요청 뒤
                 전환까지 하는데, 이미 연결돼 있으면 계정 요청이 즉시 돌아와
                 전환만 일어난다 */
              <Button onClick={() => void wallet.connect()} disabled={wallet.busy}>
                {wallet.busy ? '지갑 창을 확인해주세요' : '싸피 체인으로 전환'}
              </Button>
            ) : (
              <Button onClick={enter}>스튜디오 입장</Button>
            )}

            {/* 토큰은 지갑과 다른 축이라 버튼에 안 넣는다. 지갑을 다 갖춰도
                모자랄 수 있고, 그때 할 일은 「입장」이 아니라 「벌기」다 */}
            {poor && (
              <Link to={PATH.PLAY} className="studio-link">
                투표해서 토큰 벌기
              </Link>
            )}
          </div>
        </div>
      </div>
    </div>
  )
}

function Row({ label, children }: { label: string; children: ReactNode }) {
  return (
    <div className="studio-row">
      <dt>{label}</dt>
      <dd>{children}</dd>
    </div>
  )
}
