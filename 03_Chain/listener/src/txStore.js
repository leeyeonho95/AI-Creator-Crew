// Node 자신의 트랜잭션 상태 저장소 (Jira -154).
//
// 메모리에만 둔다 — 의도적이다. Redis/Postgres를 새로 놓지 않고도 데모 규모에서 바로
// 쓸 수 있어야 한다. 재시작하면 비워지므로, `confirmWatcher.backfill()`이 최근 블록에서
// relayer가 보낸 트랜잭션을 다시 찾아 채운다 — 그 전까지는 재시작 직후 잠깐 빈 상태로
// 보일 수 있다. 외부에는 절대 노출하지 않는다(`/chain/read/tx` 폐쇄, Chain_API_명세_v2.md
// §1) — `/ops/tx/:txHash`로 내부에서만 조회한다.
"use strict";

function createTxStore() {
  const byHash = new Map();

  return {
    /**
     * 새 트랜잭션을 SUBMITTED 상태로 등록한다.
     * @param {string} txHash
     * @param {{kind?: string, meta?: object}} [info]
     *   kind: "season-seal" | "checkpoint-seal" | "reward-session-claim" |
     *         "reward-game" | "reward-accrued" | "work-register" | "unknown"
     *         (season-seal/checkpoint-seal만 CONFIRMED 시 Spring에 알린다 — confirmWatcher 참고)
     *   meta: 알림 페이로드에 그대로 실어 보낼 부가 정보(styleId, seasonNo 등)
     */
    record(txHash, info = {}) {
      byHash.set(txHash, {
        txHash,
        status: "SUBMITTED",
        confirmations: 0,
        blockNumber: null,
        revertReason: null,
        kind: info.kind ?? "unknown",
        meta: info.meta ?? {},
        submittedAt: Date.now(),
        updatedAt: Date.now(),
      });
    },

    get(txHash) {
      return byHash.get(txHash) ?? null;
    },

    has(txHash) {
      return byHash.has(txHash);
    },

    /** 기존 레코드에 필드를 덮어쓴다. 없는 txHash면 아무 것도 안 하고 null을 반환한다. */
    update(txHash, patch) {
      const cur = byHash.get(txHash);
      if (!cur) return null;
      const next = { ...cur, ...patch, updatedAt: Date.now() };
      byHash.set(txHash, next);
      return next;
    },

    list() {
      return Array.from(byHash.values());
    },

    /** confirmWatcher가 폴링해야 할 대상 — 아직 결론이 안 난 것만. */
    pending() {
      return this.list().filter((r) => r.status === "SUBMITTED" || r.status === "CONFIRMING");
    },

    size() {
      return byHash.size;
    },
  };
}

module.exports = { createTxStore };
