import { useState } from 'react'
import { Button } from '@/shared/ui/Button'
import { useStyles } from '@/features/gallery/api/queries'
import {
  useAddStyle,
  useAdminStyles,
  useResolveStyleAppeal,
  useSetStyleActive,
} from '@/features/admin/api/queries'
import type { AdminStyleStat, StyleAppeal } from '@/shared/api/schema'
import { PartialNotice } from '@/shared/ui/PartialNotice'
import { orDash } from '@/shared/lib/glyph'

/* SC-32 스타일 관리.
 *
 * **스타일을 삭제할 수 없다.** 그 스타일에 쌓인 레이팅이 갈 곳이 없다.
 * 안 쓰려면 비활성으로 두고 신규 배정만 막는다. 삭제 버튼은 만들지 않는다 —
 * 있으면 언젠가 눌린다.
 *
 * **추가도 신중해야 한다.** 스타일이 늘면 각 스타일의 표본이 희석되고,
 * 레이팅은 같은 풀 안에서만 의미가 있다. §6.0
 *
 * **이의신청은 창작자의 마지막 경로다.** 대표 스타일 변경 1회를 이미 쓴
 * 뒤에 오는 자리라, 여기서 바꾸면 변경 횟수를 소모하지 않는다.
 *
 *   왼쪽   스타일 목록 — 지표와 비활성 전환
 *   오른쪽 분류 이의신청 — 인용·기각, 그리고 스타일 추가
 */

export default function AdminStylesPage() {
  const admin = useAdminStyles()
  const styles = useStyles({ includeInactive: true })

  const styleName = (id: string) => styles.data?.find((s) => s.id === id)?.name ?? id

  if (admin.isPending) {
    return (
      <div className="grid gap-6 lg:grid-cols-2">
        <div className="h-96 animate-pulse rounded-sm bg-surface" />
        <div className="h-96 animate-pulse rounded-sm bg-surface" />
      </div>
    )
  }

  if (admin.isError || !admin.data) return <p className="text-ink-2">불러오지 못했습니다</p>

  return (
    <div className="space-y-4">
      <h1 className="font-display text-2xl text-ink">스타일 관리</h1>
      <PartialNotice unavailable={admin.data.unavailable} what="스타일 지표 일부" />

      <div className="grid gap-x-8 gap-y-6 lg:grid-cols-2">
        <section className="space-y-1.5">
          <h2 className="text-xs uppercase text-ink-2">스타일</h2>

          <div className="overflow-x-auto rounded-sm border border-line-2 bg-surface">
            <table className="w-full text-sm">
              <thead>
                <tr className="border-b border-line-2 text-left text-xs uppercase text-ink-2">
                  <th className="px-3 py-2 font-normal">이름</th>
                  <th className="px-3 py-2 text-right font-normal">작품</th>
                  <th className="px-3 py-2 text-right font-normal">경기</th>
                  <th className="px-3 py-2 text-right font-normal">정확도</th>
                  <th className="px-3 py-2 text-right font-normal">이의</th>
                  <th className="px-3 py-2 text-right font-normal"> </th>
                </tr>
              </thead>
              <tbody>
                {admin.data.styles.map((s) => (
                  <StyleRow key={s.styleId} row={s} name={styleName(s.styleId)} />
                ))}
              </tbody>
            </table>
          </div>
        </section>

        <div className="space-y-6">
          <section className="space-y-1.5">
            <h2 className="text-xs uppercase text-ink-2">분류 이의신청</h2>

            {admin.data.appeals.length === 0 ? (
              <p className="text-sm text-mute">대기 중인 이의신청이 없습니다</p>
            ) : (
              <ul className="space-y-2">
                {admin.data.appeals.map((a) => (
                  <li key={a.appealId}>
                    <Appeal appeal={a} styleName={styleName} />
                  </li>
                ))}
              </ul>
            )}
          </section>

          <AddStyle />
        </div>
      </div>
    </div>
  )
}

