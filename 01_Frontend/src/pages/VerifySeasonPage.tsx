import { useCallback, useEffect, useState } from 'react'
import { useParams } from 'react-router'
import { useQuery } from '@tanstack/react-query'
import { Button } from '@/shared/ui/Button'
import { BackButton } from '@/shared/ui/BackButton'
import { requestText } from '@/shared/api/client'
import {
  RPC_URL,
  SEASON_REGISTRY,
  listSealedSeasons,
  readSeason,
  type SealedSeason,
} from '@/features/verify/api/chain'
import { logSourceOf, nameOfStyle, slugOfStyle } from '@/features/verify/model/seasons'
import { useRecompute } from '@/features/verify/model/useRecompute'
import { useStyles } from '@/features/gallery/api/queries'

/* SC-28 투명성 검증 — 한 시즌.
 *
 * 절차가 여섯 단계고 **각 단계가 무엇을 했는지 눈에 보여야 한다.** 「검증
 * 완료」 한 줄만 뜨면 그 초록색을 믿을 이유가 없다. 중간값을 전부 드러낸다.
 *
 * **재계산은 워커에서 돈다.** 한 시즌이 몇 초 걸려서 메인 스레드에서 하면
 * 화면이 멎고, 사용자는 브라우저가 죽은 줄 안다.
 *
 * **봉인 전 시즌도 열린다.** 체인이 빈 구조체(`sealedAt = 0`)를 돌려주는데,
 * 그것도 숨기지 않고 「아직 봉인되지 않았습니다」로 보여준다.
 */

/* `partial` — 로그는 맞는데 순위 해시는 못 맞추는 경우. 999001 이 그렇다.
   이 상태가 없으면 어긋난 시즌이 초록불로 뜬다 */
type Status = 'idle' | 'match' | 'mismatch' | 'partial' | 'unsealed'

