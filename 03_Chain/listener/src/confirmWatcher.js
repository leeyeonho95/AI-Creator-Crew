// SUBMITTED로 등록된 tx를 주기적으로 폴링해 CONFIRMED/VOIDED로 갱신한다
// (Jira -154, Chain_API_명세_v2.md §4/§7).
//
// `/chain/read/tx`가 폐쇄된 뒤에도(2026-09-11) 이 상태 추적 자체는 여전히 필요하다 —
// Node가 자기 트랜잭션의 재시도 여부를 판단하려면 상태를 알아야 한다. 다만 그 상태를
// 외부 읽기 API로 노출하지는 않는다(§1) — `/ops/tx/:txHash`로 내부에서만 들여다본다.
//
// season/checkpoint 봉인이 실제로 CONFIRMED가 되면 §4의 "예외"(운영 알림)에 따라
// Spring에 `POST /internal/chain/confirmed`를 1회성으로 호출한다. reward/work 계열은
// Spring이 이미 자기 트리거로 호출해 202를 받아갔으므로 별도 알림이 필요 없다 — 그
// 결과(성공/voided)는 Spring/프론트가 각자 공개 RPC로 직접 확인한다(§1/§4).
"use strict";

// season/checkpoint 봉인만 "사람이 알아야 할" 운영 알림 대상이다. backfill로 복구된
// 트랜잭션은 kind가 "unknown"이라 여기 안 걸린다 — 뭔지 모르는 걸 season/checkpoint로
// 잘못 알리는 것보다 조용히 있는 편이 안전하다.
const NOTIFY_KINDS = new Set(["season-seal", "checkpoint-seal"]);

async function notifySpringConfirmed(config, record) {
  if (!NOTIFY_KINDS.has(record.kind)) return;

  const url = `${config.backend.baseUrl}/internal/chain/confirmed`;
  const body = {
    txHash: record.txHash,
    kind: record.kind,
    blockNumber: record.blockNumber,
    ...(record.meta || {}),
  };

  try {
    const res = await fetch(url, {
      method: "POST",
      headers: {
        "content-type": "application/json",
        "X-Internal-Api-Key": config.backend.internalKey,
      },
      body: JSON.stringify(body),
    });
    if (!res.ok) {
      console.error(`[chain-confirmed 알림 실패] ${record.txHash} → HTTP ${res.status}`);
    }
  } catch (e) {
    // 알림이 실패해도 tx 자체는 이미 확정됐다 — 되돌리지 않는다. 자동 재시도도 안 한다
    // (§4: "1회성으로 호출하는 콜백" — 실패하면 사람이 알아채고 수동으로 확인해야 한다).
    console.error(`[chain-confirmed 알림 실패] ${record.txHash}`, e.message);
  }
}

// §7: "eth_call 리플레이로 revert reason 추출". 브로드캐스트 전에 이미 dry-run했지만
// (ops.js의 dryRunThenSend), 그 이후 상태가 바뀌어 mined 시점에 revert된 것이므로
// 여기서 다시 재현해야 한다. 실패한 블록 바로 이전 상태에서 같은 호출을 반복한다 —
// 완벽하지 않다(같은 블록 안 앞선 트랜잭션들 효과까지는 못 되돌린다) 최선일 뿐이다.
// 재현에 실패해도(오래돼 상태가 사라졌거나 등) 무시한다 — 사유 없이 VOIDED로만 남는다.
async function decodeVoidReason(chain, record, receipt) {
  try {
    const tx = await chain.provider.getTransaction(record.txHash);
    if (!tx) return null;
    await chain.provider.call({
      to: tx.to,
      from: tx.from,
      data: tx.data,
      value: tx.value,
      blockTag: Math.max(0, receipt.blockNumber - 1),
    });
    return null; // 재현했는데 성공하면 원인을 알 수 없다 — 드문 경우
  } catch (e) {
    const data = e.data ?? e.info?.error?.data ?? null;
    return chain.decodeRevertData(data);
  }
}

function createConfirmWatcher(chain, store, config) {
  let timer = null;

  async function pollOne(record) {
    const receipt = await chain.provider.getTransactionReceipt(record.txHash);
    if (!receipt) return; // 아직 mempool, 영수증 없음 — SUBMITTED 유지

    if (receipt.status === 0) {
      const revertReason = await decodeVoidReason(chain, record, receipt);
      store.update(record.txHash, {
        status: "VOIDED",
        blockNumber: receipt.blockNumber,
        revertReason,
      });
      return;
    }

    const latest = await chain.provider.getBlockNumber();
    const confirmations = latest - receipt.blockNumber + 1;
    const nowConfirmed = confirmations >= config.chain.confirmations;
    const wasAlreadyConfirmed = record.status === "CONFIRMED";

    store.update(record.txHash, {
      status: nowConfirmed ? "CONFIRMED" : "CONFIRMING",
      blockNumber: receipt.blockNumber,
      confirmations,
    });

    // "처음 CONFIRMED가 된 순간"에만 알린다 — 매 tick마다 컨펌 수가 계속 올라가도
    // 재알림하지 않는다(§4 "1회성").
    if (nowConfirmed && !wasAlreadyConfirmed) {
      await notifySpringConfirmed(config, store.get(record.txHash));
    }
  }

  async function tick() {
    for (const record of store.pending()) {
      try {
        await pollOne(record);
      } catch (e) {
        // RPC 일시 장애 등 — 다음 tick에서 재시도한다. 여기서 던지면 워커 전체가 죽는다.
        console.error(`[confirmWatcher] ${record.txHash} 폴링 실패`, e.message);
      }
    }
  }

  // 재시작 직후 복구용. 메모리 저장소가 비어 있으므로 최근 블록에서 relayer가 보낸
  // 트랜잭션을 다시 찾아 채운다. 어떤 엔드포인트가 보낸 건지는 이 시점엔 알 수 없어
  // kind: "unknown"으로 남긴다 — Spring 알림 대상에서 자동으로 빠진다.
  async function backfill() {
    const lookback = config.chain.backfillBlocks;
    const latest = await chain.provider.getBlockNumber();
    const from = Math.max(0, latest - lookback);
    let recovered = 0;

    for (let n = latest; n >= from; n--) {
      const block = await chain.provider.getBlock(n, true);
      if (!block) continue;
      for (const tx of block.prefetchedTransactions ?? []) {
        if (!tx.from || tx.from.toLowerCase() !== chain.relayerAddress.toLowerCase()) continue;
        if (store.has(tx.hash)) continue;
        store.record(tx.hash, { kind: "unknown" });
        recovered++;
      }
    }

    if (recovered > 0) {
      console.log(`[confirmWatcher] 백필로 미확인 트랜잭션 ${recovered}건 복구`);
      await tick();
    }
    return recovered;
  }

  return {
    start() {
      if (timer) return;
      timer = setInterval(() => {
        tick().catch((e) => console.error("[confirmWatcher] tick 실패", e.message));
      }, config.chain.pollIntervalMs);
      if (timer.unref) timer.unref(); // 이 타이머 때문에 프로세스가 안 죽는 일은 없게 한다
    },
    stop() {
      if (timer) clearInterval(timer);
      timer = null;
    },
    tick,
    backfill,
  };
}

module.exports = { createConfirmWatcher, notifySpringConfirmed, decodeVoidReason };
