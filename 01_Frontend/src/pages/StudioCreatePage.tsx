import { useNavigate } from 'react-router'
import { useState } from 'react'
import { Link } from 'react-router'
import { PATH } from '@/shared/config/routes'
import { useSession } from '@/features/account/model/session'
import { useStudioModels } from '@/features/studio/api/queries'
import { useCreations } from '@/features/studio/api/mutations'
import { useGenerate } from '@/features/studio/model/useGenerate'
import { StudioGate } from '@/features/studio/ui/StudioGate'
import { ModelSelect } from '@/features/studio/ui/ModelSelect'
import { AspectPicker } from '@/features/studio/ui/AspectPicker'
import { PromptBar } from '@/features/studio/ui/PromptBar'
import { Canvas } from '@/features/studio/ui/Canvas'
import { HistoryStrip } from '@/features/studio/ui/HistoryStrip'
import { CoachToggle } from '@/features/coach/ui/CoachToggle'
import { CoachPanel } from '@/features/coach/ui/CoachPanel'
import { WalletNotice } from '@/features/wallet/ui/WalletNotice'
import type { Aspect, Resolution } from '@/shared/api/schema'

/* SC-12 스튜디오 · 만들기.
 *
 * 외부 툴이 없는 사람도 작품을 만들 수 있게 한다.
 *
 * **여기는 만드는 곳뿐이다.** 원래는 「올리기」 탭을 하나 더 달고 있었는데,
 * 그러면 스튜디오가 무슨 화면인지가 흐려진다 — 밖에서 만든 파일을 올리러
 * 오는 사람도 「스튜디오」를 눌러야 했다. 올리는 일은 업로드 탭(`/upload`)이
 * 통째로 맡는다. 만든 것을 올리기로 하면 그쪽으로 넘어간다.
 *
 * **걸음 표시를 안 단다.** 여기는 거쳐 가는 화면이 아니라 **머무는 화면**이다.
 * 프롬프트를 고쳐가며 몇 번이고 다시 만드는 자리라 「3걸음 중 1」이 틀린 말이
 * 된다. 걸음은 업로드 탭에서 시작한다.
 *
 * **설정은 왼쪽, 결과와 프롬프트는 오른쪽.** 명세는 만들기(SC-12)와 생성
 * 결과(SC-13)를 다른 주소로 나눠놨는데 한 화면으로 합쳤다. SC-13 이 요구한
 * 「같은 프롬프트로 다시 / 프롬프트 고쳐서 다시」와 「오늘 만든 것」이
 * **폼이 옆에 남아 있어야** 자연스럽다. 페이지를 오가면 고쳐가며 반복하는
 * 리듬이 끊긴다. `/studio/result` 는 지난 생성 하나를 여는 딥링크로 남긴다.
 *
 * **한 번에 한 장이다.** 여러 장은 호출 비용이 그대로 배가 되고, 넷 중 하나를
 * 줍는 건 연습이 안 된다. 마음에 안 들면 프롬프트를 고쳐 다시 만드는 쪽이 는다.
 *
 * **프롬프트 가이드를 여기 두지 않는다.** 상위 작품 패턴 기반 힌트는 AI 멘토링의
 * 몫이다. 만드는 화면에 조언을 섞으면 화면이 무거워진다.
 */

const PROMPT_MAX = 800
const ASPECTS: Aspect[] = ['1:1', '4:5', '3:2', '16:9', '9:16']
const RESOLUTIONS: Resolution[] = [1024, 1536, 2048]

