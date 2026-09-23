import {
  createPublicClient,
  encodeFunctionData,
  encodePacked,
  http,
  keccak256,
  type Hex,
} from 'viem'

/* 체인을 직접 읽는다.
 *
 * **우리 API 를 거치면 검증이 아니다.** 서버가 「루트는 이겁니다」라고 답하는
 * 걸 받아서 대조하면 서버를 믿는다는 전제가 다시 들어오고, 이 화면의 논지가
 * 통째로 무너진다. 그래서 공개 RPC 로 직접 조회한다. 명세 SC-28
 *
 * 싸피 체인으로 이전됐다 (2026-09-11). RPC 가 인증·키를 요구하지 않고
 * CORS 도 열려 있어서 브라우저에서 바로 붙는다.
 *
 * **받은 ABI 파일(`docs/design/chain/ISeasonRegistry.abi.json`)이 배포된
 * 컨트랙트와 다르다.** 세 함수가 전부 어긋난다 —
 *
 *     받은 ABI                      배포된 소스
 *     getSeason(bytes32)            getSeason(uint8,uint32)
 *     isSealed(bytes32)             isSealed(uint8,uint32)
 *     seasonKeyOf(uint16,uint32)    seasonKeyOf(uint8,uint32)
 *
 * 구조체도 필드가 하나 적고 `voterAuditRoot` 위치가 다르다. 그대로 쓰면
 * 없는 셀렉터를 불러 revert 한다. 그래서 **배포된 소스
 * (`03_Chain/contracts/contracts/SeasonRegistry.sol`) 기준으로 직접 적었다.**
 * 체인 파트에 ABI 재발행을 요청했고, 새 파일이 오면 이 상수를 지우고 그걸 쓴다.
 */

export const RPC_URL = 'https://rpc.ssafy-blockchain.com'
export const CHAIN_ID = 31221

/** feat/BE/Chain_Migration 의 deployments/ssafy.json */
export const SEASON_REGISTRY = '0x2364449C3B15644e1196e63e6D563999fD077104' as const

/* 컨트랙트가 배포된 블록. `getLogs` 의 `fromBlock` 으로 쓴다.
 *
 * ⛔ **0 을 쓰면 안 된다.** 싸피 체인이 1,100만 블록이라 35초가 걸려 브라우저에서
 *   못 쓴다. 배포 블록부터면 0.4초다 (2026-09-17 체인 파트 실측).
 * ⛔ **추측해서 크게 잡아도 안 된다.** 너무 크면 에러 없이 앞쪽 시즌이 빠진다.
 *
 * 정본은 `03_Chain/contracts/deployments/ssafy.json` 의 `deployBlocks` 다.
 * 프론트에서 그 파일을 import 할 수 없어(최상위 폴더가 다르다) 여기 옮겨 적는다 —
 * **재배포하면 같이 고쳐야 한다.** */
export const SEASON_REGISTRY_BLOCK = 11235380n

const client = createPublicClient({ transport: http(RPC_URL) })

/** 배포된 SeasonRegistry.sol 기준. 이 화면이 쓰는 것만 적는다 */
const ABI = [
  {
    type: 'function',
    name: 'getSeason',
    stateMutability: 'view',
    inputs: [
      { name: 'styleId', type: 'uint8' },
      { name: 'seasonNo', type: 'uint32' },
    ],
    outputs: [
      {
        type: 'tuple',
        components: [
          { name: 'styleId', type: 'uint8' },
          { name: 'seasonNo', type: 'uint32' },
          { name: 'startsAt', type: 'uint40' },
          { name: 'endsAt', type: 'uint40' },
          { name: 'matchCount', type: 'uint32' },
          { name: 'workCount', type: 'uint32' },
          { name: 'datasetRoot', type: 'bytes32' },
          { name: 'eloParamsHash', type: 'bytes32' },
          { name: 'rankingHash', type: 'bytes32' },
          { name: 'voterAuditRoot', type: 'bytes32' },
          { name: 'sealedAt', type: 'uint40' },
        ],
      },
    ],
  },
] as const

/** 체인이 준 시즌 구조체. ABI 의 `struct ISeasonRegistry.Season` 그대로 */
interface RawSeason {
  styleId: number
  seasonNo: number
  startsAt: bigint
  endsAt: bigint
  voterAuditRoot: Hex
  matchCount: number
  workCount: number
  /** 경기 로그의 머클 루트. 우리가 브라우저에서 다시 만들어 대조할 값 */
  datasetRoot: Hex
  eloParamsHash: Hex
  rankingHash: Hex
  sealedAt: bigint
}

export interface SealedSeason {
  key: Hex
  startsAt: number
  endsAt: number
  datasetRoot: Hex
  eloParamsHash: Hex
  rankingHash: Hex
  matchCount: number
  workCount: number
  sealedAt: number
  /** 화면에 그대로 보여줄 요청·응답과, 밖에서 돌려볼 curl. 탐색기 대신이다 */
  raw: { request: string; response: string; curl: string }
}

/** 시즌 키. `keccak256(abi.encodePacked("SEASON", uint8 styleId, uint32 seasonNo))`
 *
 *  **컨트랙트의 `seasonKeyOf` 를 부르지 않는다.** 받은 ABI 파일에는 그 함수가
 *  `seasonKeyOf(uint16,uint32)` 로 적혀 있는데, 배포된 소스는 `uint8` 이다.
 *  ABI 대로 부르면 없는 셀렉터라 revert 한다. 체인 파트에 알렸다.
 *
 *  `getSeason(bytes32)` 는 셀렉터가 구조체와 무관해서 ABI 파일 그대로 써도 된다. */
