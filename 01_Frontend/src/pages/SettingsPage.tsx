import { Button } from '@/shared/ui/Button'
import { BackButton } from '@/shared/ui/BackButton'
import { ApiError } from '@/shared/api/client'
import { useSettings, useUpdateNickname, useUpdateSettings } from '@/features/account/api/queries'
import { AvatarPicker } from '@/features/account/ui/AvatarPicker'
import { MentorChainConfig } from '@/features/account/ui/MentorChainConfig'
import type { Settings } from '@/shared/api/schema'

/* SC-27 설정(명세의 「내 정보」).
 *
 * **화면 이름은 「설정」이다.** 명세의 「내 정보」를 그대로 쓰니 계정 메뉴에서
 * 「내 프로필」과 구분이 안 됐다 — 둘 다 「내 것을 보는 곳」으로 읽힌다.
 *
 * **랭킹 노출을 꺼도 레이팅은 쌓인다.** 이름만 순위표에서 빠진다. 레이팅까지
 * 멈추면 그 작품과 붙은 상대들의 근거가 사라진다.
 *
 * **계정을 삭제해도 작품과 경기 기록은 남는다.** 같은 이유다. 작품 하나가
 * 지워지면 그 작품에게 이기고 진 수십 개 작품의 레이팅이 근거를 잃는다.
 * 프로필과 개인정보만 지운다. **나중에 분쟁이 되므로 버튼 옆에 적어둔다.**
 *
 * **멘토 자격은 자동으로 열린다.** 신청하는 게 아니라 §6.4 조건을 채우면
 * 그 칸이 생긴다. 자격이 있어도 안 할 수 있다.
 *
 * 저장 버튼을 따로 두지 않는다. 스위치는 누른 순간이 곧 의사표시라, 저장을
 * 눌러야 반영되면 껐다고 믿고 나가는 사람이 생긴다.
 */

/** 서버 `UpdateNicknameRequest` 의 `@Size(min = 2, max = 12)` 와 같은 값이다.
 *  여기서 막아야 400 을 받고 나서 고치는 왕복이 없다 */
const NICKNAME_MIN = 2
const NICKNAME_MAX = 12

const PROMPT_LABEL: Record<Settings['promptDefault'], string> = {
  public: '공개',
  for_sale: '판매',
  private: '비공개',
}