function StyleRow({ row, name }: { row: AdminStyleStat; name: string }) {
  const toggle = useSetStyleActive()
  /* 분석 결과가 없는 화풍은 경고하지 않는다. 모르는 것과 나쁜 것은 다르다 */
  const low = row.accuracy !== null && row.accuracy < 0.85

  return (
    <tr className="border-b border-line-2/60">
      <td className="px-3 py-1.5 text-ink">
        {name}
        {!row.isActive && <span className="ml-2 font-mono text-xs text-mute">비활성</span>}
      </td>
      <td className="px-3 py-1.5 text-right font-mono tabular-nums text-ink-2">{row.works}</td>
      <td className="px-3 py-1.5 text-right font-mono tabular-nums text-ink-2">
        {orDash(row.matches)}
      </td>
      <td
        className={`px-3 py-1.5 text-right font-mono tabular-nums ${low ? 'text-accent' : 'text-ink-2'}`}
      >
        {row.accuracy === null ? '-' : `${Math.round(row.accuracy * 100)}%`}
      </td>
      <td className="px-3 py-1.5 text-right font-mono tabular-nums text-ink-2">{row.appeals}</td>
      <td className="px-3 py-1.5 text-right">
        {/* 켜고 끄기는 됐는데 지표 조각만 못 받은 경우. 바뀐 한 줄의 응답에도 unavailable 이 온다 */}
        {toggle.data && toggle.data.unavailable.length > 0 && (
          <span role="status" className="mr-2 text-xs text-ink-2">
            바꿨습니다 · 지표 일부 확인 불가
          </span>
        )}
        <Button
          size="sm"
          variant="ghost"
          onClick={() => toggle.mutate({ styleId: row.styleId, isActive: !row.isActive })}
          disabled={toggle.isPending}
        >
          {row.isActive ? '비활성' : '활성'}
        </Button>
      </td>
    </tr>
  )
}

/** 두 점수가 붙어 있을수록 사람이 볼 값이 있다. **근거 없이 인용하면
 *  분류 정확도 지표가 의미를 잃는다** */
function Appeal({
  appeal: a,
  styleName,
}: {
  appeal: StyleAppeal
  styleName: (id: string) => string
}) {
  const resolve = useResolveStyleAppeal()
  const close = Math.abs(a.confidence.from - a.confidence.to) < 0.1

  return (
    <div className="flex gap-3 rounded-sm border border-line-2 bg-surface p-3">
      <img
        src={a.thumbUrl}
        alt=""
        className="size-20 shrink-0 rounded-sm bg-sunken object-contain"
      />

      <div className="min-w-0 flex-1 space-y-1.5">
        <p className="font-mono text-xs tabular-nums text-ink">
          {styleName(a.fromStyleId)} → {styleName(a.toStyleId)}
          <span className="ml-2 text-mute">
            {a.confidence.from.toFixed(2)} / {a.confidence.to.toFixed(2)}
          </span>
          {close && <span className="ml-2 text-accent">판정이 갈림</span>}
        </p>

        <p className="text-sm text-ink-2">{a.reason}</p>

        <div className="flex gap-2">
          <Button
            size="sm"
            onClick={() => resolve.mutate({ appealId: a.appealId, accept: true })}
            disabled={resolve.isPending}
          >
            인용
          </Button>
          <Button
            size="sm"
            variant="ghost"
            onClick={() => resolve.mutate({ appealId: a.appealId, accept: false })}
            disabled={resolve.isPending}
          >
            기각
          </Button>
        </div>
      </div>
    </div>
  )
}

/** 추가는 경고와 함께. **스타일이 늘면 각 스타일의 표본이 희석된다** */
function AddStyle() {
  const add = useAddStyle()
  const [name, setName] = useState('')
  const [open, setOpen] = useState(false)

  return (
    <section className="space-y-1.5">
      <h2 className="text-xs uppercase text-ink-2">스타일 추가</h2>

      {!open ? (
        <Button size="sm" variant="ghost" onClick={() => setOpen(true)}>
          새 스타일 추가
        </Button>
      ) : (
        <div className="space-y-2 rounded-sm border border-accent bg-accent-soft px-4 py-3">
          <p className="text-sm text-ink">
            스타일이 늘면 <strong>각 스타일의 표본이 희석됩니다.</strong> 레이팅은 같은 풀 안에서만
            의미가 있어서, 새 스타일은 한동안 순위가 안 나옵니다
          </p>
          <p className="text-xs text-ink-2">
            한 번 만들면 지울 수 없습니다. 비활성으로만 둘 수 있습니다
          </p>

          <div className="flex gap-2">
            <input
              value={name}
              onChange={(e) => setName(e.target.value)}
              aria-label="새 스타일 이름"
              placeholder="스타일 이름"
              className="flex-1 rounded-sm border border-line-2 bg-surface px-3 py-1.5 text-sm text-ink outline-none focus:border-ink-2"
            />
            <Button
              size="sm"
              onClick={() => {
                add.mutate(name.trim(), {
                  onSuccess: () => {
                    setName('')
                    setOpen(false)
                  },
                })
              }}
              disabled={name.trim().length < 2 || add.isPending}
            >
              추가
            </Button>
            <Button size="sm" variant="ghost" onClick={() => setOpen(false)}>
              취소
            </Button>
          </div>
        </div>
      )}
    </section>
  )
}