export default function StudioCreatePage() {
  const { me } = useSession()
  const navigate = useNavigate()
  const models = useStudioModels()
  const creations = useCreations()
  const gen = useGenerate()

  const [prompt, setPrompt] = useState('')
  /* 코칭 토글. **기본은 꺼짐**이고, 꺼진 동안은 평소 화면과 완전히 같다 —
     추가 호출도 없다 (`docs/ai-coaching.md` §2) */
  const [coachOn, setCoachOn] = useState(false)
  const [negative, setNegative] = useState('')
  const [advanced, setAdvanced] = useState(false)
  const [pickedAspect, setPickedAspect] = useState<Aspect>('1:1')
  const [pickedResolution, setPickedResolution] = useState<Resolution>(1024)
  const [pickedModelId, setPickedModelId] = useState<string | null>(null)

  const balance = me?.tokenBalance ?? 0
  const list = models.data

  /* **고른 값을 effect 로 고치지 않는다.**
   *
   * 모델마다 지원 비율·해상도가 다른데, 못 쓰는 조합을 setState 로 되돌리면
   * 한 번은 잘못된 상태로 그려진 뒤에 바뀐다. 렌더 중에 유도하면 그 순간이 없다. */
  const model = (pickedModelId ? list?.find((m) => m.id === pickedModelId) : list?.[0]) ?? null
  const aspect = model && !model.aspects.includes(pickedAspect) ? model.aspects[0]! : pickedAspect
  const resolution =
    model && !model.resolutions.includes(pickedResolution)
      ? model.resolutions[0]!
      : pickedResolution

  const price = model?.priceToken ?? 0
  const after = balance - price

  const busy = gen.phase !== 'idle' && gen.phase !== 'done' && gen.phase !== 'failed'
  const empty = prompt.trim().length === 0
  // 빈칸이 보이는데 「입력해주세요」를 띄우는 건 잔소리다. 버튼만 잠근다.
  // 이유를 말해야 하는 건 화면을 봐도 모르는 것 — 모델 미선택과 잔액 부족뿐이다
  const blocked = !model ? '모델을 고르세요' : after < 0 ? `토큰 ${price - balance} 개 부족` : null

  return (
    /* 문은 만들기 화면에만 둔다. 올리기와 분류 확인은 토큰이 안 나가서
       확인할 것이 없다 */
    <StudioGate>
      <div className="mx-auto max-w-7xl">
        <div className="grid gap-6 lg:grid-cols-[17rem_minmax(0,1fr)]">
          {/* ── 설정 레일 ─────────────────────────────── */}
          <aside className="space-y-6 lg:sticky lg:top-6 lg:self-start">
            <Field label="모델">
              {models.isPending ? (
                <div className="h-11 animate-pulse rounded-sm bg-sunken" />
              ) : (list?.length ?? 0) === 0 ? (
                /* 빈 select 를 두면 눌러도 아무것도 없는 죽은 드롭다운이 된다.
                 무엇이 잘못됐는지와 할 수 있는 일을 같이 준다 */
                <div className="rounded-sm border border-line-2 bg-surface px-3 py-2.5">
                  <p className="text-sm text-ink-2">모델 목록을 불러오지 못했습니다</p>
                  <button
                    type="button"
                    onClick={() => void models.refetch()}
                    disabled={models.isFetching}
                    className="mt-1 text-xs text-accent underline underline-offset-4 disabled:opacity-50"
                  >
                    {models.isFetching ? '불러오는 중' : '다시 불러오기'}
                  </button>
                </div>
              ) : (
                <ModelSelect
                  models={list ?? []}
                  value={model?.id ?? null}
                  balance={balance}
                  onChange={setPickedModelId}
                />
              )}
            </Field>

            <Field label="비율">
              <AspectPicker
                all={ASPECTS}
                value={aspect}
                supported={model?.aspects ?? ASPECTS}
                onChange={setPickedAspect}
              />
            </Field>

            <Field label="해상도">
              <div className="flex gap-1.5">
                {RESOLUTIONS.map((r) => {
                  const off = !!model && !model.resolutions.includes(r)
                  const on = r === resolution
                  return (
                    <button
                      key={r}
                      type="button"
                      onClick={() => !off && setPickedResolution(r)}
                      disabled={off}
                      aria-pressed={on}
                      className={[
                        'flex-1 rounded-sm border py-2 font-mono text-xs transition',
                        on
                          ? 'border-accent bg-accent-soft/40 text-ink'
                          : 'border-line-2 bg-surface text-ink-2',
                        off ? 'cursor-not-allowed opacity-40' : 'cursor-pointer hover:border-ink-2',
                      ].join(' ')}
                    >
                      {r}
                    </button>
                  )
                })}
              </div>
            </Field>

            {/* 자주 안 쓰는 것은 접어둔다. 처음 오는 사람에게 선택지를 다 펼치면
              무엇부터 만져야 할지 모른다 */}
            <section className="border-t border-line pt-4">
              <button
                type="button"
                onClick={() => setAdvanced((v) => !v)}
                aria-expanded={advanced}
                className="flex w-full items-center justify-between text-sm text-ink-2 transition hover:text-ink"
              >
                고급 설정
                <span aria-hidden="true" className="text-xs text-mute">
                  {advanced ? '▴' : '▾'}
                </span>
              </button>

              {advanced && (
                <div className="mt-4 space-y-4">
                  <Field label="빼고 싶은 것">
                    <input
                      value={negative}
                      onChange={(e) => setNegative(e.target.value)}
                      placeholder="흐릿함, 워터마크"
                      className="w-full rounded-sm border border-line-2 bg-surface px-3 py-2 text-sm text-ink outline-none transition placeholder:text-mute focus:border-ink-2"
                    />
                  </Field>
                </div>
              )}
            </section>

            <CostPanel balance={balance} price={price} after={after} />
          </aside>

          {/* ── 캔버스 ────────────────────────────────── */}
          <section className="flex min-h-[32rem] flex-col gap-4">
            {coachOn ? (
              <CoachPanel
                initial={prompt}
                onPrompt={setPrompt}
                onGenerate={() => {
                  if (!model) return
                  void gen.run({ modelId: model.id, prompt, negative, aspect, resolution })
                  setCoachOn(false)
                }}
              />
            ) : (
              <Canvas
                phase={gen.phase}
                label={gen.label}
                progress={gen.progress}
                etaSec={gen.etaSec}
                error={gen.error}
                result={gen.result}
                onRetry={gen.reset}
                onPublish={() => {
                  if (!gen.result) return
                  /* 올리기로 했으면 업로드 탭으로 **그림을 들려 보낸다.**
                   거기서 파일로 올린 것과 같은 길을 탄다 — 분류 확인, 출품 */
                  navigate(`${PATH.UPLOAD}?work=${gen.result.workId}`)
                }}
              />
            )}

            <CoachToggle on={coachOn} onChange={setCoachOn} />

            <PromptBar
              value={prompt}
              max={PROMPT_MAX}
              disabled={empty || busy}
              blockedReason={blocked}
              placeholder="비 온 뒤 골목, 네온 반사광, 35mm"
              onChange={setPrompt}
              onSubmit={() => {
                if (!model) return
                void gen.run({ modelId: model.id, prompt, negative, aspect, resolution })
              }}
            />

            {/* 지갑은 여기서 처음 필요해진다. 가입 때가 아니다 */}
            <WalletNotice wallet={gen.wallet} />

            <HistoryStrip items={creations.data ?? []} onReuse={setPrompt} />

            {/* 막혔을 때 나갈 길. 잔액이 모자라면 벌러 갈 수 있어야 한다 */}
            <div className="flex justify-center gap-5 text-sm">
              <Link to={PATH.PLAY} className="text-accent underline underline-offset-4">
                투표하러 가기
              </Link>
              <Link to={PATH.UPLOAD} className="text-ink-2 underline underline-offset-4">
                만든 파일 올리기
              </Link>
            </div>
          </section>
        </div>
      </div>
    </StudioGate>
  )
}

