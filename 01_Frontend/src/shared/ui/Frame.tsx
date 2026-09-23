import type { CSSProperties, ReactNode } from 'react'

/* 액자.
 *
 * **작품 크기를 네 가지로 못 박는다.** 이미지를 다루는 사이트인데 화면마다
 * 크기가 제각각이라 아무것도 강조되지 않았다. 이름을 붙여 두면 새 화면을
 * 만들 때도 안 흔들린다.
 *
 *   wall     한 점을 크게 — 투표·게임·작품 상세
 *   exhibit  격자 한 칸 — 이번 주 전시·랭킹 상위
 *   plate    목록 한 줄 — 멘토 대표작·검수 목록
 *   index    아주 작게 — 칩·아바타·첨부
 *
 * ── 액자는 세 겹이다 ──────────────────────────────────────
 *
 * 처음에는 흰 상자에 얇은 선 하나만 둘렀다. **그건 액자가 아니라 여백이었다** —
 * 매트가 벽과 같은 흰색이라 구분이 안 가서, 비율이 다른 작품이 들어오면
 * 「이미지 크기가 안 맞네」로만 읽혔다.
 *
 *   몰딩  바깥 테. 짙은 참나무. 벽에서 작품을 떼어낸다
 *   매트  안쪽 두꺼운 여백. **벽보다 확실히 밝아야** 매트로 읽힌다
 *   베벨  매트가 잘린 단면. 얇은 그림자 한 줄이면 종이 두께가 보인다
 *
 * 세로 작품이 정사각 액자에 들어가면 좌우 매트가 넓어진다. **그건 정상이다** —
 * 실제 미술관이 그렇게 건다. 매트가 매트로 보이기만 하면 어색하지 않다.
 *
 * ── exhibit 은 장식 액자다 ────────────────────────────────
 *
 * 걸어놓고 보라고 만든 자리에만 쓴다(이번 주 전시·랭킹 1~3위). 3px 테
 * 하나로는 흰 벽에서 액자로 안 읽혀서 네 겹을 얹었다.
 *
 *   단면  몰딩을 10px 로 키우고 위에서 빛을 받게 한다. 두께가 생긴다
 *   금테  매트 바깥 2px. 몰딩과 매트 사이를 갈라주는 얇은 금선
 *   룰선  매트 안쪽 9px 자리의 헤어라인. 프렌치 매트의 그 선이다
 *   그늘  벽에서 더 떨어뜨린다
 *
 * **wall 에는 얹지 않는다.** 투표는 두 장을 견주는 화면이라 액자가 눈에
 * 들어오면 안 되고, 몰딩·매트 두께를 바꾸면 면적 정규화까지 다시 재야 한다.
 */

export type FrameSize = 'wall' | 'exhibit' | 'plate' | 'index'

/* 몰딩을 로고 두 색으로 칠하는 선택지.
 *
 * **기본은 참나무다.** 작품이 주인공인 화면(갤러리 격자·랭킹·투표)에서는
 * 액자가 색을 가지면 안 된다 — 걸린 그림마다 테두리 색이 달라지면 그림의
 * 색을 견줄 수가 없다.
 *
 * 쓰는 곳은 **랜딩의 전시 줄 하나**다. 거기는 작품을 견주는 자리가 아니라
 * 「이런 것이 걸려 있다」를 보여주는 자리라서, 줄 전체가 브랜드 색을 띠는
 * 쪽이 낫다. 로고에 분홍 ㅋ 하나와 세이지 ㅋ 하나가 있는 것을 그대로 잇는다.
 *
 * ⚠ exhibit 에만 얹는다. 다른 크기는 몰딩이 1~3px 라 색을 줘도 안 보이고,
 *   wall 은 투표 화면이라 위 이유로 칠하면 안 된다.
 */
export type FrameTint = 'rose' | 'sage'

/* 여러 점을 나란히 걸 때 **자리 순서로** 색을 매긴다.
 *
 * 규칙을 여기 두는 이유 — 쓰는 곳이 둘이다(랜딩 전시 줄, 체험판 「내가 고른
 * 것」). 각자 정하면 한쪽은 분홍부터 시작하고 다른 쪽은 세이지부터 시작해서
 * 같은 지면 안에서 규칙이 둘로 갈린다.
 *
 * **작품이 아니라 자리가 색을 정한다.** 작품 번호나 아이디로 매기면 목록이
 * 바뀔 때 같은 색이 두 번 붙는다. */
export const frameTintAt = (i: number): FrameTint => (i % 2 === 0 ? 'rose' : 'sage')

const TINT: Record<FrameTint, string> = {
  rose: 'bg-rose bg-[image:var(--molding-face-rose)] shadow-[var(--frame-cast-rose)]',
  sage: 'bg-sage bg-[image:var(--molding-face-sage)] shadow-[var(--frame-cast-sage)]',
}

/** plate·index 는 고정 치수다. wall·exhibit 는 쓰는 쪽이 잰 값을 넘긴다 */
const FIXED: Partial<Record<FrameSize, number>> = {
  plate: 72,
  index: 40,
}

/** 매트 폭. 액자가 클수록 넓어야 비율이 맞는다.
 *  작은 것에는 매트를 두지 않는다 — 72px 짜리에 매트를 넣으면 그림이 사라진다 */
const MAT: Record<FrameSize, string> = {
  wall: 'p-5 sm:p-7',
  exhibit: 'p-4',
  plate: 'p-0',
  index: 'p-0',
}