export default function VerifySeasonPage() {
  const { styleSlug, seasonNo } = useParams()
  const styles = useStyles()
  const recompute = useRecompute()

  const [csv, setCsv] = useState<string | null>(null)
  const [downloading, setDownloading] = useState(false)
  const [downloadError, setDownloadError] = useState<string | null>(null)
  const [copied, setCopied] = useState(false)

  // 「복사됨」을 남겨두면 다음에 눌렀을 때 바뀐 게 없어 보인다
  useEffect(() => {
    if (!copied) return
    const t = setTimeout(() => setCopied(false), 2000)
    return () => clearTimeout(t)
  }, [copied])

  const no = Number(seasonNo ?? 1)

  /* **화풍을 `/styles` 에서 찾지 않는다.** 봉인된 시즌이 전부 styleId 255 라
     거기엔 없고, 게다가 `useStyles` 는 `isActive` 까지 거른다. 그래서
     `enabled` 가 영영 false 였고 **상세 화면이 한 건도 안 돌았다.**
     목록이 이미 styleId 를 들고 있으니 그걸 쓴다 — 255 든 1 이든 같은 길이다 */
  const seasons = useQuery({
    queryKey: ['verify', 'seasons'],
    queryFn: listSealedSeasons,
    staleTime: 10 * 60 * 1000,
    retry: false,
  })
  const season = seasons.data?.find(
    (x) => slugOfStyle(x.styleId) === styleSlug && x.seasonNo === no,
  )
  const style = styles.data?.find((s) => s.slug === styleSlug)

  /* 체인은 우리 API 가 아니라 RPC 로 직접 읽는다.
     react-query 를 쓰되 queryFn 안에서 viem 이 RPC 로 나간다 */
  const chain = useQuery({
    queryKey: ['chain', 'season', season?.styleId, no],
    queryFn: () => readSeason(season!.styleId, no),
    enabled: season !== undefined,
    retry: false,
  })

  const download = useCallback(async () => {
    setDownloading(true)
    setDownloadError(null)
    try {
      /* 데모는 저장소 CSV, 실제 시즌은 공개 경기 로그 API에서 받는다. 봉인값은
         별도로 공개 RPC에서 읽으므로 서버가 로그를 바꿔도 루트 불일치가 드러난다. */
      if (!season) throw new Error('봉인된 시즌을 찾지 못했습니다')
      const source = logSourceOf(season)
      if (!source) throw new Error('이 시즌은 경기 로그가 공개되지 않았습니다')

      if (source.kind === 'static') {
        const res = await fetch(source.url)
        if (!res.ok) throw new Error('로그를 받지 못했습니다')
        setCsv(await res.text())
      } else {
        setCsv(
          await requestText('/seasons/matches', {
            query: { style: source.style, month: source.month },
          }),
        )
      }
    } catch {
      setDownloadError('로그를 받지 못했습니다')
    } finally {
      setDownloading(false)
    }
  }, [season])

  // 로그가 들어오면 바로 다시 계산한다. 버튼을 두 번 누르게 할 이유가 없다
  useEffect(() => {
    if (csv) recompute.run(csv)
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [csv])

  const sealed = chain.data && chain.data.sealedAt > 0
  const mine = recompute.result?.matchRoot
  const theirs = chain.data?.datasetRoot

  /* 대조는 **둘**이다. 전에는 머클 루트 하나만 봤다.
   *
   *   경기 로그 머클루트  datasetRoot   — 로그가 봉인된 그 로그가 맞나
   *   최종 순위 해시      rankingHash   — 그 로그로 낸 순위가 봉인된 순위와 같나
   *
   * ⚠ **순위 해시를 안 보면 999001 이 초록불로 뜬다.** 그 시즌은 규칙이
   *   정해지기 전에 봉인돼 `rankingHash` 가 0x00…00 이라 영원히 안 맞는데,
   *   루트만 보면 「통과」가 된다 — 어긋난 것을 통과로 보여주는 셈이다.
   *
   * 그래서 상태가 하나 늘었다. 「로그는 맞는데 순위는 못 맞춤」이 그것이다. */
  const eq = (a: string | undefined, b: string | undefined) =>
    a !== undefined && b !== undefined && a.toLowerCase() === b.toLowerCase()

  const rootOk = eq(mine, theirs)
  const myRanking = recompute.result?.rankingHash
  const theirRanking = chain.data?.rankingHash
  /** 규칙이 정해지기 전에 봉인된 시즌. 대조 자체가 성립하지 않는다 */
  const rankingUnsealed = theirRanking !== undefined && /^0x0+$/.test(theirRanking)
  const rankingOk = eq(myRanking, theirRanking)

  const status: Status = !chain.data
    ? 'idle'
    : !sealed
      ? 'unsealed'
      : !mine || !myRanking
        ? 'idle'
        : !rootOk
          ? 'mismatch'
          : rankingUnsealed || !rankingOk
            ? 'partial'
            : 'match'

  return (
    <div className="mx-auto max-w-5xl space-y-4">
      <div className="flex items-center gap-3">
        <BackButton inline />
        <h1 className="font-display text-2xl text-ink">
          {nameOfStyle(season?.styleId ?? -1, style?.name)} · 시즌 {no}
        </h1>
      </div>

      <Verdict status={status} chain={chain.data} mine={mine} rankingUnsealed={rankingUnsealed} />

      <div className="grid gap-x-8 gap-y-4 lg:grid-cols-2">
        <div className="space-y-4">
          <Step n={1} title="경기 로그 내려받기">
            {csv ? (
              <Line label="받음" value={`${(csv.length / 1024).toFixed(0)} KB`} />
            ) : (
              <div className="space-y-2">
                <Button size="sm" onClick={() => void download()} disabled={downloading}>
                  {downloading ? '받는 중' : '로그 내려받기'}
                </Button>
                {downloadError && <p className="text-xs text-accent">{downloadError}</p>}
              </div>
            )}
          </Step>

          <Step n={2} title="브라우저에서 머클 루트 계산">
            {recompute.running ? (
              <Progress
                label={recompute.step === 'merkle' ? '루트를 만드는 중' : '다시 계산하는 중'}
                done={recompute.done}
                total={recompute.total}
              />
            ) : recompute.error ? (
              <p className="text-sm text-accent">{recompute.error}</p>
            ) : mine ? (
              <Hash label="내가 계산한 값" value={mine} />
            ) : (
              <p className="text-sm text-mute">로그를 받으면 시작합니다</p>
            )}
          </Step>

          <Step n={5} title="Elo 재계산">
            {recompute.result ? (
              <div className="space-y-1">
                <Line
                  label="반영한 경기"
                  value={`${recompute.result.matchCount.toLocaleString()}경기`}
                />
                <Line label="걸린 시간" value={`${(recompute.result.ms / 1000).toFixed(1)}초`} />
              </div>
            ) : (
              <p className="text-sm text-mute">아직</p>
            )}
          </Step>

          {recompute.result && (
            <Step n={6} title="재계산 순위 상위 10">
              <ol className="divide-y divide-line overflow-hidden rounded-sm border border-line bg-surface">
                {recompute.result.ranking.slice(0, 10).map((r, i) => (
                  <li key={r.workId} className="flex items-center gap-3 px-3 py-1.5">
                    <span className="w-5 shrink-0 text-right font-mono text-xs text-mute">
                      {i + 1}
                    </span>
                    <span className="flex-1 truncate text-sm text-ink">작품 {r.workId}</span>
                    <span className="shrink-0 font-mono text-xs tabular-nums text-ink-2">
                      {r.rating.toLocaleString()}
                    </span>
                    <span className="w-14 shrink-0 text-right font-mono text-xs text-mute">
                      {r.matches}경기
                    </span>
                  </li>
                ))}
              </ol>
            </Step>
          )}
        </div>

        <div className="space-y-4">
          <Step n={3} title="공개 RPC 로 체인 읽기">
            {chain.isPending ? (
              <div className="h-20 animate-pulse rounded-sm bg-sunken" />
            ) : chain.isError ? (
              <div className="space-y-2">
                <p className="text-sm text-accent">체인에 연결하지 못했습니다</p>
                <Button variant="ghost" size="sm" onClick={() => void chain.refetch()}>
                  다시 시도
                </Button>
              </div>
            ) : chain.data ? (
              <div className="space-y-1">
                <Line label="RPC" value={RPC_URL} mono />
                <Line label="컨트랙트" value={SEASON_REGISTRY} mono />
                {sealed ? (
                  <>
                    <Hash label="체인에 봉인된 값" value={chain.data.datasetRoot} />
                    <Line
                      label="봉인 시각"
                      value={new Date(chain.data.sealedAt * 1000).toLocaleString('ko-KR')}
                    />
                    <Line label="경기 수" value={chain.data.matchCount.toLocaleString()} />
                  </>
                ) : (
                  <p className="text-sm text-ink-2">
                    아직 봉인되지 않았습니다 · 시즌이 끝나면 값이 올라갑니다
                  </p>
                )}
              </div>
            ) : null}
          </Step>

          {/* 블록 탐색기가 없다. 원본 요청·응답을 그대로 내놓아 대신한다 */}
          {chain.data && (
            <Step n={0} title="RPC 원본">
              <details className="rounded-sm border border-line bg-surface">
                <summary className="cursor-pointer px-3 py-2 text-sm text-ink-2">
                  보낸 요청과 받은 응답 보기
                </summary>
                {/* **우리 화면 밖에서도 확인돼야 한다.** 탐색기가 없으니
                    그대로 복사해 돌릴 수 있는 curl 을 준다 */}
                <div className="flex flex-wrap items-center gap-2 border-t border-line px-3 py-2">
                  <span className="text-xs text-mute">
                    이 화면을 안 믿어도 됩니다. 그대로 돌려보세요
                  </span>
                  <Button
                    variant="ghost"
                    size="sm"
                    onClick={() => {
                      void navigator.clipboard
                        ?.writeText(chain.data!.raw.curl)
                        .then(() => setCopied(true))
                        .catch(() => {})
                    }}
                  >
                    {copied ? '복사됨' : 'curl 복사'}
                  </Button>
                </div>
                <pre className="max-h-64 overflow-auto border-t border-line px-3 py-2 font-mono text-xs leading-relaxed text-mute">
                  {chain.data.raw.curl}
                  {'\n\n'}
                  {chain.data.raw.request}
                  {'\n\n'}
                  {chain.data.raw.response}
                </pre>
              </details>
            </Step>
          )}
        </div>
      </div>
    </div>
  )
}

/** 4단계 대조 결과. 화면 맨 위에 둔다 — 사람들이 제일 먼저 보는 것이다 */
function Verdict({
  status,
  chain,
  mine,
  rankingUnsealed,
}: {
  status: Status
  chain: SealedSeason | undefined
  mine: string | undefined
  /** 순위 해시가 0x00…00 이라 대조 자체가 성립 안 하는 시즌인가 */
  rankingUnsealed?: boolean
}) {
  if (status === 'unsealed') {
    return (
      <Banner tone="mute">
        <strong className="text-ink">아직 봉인되지 않은 시즌입니다.</strong> 시즌이 끝나면 결과가
        체인에 올라가고, 그때부터 대조할 수 있습니다.
      </Banner>
    )
  }
  if (status === 'match') {
    return (
      <Banner tone="ok">
        <strong className="text-ink">일치합니다.</strong> 이 브라우저가 로그로 만든 경기 루트와 최종
        순위 해시가 둘 다 체인에 봉인된 값과 같습니다. 우리가 계산한 값을 받아 쓴 게 아닙니다.
      </Banner>
    )
  }
  /* **반쯤 맞는 것을 반쯤 맞다고 말한다.** 여기서 초록불을 켜면 화면이
     어긋난 것을 통과로 보여주게 된다 — 그러면 이 화면 전체를 믿을 이유가 없다 */
  if (status === 'partial') {
    return (
      <Banner tone="bad">
        <strong className="text-ink">경기 로그는 맞고, 최종 순위는 대조할 수 없습니다.</strong>{' '}
        {rankingUnsealed
          ? '순위 해시 규칙이 정해지기 전에 봉인된 시즌이라 체인에 0x00…00 이 들어 있습니다. 이 시즌만 영원히 순위 대조가 성립하지 않습니다.'
          : '로그로 만든 순위가 체인에 봉인된 순위와 다릅니다.'}
      </Banner>
    )
  }
  if (status === 'mismatch') {
    return (
      <Banner tone="bad">
        <strong className="text-ink">일치하지 않습니다.</strong> 로그와 체인 값이 다릅니다. 아래 두
        해시를 비교해보세요.
        <span className="mt-1 block font-mono text-xs">
          {mine}
          <br />
          {chain?.datasetRoot}
        </span>
      </Banner>
    )
  }
  return (
    <Banner tone="mute">로그를 내려받으면 이 브라우저가 직접 계산해 체인 값과 대조합니다.</Banner>
  )
}

function Banner({ tone, children }: { tone: 'ok' | 'bad' | 'mute'; children: React.ReactNode }) {
  const cls =
    tone === 'ok'
      ? 'border-ok bg-ok-bg text-ink-2'
      : tone === 'bad'
        ? 'border-accent bg-accent-soft/30 text-ink-2'
        : 'border-line-2 bg-surface text-ink-2'
  return <p className={`rounded-sm border px-4 py-3 text-sm ${cls}`}>{children}</p>
}

function Step({ n, title, children }: { n: number; title: string; children: React.ReactNode }) {
  return (
    <section className="space-y-1.5">
      <h2 className="text-xs uppercase text-ink-2">
        {n > 0 && `${n}. `}
        {title}
      </h2>
      {children}
    </section>
  )
}

function Line({ label, value, mono }: { label: string; value: string; mono?: boolean }) {
  return (
    <p className="flex gap-3 text-xs">
      <span className="w-24 shrink-0 text-mute">{label}</span>
      <span className={`min-w-0 truncate text-ink-2 ${mono ? 'font-mono' : ''}`} title={value}>
        {value}
      </span>
    </p>
  )
}

function Hash({ label, value }: { label: string; value: string }) {
  return (
    <div className="rounded-sm border border-line bg-surface px-3 py-2">
      <p className="text-xs text-mute">{label}</p>
      <p className="break-all font-mono text-xs text-ink">{value}</p>
    </div>
  )
}

function Progress({ label, done, total }: { label: string; done: number; total: number }) {
  const pct = total > 0 ? Math.round((done / total) * 100) : 0
  return (
    <div className="space-y-1">
      <p className="text-sm text-ink-2">{label}</p>
      <div className="h-1 overflow-hidden rounded-full bg-sunken">
        <div className="h-full bg-accent transition-all" style={{ width: `${pct}%` }} />
      </div>
      {total > 0 && (
        <p className="font-mono text-xs text-mute">
          {done.toLocaleString()} / {total.toLocaleString()}
        </p>
      )}
    </div>
  )
}