export function seasonKey(styleId: number, seasonNo: number): Hex {
  return keccak256(encodePacked(['string', 'uint8', 'uint32'], ['SEASON', styleId, seasonNo]))
}

/** 봉인된 값을 읽는다.
 *
 *  **아직 봉인 안 된 시즌은 `sealedAt === 0` 인 빈 구조체가 온다.** 오류가
 *  아니다 — 화면은 「봉인 대기 중」으로 그린다. 블록체인 파트 안내 (2026-09-09) */
export async function readSeason(styleId: number, seasonNo: number): Promise<SealedSeason> {
  const key = seasonKey(styleId, seasonNo)

  /* **우리 화면 밖에서도 확인할 수 있어야 한다.** 탐색기가 없으니 그대로
     복사해 돌릴 수 있는 curl 을 같이 준다. 체인 파트 권고. */
  const data = encodeFunctionData({
    abi: ABI,
    functionName: 'getSeason',
    args: [styleId, seasonNo],
  })
  const body = {
    jsonrpc: '2.0',
    method: 'eth_call',
    params: [{ to: SEASON_REGISTRY, data }, 'latest'],
    id: 1,
  }
  const request = JSON.stringify(body, null, 2)
  const curl =
    `curl -s -X POST ${RPC_URL} \
` +
    `  -H 'Content-Type: application/json' \
` +
    `  -d '${JSON.stringify(body)}'`

  const r = (await client.readContract({
    address: SEASON_REGISTRY,
    abi: ABI,
    functionName: 'getSeason',
    args: [styleId, seasonNo],
  })) as unknown as RawSeason

  return {
    key,
    startsAt: Number(r.startsAt),
    endsAt: Number(r.endsAt),
    datasetRoot: r.datasetRoot,
    eloParamsHash: r.eloParamsHash,
    rankingHash: r.rankingHash,
    matchCount: Number(r.matchCount),
    workCount: Number(r.workCount),
    sealedAt: Number(r.sealedAt),
    raw: {
      request,
      // BigInt 가 섞여 있어 그냥 stringify 하면 던진다
      response: JSON.stringify(r, (_, v) => (typeof v === 'bigint' ? v.toString() : v), 2),
      curl,
    },
  }
}

/* ── 봉인된 시즌 목록 ────────────────────────────────────────
 *
 * **서버에 물어보지 않는다.** `/api/verify/seasons` 를 만들면 우리 서버가 준
 * 목록을 우리 서버가 준 값과 대조하는 꼴이라 아무것도 증명하지 못한다.
 * 체인 로그를 직접 긁는다 (체인 파트 요청, 2026-09-21).
 *
 * ⚠ **이벤트만으로는 모자란다.** `SeasonSealed` 에 `matchCount` 가 없어서
 *   시즌마다 `getSeason` 을 한 번 더 부른다. 봉인된 시즌이 다섯이라 부담 없다.
 */
const SEALED_EVENT = {
  type: 'event',
  name: 'SeasonSealed',
  inputs: [
    { name: 'seasonKey', type: 'bytes32', indexed: true },
    { name: 'styleId', type: 'uint8', indexed: true },
    { name: 'seasonNo', type: 'uint32', indexed: false },
    { name: 'datasetRoot', type: 'bytes32', indexed: false },
    { name: 'eloParamsHash', type: 'bytes32', indexed: false },
    { name: 'rankingHash', type: 'bytes32', indexed: false },
    { name: 'sealedAt', type: 'uint40', indexed: false },
  ],
} as const

/** 규칙이 정해지기 전에 봉인된 시즌은 `rankingHash` 가 이 값이다 */
export const ZERO_HASH = `0x${'0'.repeat(64)}` as Hex

export interface SealedSeasonRow {
  styleId: number
  seasonNo: number
  startsAt: number
  endsAt: number
  datasetRoot: Hex
  rankingHash: Hex
  sealedAt: number
  matchCount: number
  workCount: number
  txHash: Hex
}

/** 체인에 봉인된 시즌 전부. 최근 봉인이 앞에 온다 */
export async function listSealedSeasons(): Promise<SealedSeasonRow[]> {
  const logs = await client.getLogs({
    address: SEASON_REGISTRY,
    event: SEALED_EVENT,
    fromBlock: SEASON_REGISTRY_BLOCK,
    toBlock: 'latest',
  })

  const rows = await Promise.all(
    logs.map(async (log) => {
      /* viem 이 ABI 에서 타입을 뽑아준다. 다만 전부 optional 이라 확인하고 쓴다 —
         uint40 은 number 로, bytes32 는 Hex 로 디코드된다 */
      const a = log.args
      const styleId = Number(a.styleId ?? 0)
      const seasonNo = Number(a.seasonNo ?? 0)
      const full = await readSeason(styleId, seasonNo)
      return {
        styleId,
        seasonNo,
        startsAt: full.startsAt,
        endsAt: full.endsAt,
        datasetRoot: a.datasetRoot ?? ZERO_HASH,
        rankingHash: a.rankingHash ?? ZERO_HASH,
        sealedAt: Number(a.sealedAt ?? 0),
        matchCount: full.matchCount,
        workCount: full.workCount,
        txHash: log.transactionHash as Hex,
      }
    }),
  )

  return rows.sort((x, y) => y.sealedAt - x.sealedAt)
}
