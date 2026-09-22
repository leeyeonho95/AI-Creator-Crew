import { ASSET } from '@/shared/config/asset'
import type { IntroPhase } from './introTimeline'

const SCENE = `${ASSET}brand/intro-scene.webp`
const WORDMARK = `${ASSET}brand/intro-wordmark.webp`
const MASCOT_IDLE = `${ASSET}brand/intro-mascot.webp`
const MASCOT_BACK_L = `${ASSET}brand/entrance-mascot-back-left.webp`
const MASCOT_BACK_R = `${ASSET}brand/entrance-mascot-back-right.webp`

/** 입장 화면의 그림. **연출 상태는 안 갖는다** — 받은 `phase` 를 그릴 뿐이다.
 *
 *  ── 세 장으로 나뉘어 있다 ───────────────────────────────
 *
 *    intro-scene.webp      마스코트도 글자도 없는 배경. 아치 · 화분 · 쪽지
 *    intro-wordmark.webp   ㅏ크크 + AI CREATOR CREW. 둥실둥실 떠 있다
 *    intro-mascot.webp     앞모습 마스코트. 누르면 뒤돌아 걸어 들어간다
 *
 *  한 장으로 구운 그림이면 글자를 띄울 수도, 마스코트를 걷게 할 수도 없다.
 *  **움직여야 하는 것은 전부 따로 떼어 두었다.**
 *
 *  걸어가는 뒷모습 두 장은 예전부터 있던 `entrance-mascot-back-*.webp` 다.
 *  같은 캐릭터를 같은 화풍으로 렌더한 것이라 그대로 쓴다.
 *
 *  ⚠ **확장자를 꼭 실제 파일과 맞춘다.** 이미지 경량화 때 파일이 webp 로
 *    바뀌었는데 여기만 png 로 남아 있었다. 404 라 깨진 그림이 떴는데,
 *    입장 연출은 한 번 보고 지나가는 화면이라 늦게 발견했다.
 *
 *  ── 자리는 전부 그림 기준이다 ───────────────────────────
 *
 *  마스코트가 서는 자리도, 걸어가 닿는 문지방도 배경 그림 위의 한 점이다.
 *  그래서 이 셋을 `.intro-plane` 이라는 **배경 그림과 똑같은 크기의 판**
 *  안에 넣고, 그 판 기준 좌표(cqw/cqh)로 놓는다. 화면 비율이 달라져도
 *  판이 통째로 같이 늘고 줄어서 **마스코트는 늘 같은 바닥을 딛는다.**
 *  자세한 것은 Intro.css 첫 주석.
 */
export function IntroStage({ phase, onEnter }: { phase: IntroPhase; onEnter: () => void }) {
  // 걷기 시작하면 더 못 누른다. 두 번 눌러 두 번 걷는 일을 막는다
  const busy = phase !== 'idle'

  return (
    <div className="intro-stage">
      <div className="intro-plane">
        {/* 배경. `alt` 가 빈 것은 이 그림이 말하는 것을 아래 버튼이
            이미 글로 말하고 있기 때문이다 */}
        <img className="intro-scene" src={SCENE} alt="" draggable={false} />

        {/* 문에서 나오는 빛. 그림에도 빛이 있지만 그건 멈춰 있다 —
            숨쉬는 것은 이 한 겹이고, 들어갈 때 이게 터진다 */}
        <div className="intro-glow" aria-hidden="true" />

        {/* 로고. **떠 있다.** 배경에 구워버리면 못 띄운다 */}
        <img
          className="intro-wordmark"
          src={WORDMARK}
          alt="아크크 AI Creator Crew"
          draggable={false}
        />

        {/* 마스코트도 입장 버튼이다.
            그림만 두면 「눌러도 되는 것」인 줄 모르고, 눌러본 사람은
            아무 일도 안 일어나서 죽은 화면으로 읽는다. 아래 CTA 와 같은
            일을 하지만 **손이 먼저 가는 쪽**이라 지우지 않는다.

            **이름은 CTA 와 다르게 준다.** 둘 다 「아크크 입장하기」면
            화면 낭독기의 버튼 목록에 같은 이름이 두 번 뜬다 — 뭐가 다른지
            모른 채 둘 중 하나를 고르게 된다. 하는 일은 같아도 이름은
            각자 자기가 무엇인지 말해야 한다. */}
        <button
          type="button"
          className="intro-mascot"
          onClick={onEnter}
          disabled={busy}
          aria-label="마스코트를 따라 입장하기"
          data-testid="intro-mascot"
        >
          {/* 안쪽 한 겹을 더 둔다. **바깥은 걷고 안쪽은 떠 있다.**
              한 요소에서 둘 다 하면 걷기 translate 와 둥실 translate 가
              서로 덮어쓴다 (LandingMascot 이 같은 이유로 나눠져 있다) */}
          <span className="intro-mascot__body">
            <img className="intro-mascot__frame" src={MASCOT_IDLE} alt="" draggable={false} />
            <img className="intro-mascot__frame" src={MASCOT_BACK_L} alt="" draggable={false} />
            <img className="intro-mascot__frame" src={MASCOT_BACK_R} alt="" draggable={false} />
          </span>
        </button>

        {/* 문이 삼킨 뒤 터지는 빛. 평소에는 투명해서 없는 것과 같다 */}
        <div className="intro-bloom" aria-hidden="true" />
      </div>

      {/* **판 밖이다.** 판은 들어갈 때 살짝 확대되는데, 버튼이 그 안에 있으면
          같이 커져서 화면을 덮는다 */}
      <div className="intro-ui">
        <button
          type="button"
          className="intro-cta"
          onClick={onEnter}
          disabled={busy}
          data-testid="intro-cta"
        >
          입장하기
        </button>
      </div>
    </div>
  )
}