/** 잔액과 생성 후 잔액.
 *
 *  🟡 지금은 프론트가 뺀다. BE 가 홀드를 붙이면 서버가 계산한 값을 받는다 —
 *     다른 탭에서 동시에 쓰면 프론트 계산이 어긋난다. BE 협의 ★스튜디오 E-1 */
function CostPanel({ balance, price, after }: { balance: number; price: number; after: number }) {
  return (
    <dl className="space-y-1.5 rounded-sm bg-sunken px-4 py-3">
      <Row label="잔액" value={`${balance.toLocaleString()} T`} />
      <Row label="이번 생성" value={`− ${price} T`} />
      <div className="border-t border-line pt-1.5">
        <Row
          label="생성 후"
          value={`${after.toLocaleString()} T`}
          strong={after >= 0}
          bad={after < 0}
        />
      </div>
    </dl>
  )
}

function Row({
  label,
  value,
  strong,
  bad,
}: {
  label: string
  value: string
  strong?: boolean
  bad?: boolean
}) {
  return (
    <div className="flex items-baseline justify-between">
      <dt className="text-xs text-mute">{label}</dt>
      <dd
        className={[
          'font-mono tabular-nums',
          strong ? 'text-base text-ink' : 'text-sm text-ink-2',
          bad ? 'text-base text-accent' : '',
        ].join(' ')}
      >
        {value}
      </dd>
    </div>
  )
}

function Field({ label, children }: { label: string; children: React.ReactNode }) {
  return (
    <section>
      <h2 className="mb-2 text-xs uppercase text-ink-2">{label}</h2>
      {children}
    </section>
  )
}