export default function SettingsPage() {
  const settings = useSettings()
  const update = useUpdateSettings()
  // 닉네임은 구현된 API 가 따로 있다 — 설정 묶음에 섞지 않는다
  const renameMe = useUpdateNickname()

  if (settings.isPending) return <Skeleton />
  if (settings.isError || !settings.data) {
    return (
      <Shell>
        <p className="text-ink-2">설정을 불러오지 못했습니다</p>
        <Button variant="ghost" size="sm" onClick={() => void settings.refetch()}>
          다시 불러오기
        </Button>
      </Shell>
    )
  }

  const s = settings.data
  const patch = (next: Partial<Settings>) => update.mutate(next)
  const busy = update.isPending

  return (
    <Shell>
      <div className="flex items-center gap-3">
        <BackButton inline />
        <h1 className="font-display text-2xl text-ink">설정</h1>
      </div>

      <div className="grid gap-x-8 gap-y-5 lg:grid-cols-2">
        <div className="space-y-5">
          <Group title="프로필">
            {/* 사진이 맨 위다. 프로필에서 제일 먼저 보이는 것이 사진이라
                설정에서도 첫 줄이어야 어디를 고치는지가 맞물린다 */}
            <AvatarPicker src={s.profileImage} name={s.nickname} />

            <Field label="닉네임">
              <input
                defaultValue={s.nickname}
                onBlur={(e) => {
                  const v = e.target.value.trim()
                  if (v && v !== s.nickname) renameMe.mutate(v)
                }}
                maxLength={NICKNAME_MAX}
                aria-label="닉네임"
                className="w-40 rounded-sm border border-line-2 bg-bg px-2 py-1 text-right text-sm text-ink outline-none focus:border-ink-2"
              />
            </Field>
            {renameMe.isError && (
              <p role="alert" className="text-xs text-accent">
                {renameMe.error instanceof ApiError &&
                renameMe.error.serverCode === 'NICKNAME_ALREADY_EXISTS'
                  ? '이미 쓰는 닉네임입니다'
                  : `닉네임은 ${NICKNAME_MIN}~${NICKNAME_MAX}자여야 합니다`}
              </p>
            )}
            {/* 아이디는 공개 프로필 주소라서 바꾸면 남이 받은 링크가 깨진다 */}
            <Field label="아이디" hint="공개 프로필 주소로 쓰여 바꿀 수 없습니다">
              <span className="font-mono text-sm text-mute">@{s.handle}</span>
            </Field>
            {/* **누르면 아무 일도 안 일어나던 자리다.** onClick 이 없었다.
                바꿀 API 가 서버에 아직 없어서 붙일 것도 없다 — 그러면 눌리지
                않게 두고 왜 안 되는지를 적는 편이 낫다. 살아 있는 것처럼
                보이는 단추가 제일 나쁘다 */}
            <Field label="비밀번호" hint="아직 바꿀 수 없습니다">
              <Button variant="ghost" size="sm" disabled>
                변경
              </Button>
            </Field>
          </Group>

          <Group title="공개 범위">
            <Toggle
              label="공개 프로필"
              on={s.publicProfile}
              busy={busy}
              onChange={(v) => patch({ publicProfile: v })}
            />
            <Toggle
              label="랭킹 노출"
              on={s.rankVisible}
              busy={busy}
              onChange={(v) => patch({ rankVisible: v })}
            />
            <Field label="프롬프트 기본값">
              <select
                value={s.promptDefault}
                disabled={busy}
                onChange={(e) =>
                  patch({ promptDefault: e.target.value as Settings['promptDefault'] })
                }
                aria-label="프롬프트 기본값"
                className="rounded-sm border border-line-2 bg-bg px-2 py-1 text-sm text-ink outline-none focus:border-ink-2"
              >
                {(['public', 'for_sale', 'private'] as const).map((v) => (
                  <option key={v} value={v}>
                    {PROMPT_LABEL[v]}
                  </option>
                ))}
              </select>
            </Field>
          </Group>
        </div>

        <div className="space-y-5">
          {/* 자격이 없으면 이 칸이 아예 안 나온다. 신청하는 게 아니다 */}
          {s.mentor && (
            <Group title="멘토 활동" hint="조건을 채워 자격이 열렸습니다">
              <Toggle
                label="멘토링 받기"
                on={s.mentor.active}
                busy={busy}
                onChange={(v) => patch({ mentor: { ...s.mentor!, active: v } })}
              />
              <Field label="요청 비용">
                <Num
                  value={s.mentor.price}
                  unit="T"
                  busy={busy}
                  onChange={(n) => patch({ mentor: { ...s.mentor!, price: n } })}
                />
              </Field>
              <Field label="하루 최대 요청">
                <Num
                  value={s.mentor.dailyLimit}
                  unit="건"
                  busy={busy}
                  onChange={(n) => patch({ mentor: { ...s.mentor!, dailyLimit: n } })}
                />
              </Field>
              {/* **위 값만으로는 요청을 못 받는다.** 컨트랙트가 멘토별 설정을 따로
                  들고 있고 기본값이 「꺼짐」이라, 올리지 않으면 예치가 되돌려진다 */}
              <MentorChainConfig
                price={s.mentor.price}
                dailyLimit={s.mentor.dailyLimit}
                active={s.mentor.active}
              />
            </Group>
          )}

          <Group title="알림">
            {(
              [
                ['mentoringRequest', '멘토링 요청'],
                ['mentoringAnswer', '답변 도착'],
                ['tierChange', '티어 변동'],
                ['weeklyDigest', '주간 요약'],
              ] as const
            ).map(([key, label]) => (
              <Toggle
                key={key}
                label={label}
                on={s.notify[key]}
                busy={busy}
                onChange={(v) => patch({ notify: { ...s.notify, [key]: v } })}
              />
            ))}
          </Group>

          <Group title="계정">
            <div className="space-y-2 px-3 py-2.5">
              {/* 나중에 분쟁이 된다. 버튼 옆에 반드시 적는다 */}
              <p className="text-sm text-ink-2">
                계정을 삭제해도 <span className="text-ink">작품과 경기 기록은 남습니다.</span> 작품
                하나가 지워지면 그 작품에게 이기고 진 수십 개 작품의 레이팅이 근거를 잃기
                때문입니다. 프로필과 개인정보만 지웁니다.
              </p>
              {/* 비밀번호 변경과 같다 — 탈퇴 API 가 아직 없다.
                  되돌릴 수 없는 일이라 더더욱 「눌렀는데 조용한」 상태로
                  두면 안 된다 */}
              <Button variant="ghost" size="sm" disabled>
                계정 삭제
              </Button>
              <p className="text-xs text-mute">삭제 기능은 아직 열리지 않았습니다</p>
            </div>
          </Group>
        </div>
      </div>
    </Shell>
  )
}