/** 몰딩 두께. exhibit 만 두껍다 — 단면에 명암을 주려면 3px 로는 자리가 없다 */
const MOLDING: Record<FrameSize, string> = {
  wall: 'p-[3px]',
  exhibit: 'p-[10px]',
  plate: 'p-px',
  index: 'p-px',
}

/* 몰딩 + 매트가 먹는 두께. 바깥 치수에서 이만큼 뺀 것이 작품 자리다.
 *
 * **투표는 이 값을 알아야 한다.** 두 작품의 표시 면적을 같게 맞추는 계산을
 * 바깥 치수로 하고 있었는데, 그림이 실제로 놓이는 곳은 매트 안쪽이라
 * 가로로 긴 작품만 62px 넘쳐서 눌렸다. 면적이 10% 어긋났고, 그 차이는
 * 승패에 섞여 Elo 에 작품 실력으로 기록된다. 블록체인 스펙 v8 §5
 *
 * ⚠ 위 MOLDING·MAT 을 고치면 여기도 같이 고친다. 숫자가 갈라지면
 *   조용히 다시 어긋난다 — 화면은 멀쩡해 보인다.
 */
export const FRAME_CHROME: Record<FrameSize, { base: number; sm: number }> = {
  wall: { base: 2 * 3 + 2 * 20, sm: 2 * 3 + 2 * 28 }, // p-[3px] + p-5 / sm:p-7
  exhibit: { base: 2 * 10 + 2 * 16, sm: 2 * 10 + 2 * 16 }, // p-[10px] + p-4
  plate: { base: 2, sm: 2 }, // p-px, 매트 없음
  index: { base: 2, sm: 2 },
}

interface FrameProps {
  size: FrameSize
  /** 몰딩을 로고 두 색 중 하나로 칠한다. exhibit 전용 — 위 FrameTint 주석 참조 */
  tint?: FrameTint
  /** wall·exhibit 에서 바깥 치수를 직접 줄 때 */
  width?: number
  height?: number
  /** 걸린 작품. 없으면 빈 액자 */
  children?: ReactNode
  /** 이긴 쪽·고른 쪽에 빛이 떨어진다 */
  lit?: boolean
  /** 진 쪽은 물러난다 */
  dimmed?: boolean
  /** 몰딩 위에 얹는 것. 순위 번호처럼 작품을 가리면 안 되는 것 */
  corner?: ReactNode
  className?: string
  style?: CSSProperties
}

export function Frame({
  size,
  tint,
  width,
  height,
  children,
  lit,
  dimmed,
  corner,
  className = '',
  style,
}: FrameProps) {
  const fixed = FIXED[size]
  const box: CSSProperties = fixed ? { width: fixed, height: fixed } : { width, height }
  const big = size === 'wall' || size === 'exhibit'
  // 장식 액자. 걸어놓고 보는 자리에만 — 위 주석 참조
  const ornate = size === 'exhibit'
  /* 색은 장식 액자에만 얹는다. 다른 크기에 넘어와도 조용히 무시한다 —
     몰딩이 1~3px 인 자리에 색을 칠하면 액자가 아니라 색 테두리로 보인다 */
  const painted = ornate && tint ? TINT[tint] : ''

  return (
    <div
      className={[
        // 몰딩. 짙은 참나무라 회벽에서 작품이 떨어져 보인다
        /* 몰딩 바탕색. 칠한 액자는 제 색을 쓴다 —
           `bg-molding` 을 남겨두고 위에 얹으면 어느 쪽이 이기는지가
           Tailwind 가 CSS 를 뽑는 순서에 달린다. 아예 하나만 넣는다 */
        painted ? 'relative' : 'relative bg-molding',
        MOLDING[size],
        big ? 'rounded-[3px]' : 'rounded-sm',
        // 색칠한 액자는 몰딩면과 그늘을 그 색 것으로 갈아 끼운다
        painted ||
          (ornate
            ? 'bg-[image:var(--molding-face)] shadow-[0_0_0_1px_rgba(46,37,33,0.4),0_12px_30px_rgba(46,37,33,0.22)]'
            : big
              ? 'shadow-[0_3px_14px_rgba(46,37,33,0.16)]'
              : ''),
        'transition-[opacity,box-shadow,transform] duration-200 ease-out',
        lit ? 'shadow-[0_0_0_2px_var(--color-light),0_10px_30px_rgba(242,217,160,0.6)]' : '',
        dimmed ? 'opacity-40' : 'opacity-100',
        className,
      ].join(' ')}
      style={{ ...box, ...style }}
    >
      {/* 매트. 벽보다 밝은 보드. 장식 액자는 여기에 금테와 룰선이 같이 그려진다 */}
      <div
        className={[
          'flex h-full w-full items-center justify-center bg-mat',
          MAT[size],
          ornate ? 'shadow-[var(--mat-ornate)]' : '',
        ].join(' ')}
      >
        {/* 베벨. 매트가 잘린 단면이라 종이 두께가 보인다 */}
        <div
          className={[
            'relative flex h-full w-full items-center justify-center overflow-hidden',
            big ? 'shadow-[inset_0_0_0_1px_rgba(46,37,33,0.16)]' : '',
          ].join(' ')}
        >
          {children}
        </div>
      </div>

      {corner}

      {/* 조명. 로고의 문에서 쏟아지던 그 빛이다 —
          고른 것 위로 위에서 아래로 내려앉는다 */}
      {lit && (
        <span
          aria-hidden="true"
          className="pointer-events-none absolute inset-0 rounded-[3px] bg-gradient-to-b from-light/45 to-transparent"
        />
      )}
    </div>
  )
}
