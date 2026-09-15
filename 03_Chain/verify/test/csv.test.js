"use strict";

const test = require("node:test");
const assert = require("node:assert/strict");

const { parseMatchesCsv, workCountOf, COLUMNS } = require("../lib/csv");

const HEAD = COLUMNS.join(",");

test("정상 CSV 를 읽는다", () => {
  const m = parseMatchesCsv(`${HEAD}\n1,10,20,0,1788800000\n2,30,40,1,1788800100\n`);
  assert.equal(m.length, 2);
  assert.deepEqual(m[0], { matchId: 1, workA: 10, workB: 20, choice: 0, votedAt: 1788800000 });
  assert.equal(m[1].choice, 1);
});

test("BOM 과 CRLF 를 받아준다 — 엑셀·윈도우에서 저장한 파일", () => {
  const m = parseMatchesCsv(`﻿${HEAD}\r\n1,10,20,0,1788800000\r\n`);
  assert.equal(m.length, 1);
  assert.equal(m[0].workA, 10);
});

test("빈 줄은 건너뛴다", () => {
  const m = parseMatchesCsv(`${HEAD}\n\n1,10,20,0,1\n\n2,11,21,1,2\n\n`);
  assert.equal(m.length, 2);
});

test("헤더가 다르면 던진다 — 조용히 넘기면 엉뚱한 루트가 나온다", () => {
  assert.throws(() => parseMatchesCsv("a,b,c,d,e\n1,2,3,0,4\n"), /헤더가 다르다/);
  // 순서만 바뀐 것도 막는다. work_a 와 work_b 가 뒤바뀌면 승패가 반대가 된다.
  assert.throws(
    () => parseMatchesCsv("match_id,work_b,work_a,choice,voted_at\n1,2,3,0,4\n"),
    /헤더가 다르다/
  );
});

test("컬럼 수가 모자라거나 남으면 던진다", () => {
  assert.throws(() => parseMatchesCsv(`${HEAD}\n1,10,20,0\n`), /2행: 컬럼이 4개/);
  assert.throws(() => parseMatchesCsv(`${HEAD}\n1,10,20,0,5,9\n`), /2행: 컬럼이 6개/);
});

test("choice 는 0 또는 1 만 허용한다", () => {
  assert.throws(() => parseMatchesCsv(`${HEAD}\n1,10,20,2,5\n`), /choice: 0 또는 1/);
});

test("정수가 아닌 값은 던진다 — 빈 칸·음수·소수·문자", () => {
  for (const bad of ["", "-1", "1.5", "abc", "0x10", " "]) {
    assert.throws(
      () => parseMatchesCsv(`${HEAD}\n${bad},10,20,0,5\n`),
      /10진 정수여야 한다/,
      `match_id="${bad}" 는 막혀야 한다`
    );
  }
});

test("헤더만 있으면 빈 배열", () => {
  assert.deepEqual(parseMatchesCsv(`${HEAD}\n`), []);
});

test("완전히 비면 던진다", () => {
  assert.throws(() => parseMatchesCsv(""), /비어 있다/);
});

test("정규화는 여기서 하지 않는다 — merkle.js 한 곳에서만 한다", () => {
  // work_a > work_b 인 행도 그대로 통과시킨다. 뒤집기는 merkle 쪽 책임이다.
  // 두 곳에서 뒤집으면 두 번 뒤집혀 원래대로 돌아간다.
  const m = parseMatchesCsv(`${HEAD}\n1,50,20,0,5\n`);
  assert.equal(m[0].workA, 50);
  assert.equal(m[0].workB, 20);
  assert.equal(m[0].choice, 0);
});

test("workCountOf: 서로 다른 작품 수를 센다", () => {
  const m = parseMatchesCsv(`${HEAD}\n1,10,20,0,1\n2,20,30,1,2\n3,10,30,0,3\n`);
  assert.equal(workCountOf(m), 3);
});
