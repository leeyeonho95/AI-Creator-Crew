import { useNavigate } from 'react-router'
import { useCallback, useEffect, useRef, useState } from 'react'
import { Link } from 'react-router'
import { PATH } from '@/shared/config/routes'
import { useMyTokens } from '@/features/wallet/api/balance'
import { useStudioModels } from '@/features/studio/api/queries'
import type { GenerateInput } from '@/features/studio/api/mutations'
import { useGenerate } from '@/features/studio/model/useGenerate'
import { StudioGate, useStudioLeave } from '@/features/studio/ui/StudioGate'
import { ModelSelect } from '@/features/studio/ui/ModelSelect'
import { AspectPicker } from '@/features/studio/ui/AspectPicker'
import { ChatStage } from '@/features/imagechat/ui/ChatStage'
import { useImageChat } from '@/features/imagechat/model/useImageChat'
import { CoachToggle } from '@/features/coach/ui/CoachToggle'
import { CoachPanel } from '@/features/coach/ui/CoachPanel'
import type { Shot } from '@/features/coach/model/useRevise'
import { toBase64 } from '@/features/coach/lib/toBase64'
import { WalletNotice } from '@/features/wallet/ui/WalletNotice'
import type { Aspect, Resolution } from '@/shared/api/schema'
import { NO_VALUE } from '@/shared/lib/glyph'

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

/** 개발 중 **UI 흐름만** 보려는 우회.
 *
 *  `.env.local` 에 `VITE_FAKE_GEN=1` 을 넣으면 지갑·토큰·폴링을 다 건너뛰고
 *  가짜 그림을 바로 돌려준다. 생성 서비스가 아직 없어서 AI 가이드의 **만든 뒤
 *  고쳐가기**를 화면에서 걸어볼 방법이 이것뿐이다.
 *
 *  `import.meta.env.DEV` 는 빌드 시 `false` 로 치환되므로 프로덕션 번들에는
 *  이 블록이 통째로 안 들어간다. */
const FAKE_GEN = import.meta.env.DEV && import.meta.env.VITE_FAKE_GEN === '1'

/** 05_ML 직통으로 **실제로 그리는** 로컬 경로 (`mocks/realGen.ts` 와 같은 스위치).
 *  체인도 지갑도 없으므로 잔액으로 막지 않는다 */
const REAL_GEN =
  import.meta.env.MODE !== 'test' && import.meta.env.DEV && Boolean(import.meta.env.VITE_REAL_GEN)

/** 번호가 찍힌 색 사각형. **서로 구분돼야** 「기준 고르기」·「이전/지금」이 보인다 */
function fakeShot(n: number) {
  const hue = (n * 67) % 360
  const svg =
    `<svg xmlns="http://www.w3.org/2000/svg" width="512" height="512">` +
    `<rect width="512" height="512" fill="hsl(${hue} 38% 80%)"/>` +
    `<text x="50%" y="56%" font-size="120" text-anchor="middle" ` +
    `font-family="sans-serif" fill="hsl(${hue} 45% 28%)">${n}</text></svg>`
  return { workId: `fake-${n}`, url: `data:image/svg+xml;utf8,${encodeURIComponent(svg)}` }
}

const ASPECTS: Aspect[] = ['1:1', '4:5', '3:2', '16:9', '9:16']
const RESOLUTIONS: Resolution[] = [1024, 1536, 2048]

