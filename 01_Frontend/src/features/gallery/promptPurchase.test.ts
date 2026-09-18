import { describe, expect, it } from 'vitest'
import { decodeFunctionData, parseUnits } from 'viem'
import {
  buildApproveTransaction,
  buildPurchaseTransaction,
  CREW_DECIMALS,
} from '@/shared/lib/wallet'

/* 프롬프트 열람권 구매 (-239).
 *
 * 트랜잭션을 **조립하는 부분**만 본다. 서명·확정은 지갑과 체인의 일이라
 * 여기서 흉내 내면 통과하는 테스트가 아무것도 증명하지 않는다.
 */

const TOKEN = '0x23bf5f21cCA3777722b297e1Af38dE9692a9A03e' as const
const UNLOCK = '0xf900e5BCA291637c31CC9D28C8AA93ff4de4fc61' as const
const ME = '0xe03bE19371afD140FAF246f8E4E16D898965cA73' as const

const APPROVE_ABI = [
  {
    type: 'function',
    name: 'approve',
    stateMutability: 'nonpayable',
    inputs: [
      { name: 'spender', type: 'address' },
      { name: 'amount', type: 'uint256' },
    ],
    outputs: [{ name: '', type: 'bool' }],
  },
] as const

const PURCHASE_ABI = [
  {
    type: 'function',
    name: 'purchase',
    stateMutability: 'nonpayable',
    inputs: [{ name: 'workId', type: 'uint256' }],
    outputs: [],
  },
] as const

describe('승인 트랜잭션', () => {
  it('토큰 컨트랙트로 간다 — PaidUnlock 이 아니다', () => {
    /* 여기를 틀리면 PaidUnlock 에 approve 를 부르는 셈이 된다.
       그런 함수가 없어서 revert 하지만, 왜 실패했는지 알기 어렵다 */
    const tx = buildApproveTransaction(TOKEN, ME, UNLOCK, '120')
    expect(tx.to).toBe(TOKEN)
    expect(tx.from).toBe(ME)
  })

  it('PaidUnlock 을 spender 로, 가격만큼만 승인한다', () => {
    const tx = buildApproveTransaction(TOKEN, ME, UNLOCK, '120')
    const decoded = decodeFunctionData({ abi: APPROVE_ABI, data: tx.data })

    expect(decoded.functionName).toBe('approve')
    expect(decoded.args[0]).toBe(UNLOCK)
    expect(decoded.args[1]).toBe(parseUnits('120', CREW_DECIMALS))
  })

  /* **무한 승인을 쓰지 않는다.** MaxUint256 이 흔한 관행이지만, PaidUnlock 이
     뚫리면 지갑 잔액 전부가 나간다. 누가 "편하게" 바꾸지 못하도록 고정한다 */
  it('무한 승인이 아니다', () => {
    const tx = buildApproveTransaction(TOKEN, ME, UNLOCK, '120')
    const decoded = decodeFunctionData({ abi: APPROVE_ABI, data: tx.data })
    const MAX_UINT256 = (1n << 256n) - 1n

    expect(decoded.args[1]).not.toBe(MAX_UINT256)
    expect(decoded.args[1]).toBe(parseUnits('120', CREW_DECIMALS))
  })

  /* 가격은 **문자열로 온다**(BE 합의 2026-09-18). `Number` 를 거치지 않으므로
     소수 자리가 안 깎인다 — 그 값이 그대로 승인 금액이 된다 */
  it('소수점 가격도 wei 로 정확히 바뀐다', () => {
    const tx = buildApproveTransaction(TOKEN, ME, UNLOCK, '12.5')
    const decoded = decodeFunctionData({ abi: APPROVE_ABI, data: tx.data })
    expect(decoded.args[1]).toBe(parseUnits('12.5', CREW_DECIMALS))
  })
})

describe('구매 트랜잭션', () => {
  it('PaidUnlock 으로 간다 — 토큰 컨트랙트가 아니다', () => {
    const tx = buildPurchaseTransaction(UNLOCK, ME, '42')
    expect(tx.to).toBe(UNLOCK)
    expect(tx.from).toBe(ME)
  })

  it('workId 를 uint256 으로 넘긴다', () => {
    const tx = buildPurchaseTransaction(UNLOCK, ME, '42')
    const decoded = decodeFunctionData({ abi: PURCHASE_ABI, data: tx.data })

    expect(decoded.functionName).toBe('purchase')
    expect(decoded.args[0]).toBe(42n)
  })

  it('큰 workId 도 정밀도를 안 잃는다', () => {
    /* workId 가 문자열로 오는 이유다. Number 로 받으면 2^53 이상에서
       서로 다른 작품이 같은 id 로 보인다 */
    const big = '9007199254740993' // 2^53 + 1
    const tx = buildPurchaseTransaction(UNLOCK, ME, big)
    const decoded = decodeFunctionData({ abi: PURCHASE_ABI, data: tx.data })
    expect(decoded.args[0]).toBe(BigInt(big))
  })

  /* 소각은 reason 을 싣지만 구매는 안 싣는다. 컨트랙트가 안 받는다 —
     받는 것보다 많이 넣으면 calldata 가 어긋나 revert 한다 */
  it('gasPrice 를 싣지 않는다 — 이 체인은 0 을 요구한다', () => {
    const tx = buildPurchaseTransaction(UNLOCK, ME, '42')
    expect(tx).not.toHaveProperty('gasPrice')
    expect(Object.keys(tx).sort()).toEqual(['data', 'from', 'to'])
  })
})
