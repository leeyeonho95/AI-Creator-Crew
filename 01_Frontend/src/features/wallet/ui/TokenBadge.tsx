import { useMyTokens } from '../api/balance'
import { NO_VALUE } from '@/shared/lib/glyph'

/* 네브바의 토큰 잔액.
 *
 * **`me.tokenBalance` 를 읽으면 안 된다.** `/api/users/me` 는 그 필드를 주지 않고,
 * 줘서도 안 된다 — 모든 화면이 세션 판정에 쓰는 경로라 체인을 물리면 RPC 가
 * 흔들릴 때 전원이 로그아웃된다(`api/balance` 주석). 전에 그 값을 읽고 있어서
 * **잔액이 영영 안 보였다.** `undefined` 라 자리가 통째로 접혔다.
 *
 * 네 가지 상태를 구분한다. 뭉치면 사람이 할 일이 달라지는데 화면이 같아진다.
 *
 *   불러오는 중   아무것도 안 그린다. 숫자가 튀는 것보다 낫다
 *   지갑 없음     안 그린다. 네브바에 이미 연결 권유가 떠 있다
 *   조회 실패     「— T」. 0 으로 그리면 진짜 0 과 구분이 안 된다
 *   정상          숫자
 */
export function TokenBadge() {
  const { query, balance } = useMyTokens()
  const { data, isPending, isError } = query

  if (isPending) return null

  // provider 가 'none' 이면 지갑이 안 붙은 것이다. 네브바 맨 끝의 연결 권유가 그 자리를 맡는다
  if (!isError && data?.provider === 'none') return null

  const text = isError || balance == null ? `${NO_VALUE} T` : `${balance.toLocaleString()} T`

  return (
    <span
      className="whitespace-nowrap font-mono text-base text-ink-2"
      title={isError ? '잔액을 확인할 수 없습니다' : undefined}
    >
      {text}
    </span>
  )
}