function Group({
  title,
  hint,
  children,
}: {
  title: string
  hint?: string
  children: React.ReactNode
}) {
  return (
    <section className="space-y-1.5">
      <h2 className="text-xs uppercase text-ink-2">{title}</h2>
      {hint && <p className="text-xs text-ink-2">{hint}</p>}
      <div className="divide-y divide-line overflow-hidden rounded-sm border border-line bg-surface">
        {children}
      </div>
    </section>
  )
}

function Field({
  label,
  hint,
  children,
}: {
  label: string
  hint?: string
  children: React.ReactNode
}) {
  return (
    <div className="flex items-center gap-3 px-3 py-2">
      <div className="min-w-0 flex-1">
        <p className="text-sm text-ink">{label}</p>
        {hint && <p className="text-xs text-mute">{hint}</p>}
      </div>
      <div className="shrink-0">{children}</div>
    </div>
  )
}

function Toggle({
  label,
  hint,
  on,
  busy,
  onChange,
}: {
  label: string
  hint?: string
  on: boolean
  busy: boolean
  onChange: (v: boolean) => void
}) {
  return (
    <Field label={label} hint={hint}>
      <button
        type="button"
        role="switch"
        aria-checked={on}
        aria-label={label}
        disabled={busy}
        onClick={() => onChange(!on)}
        className={`relative h-6 w-11 rounded-full transition disabled:opacity-50 ${
          on ? 'bg-accent' : 'bg-sunken'
        }`}
      >
        <span
          className={`absolute top-0.5 size-5 rounded-full bg-surface shadow-sm transition-all ${
            on ? 'left-[1.375rem]' : 'left-0.5'
          }`}
        />
      </button>
    </Field>
  )
}

function Num({
  value,
  unit,
  busy,
  onChange,
}: {
  value: number
  unit: string
  busy: boolean
  onChange: (n: number) => void
}) {
  return (
    <span className="flex items-center gap-1">
      <input
        type="number"
        min={0}
        defaultValue={value}
        disabled={busy}
        onBlur={(e) => {
          const n = Number(e.target.value)
          if (Number.isFinite(n) && n >= 0 && n !== value) onChange(n)
        }}
        className="w-20 rounded-sm border border-line-2 bg-bg px-2 py-1 text-right text-sm text-ink outline-none focus:border-ink-2"
      />
      <span className="text-xs text-mute">{unit}</span>
    </span>
  )
}

function Shell({ children }: { children: React.ReactNode }) {
  return <div className="mx-auto max-w-4xl space-y-5">{children}</div>
}

function Skeleton() {
  return (
    <div className="mx-auto max-w-4xl space-y-5">
      <div className="h-8 animate-pulse rounded-sm bg-sunken" />
      <div className="grid gap-8 lg:grid-cols-2">
        <div className="h-80 animate-pulse rounded-sm bg-sunken" />
        <div className="h-80 animate-pulse rounded-sm bg-sunken" />
      </div>
    </div>
  )
}
