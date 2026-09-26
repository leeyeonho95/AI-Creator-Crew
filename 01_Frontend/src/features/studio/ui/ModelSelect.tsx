import type { StudioModel } from '@/shared/api/schema'

/* 모델 고르기.
 *
 * **설명을 붙이지 않는다. 이름과 단가만.** SC-12
 *   아는 사람은 모델 이름만으로 특성을 안다.
 *   모르는 사람은 한 줄 설명으로는 어차피 판단 못 한다.
 *
 * 네이티브 select 를 쓴다. 목록이 길어져도 화면이 안 무너지고,
 * 키보드·모바일 동작을 직접 만들 필요가 없다.
 */

interface ModelSelectProps {
  models: StudioModel[]
  value: string | null
  /** 가용 잔액. **`null` 은 「모른다」다** — 지갑 미연결·조회 실패가 여기 해당한다 */
  balance: number | null
  onChange: (id: string) => void
  /** 지금 못 바꾸는 이유. 있으면 **잠그고 그 이유를 적는다.**
   *
   *  잠그기만 하면 고장으로 보이고, 안 잠그면 골라도 되돌아가서 더 나쁘다 */
  lockedReason?: string | null
}

export function ModelSelect({
  models,
  value,
  balance,
  onChange,
  lockedReason = null,
}: ModelSelectProps) {
  const picked = models.find((m) => m.id === value) ?? null
  /* 잔액을 모를 때 0 으로 치면 **모든 모델이 「모자랍니다」가 된다.** 지갑을 연결하지
     않은 사람에게 「10 개 모자람」은 틀린 말이고, 할 일도 잘못 알려준다 */
  const short = picked && balance !== null ? picked.priceToken - balance : 0

  return (
    <div>
      <div className="relative">
        <select
          value={value ?? ''}
          disabled={Boolean(lockedReason)}
          onChange={(e) => onChange(e.target.value)}
          aria-label="생성 모델"
          className="w-full appearance-none rounded-sm border border-line-2 bg-surface py-2.5 pl-3 pr-9 text-sm text-ink outline-none transition focus:border-ink-2"
        >
          {models.map((m) => (
            <option key={m.id} value={m.id}>
              {m.name} · {m.priceToken} T
            </option>
          ))}
        </select>

        {/* 네이티브 화살표는 OS 마다 달라서 배경과 안 맞는다. 직접 그린다 */}
        <span
          aria-hidden="true"
          className="pointer-events-none absolute right-3 top-1/2 -translate-y-1/2 text-xs text-mute"
        >
          ▾
        </span>
      </div>

      {/* **왜 잠겼는지 적는다.** 잠긴 셀렉트만 있으면 고장으로 보인다 */}
      {lockedReason && <p className="mt-1.5 text-xs text-mute">{lockedReason}</p>}

      {/* 잔액으로 못 사는 모델도 고를 수는 있게 둔다.
          막아버리면 왜 못 고르는지도, 얼마가 모자란지도 안 보인다 */}
      {short > 0 && <p className="mt-1.5 text-xs text-accent">토큰이 {short} 개 모자랍니다</p>}
    </div>
  )
}
