import { NO_VALUE } from '@/shared/lib/glyph'

/* 일부만 받은 응답 안내(MSA 6단계 정책 6).
 *
 * 화면 하나를 여러 서비스 조각으로 조립한다(토큰 내역·관리자 회원·대시보드·화풍). 한 조각이
 * 응답하지 않으면 서버는 화면을 통째로 막지 않고 **그 칸만 null 로, 빠진 조각 이름을
 * `unavailable` 로** 보낸다. 0 으로 채우지 않는다 — 「작품 0개」와 「작품 수를 모른다」는
 * 판단이 정반대라서다(어뷰징 의심, 검수 대기 0건…).
 *
 * 그래서 화면도 두 가지를 한다.
 *  - 빈 칸은 `-`(NO_VALUE)로 그린다(`orDash`). 0 으로 그리지 않는다. `—` 는 지면 서체에서 폭이 0 이라 안 보인다(shared/lib/glyph)
 *  - 무엇이 빠졌는지 맨 위에 한 줄로 알린다. 칸만 비어 있으면 고장인지 값이 없는지 모른다
 */

/** 서버가 보내는 조각 이름 → 화면 말 */
const PART_LABEL: Record<string, string> = {
  IDENTITY: '회원',
  ARTWORK: '작품',
  EVALUATION: '평가·투표',
  STUDIO: '이미지 생성',
  MENTORING: '멘토링',
  CHAIN_HASH: '거래 해시',
}

export function PartialNotice({
  unavailable,
  labels,
  what = '일부 정보',
}: {
  unavailable: readonly string[] | undefined
  /** 화면마다 다른 이름을 쓸 때(토큰 내역의 사유 이름 등) */
  labels?: Record<string, string>
  what?: string
}) {
  if (!unavailable || unavailable.length === 0) return null
  const names = [...new Set(unavailable)].map((key) => labels?.[key] ?? PART_LABEL[key] ?? key)

  return (
    <p
      role="status"
      className="rounded-sm border border-accent/60 bg-surface px-3 py-2 text-sm text-ink-2"
    >
      {what}를 지금 불러오지 못했습니다({names.join(' · ')}).{' '}
      <span className="font-mono">{NO_VALUE}</span> 로 표시한 칸은 0 이 아니라 확인하지 못한
      값입니다. 잠시 뒤 다시 열어 주세요.
    </p>
  )
}