export default function StudioCreatePage() {
  const navigate = useNavigate()
  const models = useStudioModels()
  /* 잔액은 세션(`/api/users/me`)이 아니라 `/api/tokens/balance` 에서 온다.
     세션 경로에 체인을 물리면 RPC 가 흔들릴 때 전원이 로그아웃된다 —
     `docs/API_연결_계획.md` §2.3 의 결정이다 */
  const tokens = useMyTokens()
  const balanceQuery = tokens.query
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

  /* 한 문장으로 여러 장을 **한 장씩** 만드는 기계. **AI 가이드가 쓴다** —
   * 「같은 문장으로 2장 더」와 「바꿔서 만들기」가 여기로 온다.
   *
   * 스튜디오 자체에는 재생성 버튼을 두지 않는다. 대화형으로 가면 「한 장 더」라고
   * 말하면 되는 일이라 버튼이 남을 이유가 없다 (STD-08 은 그 대화로 대신한다).
   *
   * ⚠️ **두 장을 한 번에 만들지 않는다.** 생성 API 에 장수가 없고, `useGenerate` 가
   *    한 번에 한 작업만 들고 있어서 두 번 부르면 뒤엣것이 앞엣것을 덮는다.
   *    그래서 **한 장씩 순서대로** 만든다.
   *
   * ⚠️ `await gen.run()` 으로 엮으면 안 된다. `run` 은 실패해도 던지지 않고
   *    `phase` 만 바꾸는데, 그 `phase` 는 **이 렌더에 묶인 낡은 값**이라 두 번째
   *    호출이 실패를 못 알아챈다. 그래서 남은 장수를 상태로 들고 효과가 꺼내 쓴다. */
  const [remaining, setRemaining] = useState(0)
  /** 그 그림을 만든 입력. **지금 입력줄이 아니다** — 사용자가 프롬프트를 고친 뒤
   *  눌러도 「같은 프롬프트로」여야 한다 */
  const [lastInput, setLastInput] = useState<GenerateInput | null>(null)

  /** 이번 배치로 나온 그림들. **가이드의 고쳐가기가 이걸 본다.**
   *
   *  ⚠️ 타입을 `{workId, url}` 로 따로 적어두면 **시드가 타입에서 사라진다** —
   *     런타임에는 실려 가는데 타입만 모르는 상태가 되어, 시드를 안 쓰는 코드를
   *     써도 컴파일러가 안 잡는다. 사전(`Shot`)을 그대로 쓴다 */
  const [shots, setShots] = useState<Shot[]>([])
  /** 이미 담은 결과. 배치를 새로 시작할 때 **직전 결과가 다시 담기는 걸** 막는다 */
  const collected = useRef<unknown>(null)
  /* 개발용 우회가 도는 동안. 진짜 생성의 `busy` 를 대신한다 */
  const [fakeBusy, setFakeBusy] = useState(false)
  const fakeSeq = useRef(0)

  /** **화면에 적는 잔액은 체인 값이다.** 네브바·내 프로필·토큰 내역과 같은 수여야
   *  사람이 대조할 수 있다. 전에는 여기만 홀드를 뺀 값을 「잔액」이라 적어서
   *  네브바와 다른 수가 나왔다. `null` 은 「모른다」다 — 0 과 구분해 그린다 */
  const balance = tokens.balance
  /** 지금 실제로 쓸 수 있는 몫. **막을지 말지는 이걸로 정한다** */
  const spendable = tokens.available
  const list = models.data

  /* **고른 값을 effect 로 고치지 않는다.**
   *
   * 모델마다 지원 비율·해상도가 다른데, 못 쓰는 조합을 setState 로 되돌리면
   * 한 번은 잘못된 상태로 그려진 뒤에 바뀐다. 렌더 중에 유도하면 그 순간이 없다. */
  /* **가이드를 켜면 고칠 수 있는 모델을 기본으로 잡는다.**
   *
   * 고쳐가기가 「바꾼 곳만 달라진다」를 보여주는 기능인데, 못 고치는 모델에서는
   * 시드만 물려주고 구도가 안 남는다 — 화풍만 바꿔도 통째로 달라졌다
   * (2026-09-26 실측). 기본이 그쪽이면 가이드가 제 값을 못 낸다.
   *
   * ⚠️ **고른 것은 안 건드린다.** `pickedModelId` 가 있으면 그게 이긴다.
   *    여기는 **아직 안 고른 사람의 기본값**만 바꾼다.
   *
   * ⚠️ 모델 이름이 아니라 `canEdit` 로 고른다. 서버가 알려주는 능력이라
   *    모델이 바뀌어도 화면을 안 고친다 */
  const editable = list?.find((m) => m.canEdit) ?? null
  const chosenModel = pickedModelId ? (list?.find((m) => m.id === pickedModelId) ?? null) : null
  /* **가이드를 켜면 고칠 수 있는 모델로 고정한다.** 고른 것보다 앞선다.
   *
   * 고쳐가기가 「바꾼 곳만 달라진다」를 보여주는 기능인데, 못 고치는 모델은 시드만
   * 물려주고 구도가 안 남는다 — 화풍만 바꿔도 통째로 달라졌다 (2026-09-26 실측).
   * 가이드를 켠 채 다른 모델이면 그 기능이 그냥 거짓말이 된다.
   *
   * ⚠️ **셀렉트도 같이 잠근다.** 고정만 하고 열어두면 골라도 되돌아가서
   *    고장으로 보인다. 잠그고 이유를 적는다.
   *
   * 고칠 수 있는 모델이 없으면(키가 없을 때) 예전처럼 고른 것·첫째로 간다 */
  const model = (coachOn ? (editable ?? chosenModel) : chosenModel) ?? list?.[0] ?? null
  const modelLocked =
    coachOn && editable ? 'AI 가이드를 켜면 고쳐가기가 되는 모델로 만듭니다' : null
  const aspect = model && !model.aspects.includes(pickedAspect) ? model.aspects[0]! : pickedAspect
  const resolution =
    model && !model.resolutions.includes(pickedResolution)
      ? model.resolutions[0]!
      : pickedResolution

  const price = model?.priceToken ?? 0
  const after = balance === null ? null : balance - price

  const busy = gen.phase !== 'idle' && gen.phase !== 'done' && gen.phase !== 'failed'
  /* 빈칸이 보이는데 「입력해주세요」를 띄우는 건 잔소리다. 버튼만 잠근다.
     이유를 말해야 하는 건 화면을 봐도 모르는 것이다.

     ⚠️ **확실히 모자랄 때만 막는다.** 잔액을 모르거나 못 읽었을 때는 막지 않는다 —
        서버가 그렇게 판정하기 때문이다. `StudioGenerateTransaction.requireAffordable` 은
        잔액을 모르면 -1 을 돌려주고 **통과시킨다**(체인 미연동·지갑 미연결이 여기 해당).
        화면만 막으면 서버는 허용하는데 버튼은 죽어 있는 상태가 된다 — 실제로 그렇게
        잠겼다. 잔액 경로가 아직 배포되지 않았거나 지갑이 계정에 안 붙었을 때가 그렇다.

        정말 모자라면 서버가 `INSUFFICIENT_TOKEN` 을 주고 `messageOf` 가
        「N 개 모자랍니다」로 옮긴다. **판정의 정본은 서버 하나다.** */
  /* ⚠️ **로컬 확인 경로에서는 잔액을 보지 않는다.** 거기엔 체인도 지갑도 없고
     `realGen` 이 홀드를 0 으로 준다. 그런데 목 잔액은 그대로 내려와서, 고쳐가기
     화면에 「토큰 3 개 부족」이 떴다 — 막을 이유가 없는데 막힌 것처럼 보인다 */
  const blocked = !model
    ? '모델을 고르세요'
    : !REAL_GEN && spendable !== null && spendable < price
      ? /* **왜 모자란지 나눠 말한다.** 잔액은 충분한데 홀드 때문에 막히는 경우가
           있는데, 그냥 「부족」이라고만 하면 위에 적힌 잔액과 부딪혀 보인다 */
        tokens.held > 0
        ? `생성 중 ${tokens.held} T 가 잡혀 있어 ${price - spendable} T 부족`
        : `토큰 ${price - spendable} 개 부족`
      : null

  /* 막지는 않지만 알려는 준다. 비용 패널에 「—」만 떠 있으면 왜 안 보이는지 모른다 */
  const balanceHint = balanceQuery.isError
    ? '잔액을 확인하지 못했습니다'
    : !balanceQuery.isPending && balance === null
      ? '지갑을 연결하면 잔액이 보입니다'
      : null

  /* 대화형 스튜디오. **캔버스 자리를 이것이 쓴다.**
   *
   * 레일에서 고른 값(모델·비율·해상도·빼고 싶은 것)을 그대로 넘긴다 —
   * 대화는 「무엇을 그릴지」만 정하고 「어떻게 그릴지」는 레일이 정한다.
   *
   * 모델을 못 골랐으면 `null` 을 준다. 그러면 보내기가 잠긴다 */
  const chat = useImageChat(gen, model ? { modelId: model.id, negative, aspect, resolution } : null)

  /* 남은 장수를 한 장씩 꺼낸다. **앞 장이 끝나야** 다음이 나간다.
     `run` 이 첫 await 전에 `phase` 를 바꾸므로 같은 렌더에서 두 번 나가지 않는다.
     `idle` 도 받는다 — 가이드가 첫 생성을 걸 때는 아직 만든 게 없다 */
  useEffect(() => {
    if (remaining <= 0 || !lastInput) return
    if (gen.phase !== 'done' && gen.phase !== 'idle') return
    setRemaining((n) => n - 1)
    void gen.run(lastInput)
  }, [remaining, gen, lastInput])

  /* 나온 그림을 배치에 담는다. **같은 결과를 두 번 담지 않는다** —
     배치를 새로 시작한 순간에는 아직 직전 결과가 `done` 으로 남아 있다.

     ⚠️ **가이드가 켜져 있을 때만 담는다.** `shots` 는 가이드의 「고쳐가기」가
        보는 목록인데, 대화형 스튜디오도 같은 `gen` 을 쓰기 때문에 이 조건이
        없으면 대화로 만든 그림이 거기 섞여 든다 */
  useEffect(() => {
    if (!coachOn) return
    const r = gen.result
    if (gen.phase !== 'done' || !r || collected.current === r) return
    collected.current = r
    /* **시드도 같이 담는다.** 지정해서 바꿀 때 이걸 물려줘야 「고친 곳만
       달라졌다」가 성립한다 (`useRevise` 의 `Shot.seed`) */
    setShots((prev) => [
      ...prev,
      {
        workId: r.workId,
        url: r.mediumUrl,
        /* **그 그림을 만든 문장.** 지금 입력줄이 아니라 `lastInput` 이다 —
           고쳐가는 동안 문장이 바뀌므로 그림마다 제 것을 들고 있어야 한다 */
        ...(lastInput?.prompt ? { prompt: lastInput.prompt } : {}),
        ...(typeof r.seed === 'number' ? { seed: r.seed } : {}),
      },
    ])
  }, [coachOn, gen.phase, gen.result, lastInput])

  /** 이 문장으로 `n` 장을 **한 장씩** 만든다. 가이드가 부른다 */
  const startBatch = useCallback(
    /** `seed` 를 주면 **그 시드로 고정해서** 뽑는다.
     *
     *  지정해서 바꿀 때(「이걸로 바꿔서 만들기」)가 그렇다 — 문장만 달라지고
     *  나머지는 그대로여야 「고친 곳만 달라졌다」를 눈으로 확인할 수 있다.
     *  반대로 「같은 문장으로 2장 더」는 **일부러 안 준다.** 시드를 흔드는 게
     *  그 기능의 목적이다 */
    (text: string, n: number, seed?: number, base?: Shot) => {
      if (FAKE_GEN) {
        /* **한 번에 n 장을 같이 준다.** 한 장씩 흘려보내면 가이드가 배치가 끝난
           줄 알고 다음 단계로 먼저 넘어간다 */
        setShots([])
        setFakeBusy(true)
        setTimeout(() => {
          setShots(Array.from({ length: n }, () => fakeShot((fakeSeq.current += 1))))
          setFakeBusy(false)
        }, 600)
        return
      }
      if (!model) return
      collected.current = gen.result
      /* ⚠️ **직전 실패를 먼저 지운다.**
         아래 실행 효과는 `done` 이나 `idle` 에서만 한 장을 꺼낸다. 직전 시도가
         `failed` 로 끝나 있으면 남은 장수를 올려도 효과가 그냥 돌아가고,
         실패 초기화 효과는 `phase` 가 안 바뀌어서 안 돈다 — **`remaining` 이
         1 로 굳은 채 「그리는 중」에서 영영 멈춘다.** 실제로 그렇게 걸렸다 */
      gen.reset()
      setShots([])
      const input: GenerateInput = {
        modelId: model.id,
        prompt: text,
        negative,
        aspect,
        resolution,
        ...(seed === undefined ? {} : { seed }),
        /* **기준 그림은 id 로 보낸다.** 서버가 저장 키로 바꿔 05_ML 이 MinIO 에서
           직접 꺼낸다. 그림 자체를 실으면 수 MB 가 Spring 과 큐를 지나간다.
           `canEdit` 인 모델에서만 온다 (`CoachPanel` 의 `onApply`) */
        ...(base ? { baseWorkId: base.workId } : {}),
      }

      /* **로컬 직통 경로만 그림을 실어 보낸다.**
         그 경로는 MSW 가 가로채 05_ML 로 바로 보내는데, 로컬에는 MinIO 가 없어
         `init_key` 로 꺼낼 데가 없다. 실서버로는 나가지 않는다 — MSW 가 먼저 잡는다.
         변환이 실패해도(빈 문자열) 그냥 새로 그린다. 여기서 막을 일이 아니다 */
      if (REAL_GEN && base?.url) {
        void toBase64(base.url).then((b64) => {
          setLastInput(b64 ? { ...input, initB64: b64 } : input)
          setRemaining(n)
        })
        return
      }

      setLastInput(input)
      setRemaining(n)
    },
    [model, negative, aspect, resolution, gen],
  )

  /* 한 장이라도 실패하면 **거기서 멈춘다.** 토큰이 떨어져 실패한 것일 수 있는데
     남은 장수를 계속 밀어 넣으면 같은 실패를 반복하고 잔액만 확인하러 간다 */
  useEffect(() => {
    if (gen.phase === 'failed') setRemaining(0)
  }, [gen.phase])

  const running = remaining > 0 || busy || fakeBusy

  return (
    /* 문은 만들기 화면에만 둔다. 올리기와 분류 확인은 토큰이 안 나가서
       확인할 것이 없다 */
    <StudioGate>
      <div className="mx-auto max-w-7xl">
        <LeaveStudio />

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
                  lockedReason={modelLocked}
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

            <CostPanel
              balance={balance}
              price={price}
              after={after}
              hint={balanceHint}
              failed={balanceQuery.isError}
              refetching={balanceQuery.isFetching}
              onRetry={() => void balanceQuery.refetch()}
            />
          </aside>

          {/* ── 캔버스 ────────────────────────────────── */}
          <section className="flex min-h-[32rem] flex-col gap-4">
            {coachOn ? (
              <CoachPanel
                initial={prompt}
                onPrompt={setPrompt}
                shots={shots}
                genBusy={running}
                genLabel={gen.label}
                genError={gen.error}
                /* 우회 중에는 모델·잔액이 필요 없다 */
                blockedReason={FAKE_GEN ? null : blocked}
                onGenerate={startBatch}
                /* **고칠 수 있는 모델이면 그림에서 고친다.** 서버가 카탈로그로
                   알려준다 — 화면이 모델 이름으로 짐작하지 않는다 */
                canEdit={Boolean(model?.canEdit)}
                /* **생성했다고 가이드를 끄지 않는다.** 만든 뒤 고쳐가는 게
                   가이드의 절반이라, 여기서 끄면 무엇을 지정했는지가 사라진다.
                   끄는 것은 「이 그림으로 작품 올리기」를 눌렀을 때뿐이다 */
                onFinish={() => setCoachOn(false)}
                /* 「처음부터」. **그림과 배치도 같이 비운다** — 가이드만 비우면
                   대화는 처음 화면인데 아래에 고쳐가기 카드가 남는다 */
                onReset={() => {
                  setShots([])
                  setRemaining(0)
                  collected.current = null
                  gen.reset()
                }}
                /* 「이 그림으로 할게요」를 누르면 올리는 자리로 데려간다.
                   대화 화면의 「작품으로 올리기」와 같은 곳이다 */
                onPublish={(workId) => navigate(`${PATH.UPLOAD_REVIEW}?work=${workId}`)}
              />
            ) : (
              /* **캔버스가 있던 자리다.** 마지막 한 장 대신 대화가 쌓인다 —
                 입력창도 이 상자 안에 들어 있어서 프롬프트 바가 따로 없다.
                 계약은 `docs/studio-chat-api.md` */
              <ChatStage
                chat={chat}
                /* 우회 중에는 모델·잔액이 필요 없다 */
                blockedReason={FAKE_GEN ? null : blocked}
                onPublish={(workId) => {
                  /* 올리기로 했으면 업로드 탭으로 **그림을 들려 보낸다.**
                     거기서 파일로 올린 것과 같은 길을 탄다 — 분류 확인, 출품.

                     **2단계로 바로 보낸다** (2026-09-23 피드백). 1단계는 「이 그림을
                     올릴 건가요」를 한 번 더 묻는 확인 화면인데, 스튜디오에서 올리기를
                     누른 사람에게는 이미 답한 질문이다. 제목·설명·프롬프트를 적는
                     칸이 2단계에 있으므로 거기가 실제로 할 일이 있는 자리다 */
                  navigate(`${PATH.UPLOAD_REVIEW}?work=${workId}`)
                }}
              />
            )}

            <CoachToggle on={coachOn} onChange={setCoachOn} />

            {/* **그림은 받았는데 장부가 안 맞는 경우.** 소각은 체인에 나갔는데 서버가
                확정을 못 붙였다. 예전에는 이걸 조용히 삼켜서, 「토큰이 안 빠져나갔다」를
                사용자가 한참 뒤에야 알았다 (2026-09-23). 결과는 그대로 두고 한 줄만 붙인다 */}
            {gen.settleWarning && (
              <p role="status" className="text-center text-sm text-alert">
                {gen.settleWarning}
              </p>
            )}

            {/* 지갑은 여기서 처음 필요해진다. 가입 때가 아니다 */}
            <WalletNotice wallet={gen.wallet} />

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
 *  잔액은 서버(`GET /api/tokens/balance`)가 **홀드를 빼고** 준다. 프론트가 빼지 않는다 —
 *  다른 탭에서 동시에 만들면 어긋난다.
 *
 *  **모를 때는 숫자를 지어내지 않는다.** 0 으로 그리면 「토큰이 없다」로 읽히는데,
 *  지갑을 연결하지 않았거나 체인 조회가 실패한 것과는 할 일이 다르다. */
function CostPanel({
  balance,
  price,
  after,
  hint,
  failed,
  refetching,
  onRetry,
}: {
  balance: number | null
  price: number
  after: number | null
  /** 「—」가 뜬 이유. 막지는 않는다 */
  hint: string | null
  failed: boolean
  refetching: boolean
  onRetry: () => void
}) {
  return (
    <dl className="space-y-1.5 rounded-sm bg-sunken px-4 py-3">
      <Row label="잔액" value={balance === null ? NO_VALUE : `${balance.toLocaleString()} T`} />
      <Row label="이번 생성" value={`− ${price} T`} />
      <div className="border-t border-line pt-1.5">
        <Row
          label="생성 후"
          value={after === null ? NO_VALUE : `${after.toLocaleString()} T`}
          strong={after !== null && after >= 0}
          bad={after !== null && after < 0}
        />
      </div>

      {/* 실패를 조용히 「—」로 두면 지갑 미연결과 구분되지 않는다. 이유와 할 일을 같이 준다.
          **만들기를 막지는 않는다** — 서버가 잔액을 모를 때는 통과시키므로 여기서
          잠그면 서버보다 엄격해진다 */}
      {hint && (
        <div className="border-t border-line pt-1.5">
          <p className={failed ? 'text-xs text-accent' : 'text-xs text-ink-2'}>{hint}</p>
          {failed && (
            <button
              type="button"
              onClick={onRetry}
              disabled={refetching}
              className="mt-1 text-xs text-accent underline underline-offset-4 disabled:opacity-50"
            >
              {refetching ? '확인하는 중' : '다시 확인'}
            </button>
          )}
        </div>
      )}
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

/* 작업실에서 나간다 — 이젤 화면으로 돌아간다.
 *
 * **다른 데로 보내지 않는다.** 스튜디오를 떠나고 싶은 사람은 네브바를 쓴다.
 * 이 버튼은 「들어오기 전으로」다.
 *
 * 왼쪽 위에 둔 것은 읽는 순서 때문이다. 오른쪽에 두면 「만들기」 같은
 * 진행 버튼들과 같은 쪽에 서서 무엇이 앞으로 가는 것인지 흐려진다. */
function LeaveStudio() {
  const leave = useStudioLeave()

  return (
    <button
      type="button"
      onClick={leave}
      className="mb-4 -ml-1 inline-flex items-center gap-1.5 rounded-sm px-1 py-1 text-sm text-ink-2 transition-colors hover:text-ink"
    >
      <svg width="14" height="14" viewBox="0 0 14 14" aria-hidden="true" fill="none">
        <path
          d="M8.5 3.5 5 7l3.5 3.5"
          stroke="currentColor"
          strokeWidth="1.5"
          strokeLinecap="round"
          strokeLinejoin="round"
        />
      </svg>
      나가기
    </button>
  )
}
