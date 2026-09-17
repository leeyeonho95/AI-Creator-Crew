// 경기 로그 CSV 파서.
//
// 검증 화면의 전제는 "우리 서버를 믿지 않아도 된다" 이다. 그래서 이 파서는
// 관대하지 않다 — 헤더가 다르거나 컬럼이 모자라면 조용히 넘기지 않고 던진다.
// 관대하게 읽으면 잘못된 파일로도 루트가 나오고, 그 루트가 안 맞는 이유를
// 찾는 데 시간이 다 간다.
"use strict";

/** 03_Chain/docs/백엔드_검증_요청.md §2 에서 고정한 순서. 바꾸면 검증이 깨진다. */
const COLUMNS = ["match_id", "work_a", "work_b", "choice", "voted_at"];

const UINT64_MAX = 18446744073709551615n;

function parseUint(raw, field, line) {
  if (!/^\d+$/.test(raw)) {
    throw new Error(`${line}행 ${field}: 10진 정수여야 한다 (받은 값 "${raw}")`);
  }
  const v = BigInt(raw);
  if (v > UINT64_MAX) throw new Error(`${line}행 ${field}: uint64 범위를 넘는다`);
  return Number(v) <= Number.MAX_SAFE_INTEGER ? Number(v) : v;
}

/**
 * CSV 텍스트 → 경기 배열.
 *
 * 정규화(work_a < work_b 재배치와 choice 뒤집기)는 **여기서 하지 않는다.**
 * merkle.js 의 normalizeMatch 한 곳에서만 한다 — 두 곳에서 하면 한쪽만 고쳤을 때
 * 어긋나고, 그 어긋남은 루트 불일치로만 드러나서 원인을 찾기 어렵다.
 * (백엔드_검증_요청.md §2 "이 변환을 어디서 할지 한 곳으로 정해 주세요")
 */
function parseMatchesCsv(text) {
  if (typeof text !== "string") throw new Error("CSV 는 문자열이어야 한다");

  // BOM 은 엑셀이 붙인다. 헤더 비교 전에 걷어낸다.
  const body = text.replace(/^﻿/, "");
  // CRLF 도 받아준다 — 윈도우에서 손으로 저장한 파일이 흔하다. 이건 의미를 바꾸지 않는다.
  const lines = body.split(/\r?\n/).filter((l) => l.trim() !== "");

  if (lines.length === 0) throw new Error("CSV 가 비어 있다");

  const header = lines[0].split(",").map((s) => s.trim());
  if (header.length !== COLUMNS.length || header.some((h, i) => h !== COLUMNS[i])) {
    throw new Error(`헤더가 다르다.\n  기대: ${COLUMNS.join(",")}\n  받음: ${header.join(",")}`);
  }

  const matches = [];
  for (let i = 1; i < lines.length; i++) {
    const cells = lines[i].split(",").map((s) => s.trim());
    const lineNo = i + 1;
    if (cells.length !== COLUMNS.length) {
      throw new Error(`${lineNo}행: 컬럼이 ${cells.length}개다 (${COLUMNS.length}개여야 한다)`);
    }
    const choice = parseUint(cells[3], "choice", lineNo);
    if (choice !== 0 && choice !== 1) {
      throw new Error(`${lineNo}행 choice: 0 또는 1 이어야 한다 (받은 값 ${choice})`);
    }
    matches.push({
      matchId: parseUint(cells[0], "match_id", lineNo),
      workA: parseUint(cells[1], "work_a", lineNo),
      workB: parseUint(cells[2], "work_b", lineNo),
      choice,
      votedAt: parseUint(cells[4], "voted_at", lineNo),
    });
  }

  return matches;
}

/** 시즌에 등장한 서로 다른 작품 수. 온체인 workCount 와 대조한다. */
function workCountOf(matches) {
  const ids = new Set();
  for (const m of matches) {
    ids.add(String(m.workA));
    ids.add(String(m.workB));
  }
  return ids.size;
}

module.exports = { parseMatchesCsv, workCountOf, COLUMNS };
