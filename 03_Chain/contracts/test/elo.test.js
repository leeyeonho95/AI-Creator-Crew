const { expect } = require("chai");
const fs = require("fs");
const path = require("path");
const crypto = require("crypto");
const { computeRatings, expectedPpm, kFor, tierOf, format, PARAMS, TABLE } = require("../elo/lib/elo");

const fixture = require("../elo/fixtures/elo-golden.json");

describe("Elo 결정론 규약", function () {
  describe("룩업 테이블", function () {
    it("1601개 항목이다 (-800 ~ +800)", function () {
      expect(TABLE.table).to.have.lengthOf(1601);
      expect(TABLE.minDelta).to.equal(-800);
      expect(TABLE.maxDelta).to.equal(800);
    });

    it("동급(d=0)은 정확히 50%다", function () {
      expect(expectedPpm(1000000n, 1000000n)).to.equal(500000n);
    });

    it("400점 차는 9.09% 다 (스펙의 골드 스탠다드 근거)", function () {
      // 상대가 400 강하면 내 기대승률이 9%
      expect(expectedPpm(1000000n, 1400000n)).to.equal(90909n);
      // 반대로 내가 400 강하면 90.9%
      expect(expectedPpm(1400000n, 1000000n)).to.equal(909091n);
    });

    it("대칭이다 — E(d) + E(-d) = 100% (반올림 오차 1ppm 이내)", function () {
      for (let d = 0; d <= 800; d += 37) {
        const a = TABLE.table[800 + d];
        const b = TABLE.table[800 - d];
        expect(Math.abs(a + b - TABLE.scale)).to.be.at.most(1);
      }
    });

    it("±800 밖은 포화된다", function () {
      const far = expectedPpm(1000000n, 9000000n); // 8000점 차
      expect(far).to.equal(BigInt(TABLE.table[1600]));
    });
  });

  describe("절단 방향 — 음수에서 0 방향이어야 한다", function () {
    it("BigInt 나눗셈이 0 방향 절단이다 (Java 정수 나눗셈과 동일)", function () {
      expect(-7n / 1000n).to.equal(0n);      // floor 라면 -1n 이 된다
      expect(-1500n / 1000n).to.equal(-1n);  // floor 라면 -2n
      expect(1500n / 1000n).to.equal(1n);
    });

    it("음의 점수차에서 테이블 인덱스가 밀리지 않는다", function () {
      // 상대가 0.007점 약할 때. floor 면 인덱스가 1 밀려 다른 값을 읽는다.
      expect(expectedPpm(1000007n, 1000000n)).to.equal(500000n);
    });
  });

  describe("K 계수 (기능목록 RTG-01)", function () {
    it("20경기 미만은 32, 이상은 16이다", function () {
      expect(kFor(0)).to.equal(32000n);
      expect(kFor(19)).to.equal(32000n);
      expect(kFor(20)).to.equal(16000n);
      expect(kFor(500)).to.equal(16000n);
    });
  });

  describe("티어 경계 (목업 화면 23 역산)", function () {
    const cases = [
      [999999n, "BRONZE"], [1000000n, "SILVER"], [1032000n, "SILVER"],
      [1199999n, "SILVER"], [1200000n, "GOLD"], [1284000n, "GOLD"],
      [1399999n, "GOLD"], [1400000n, "PLATINUM"], [1471000n, "PLATINUM"],
      [1516000n, "PLATINUM"], [1600000n, "DIAMOND"], [1842000n, "DIAMOND"],
    ];
    for (const [rating, tier] of cases) {
      it(`${format(rating)} → ${tier}`, function () {
        expect(tierOf(rating)).to.equal(tier);
      });
    }
  });

  describe("골든 픽스처 — 백엔드와 바이트 단위로 일치해야 한다", function () {
    it("경기 1000건이다", function () {
      expect(fixture.matches).to.have.lengthOf(1000);
    });

    it("재계산 결과가 기대값과 정확히 같다", function () {
      const state = computeRatings(fixture.matches);
      for (const exp of fixture.expected) {
        const actual = state.get(exp.workId);
        expect(actual, `작품 ${exp.workId} 상태 없음`).to.exist;
        expect(actual.rating.toString(), `작품 ${exp.workId} 레이팅 불일치`).to.equal(exp.ratingMilli);
        expect(actual.matches, `작품 ${exp.workId} 경기수 불일치`).to.equal(exp.matches);
      }
    });

    it("eloParamsHash 가 현재 파라미터·테이블과 일치한다", function () {
      const dir = path.join(__dirname, "..", "elo", "lib");
      const p = fs.readFileSync(path.join(dir, "elo-params.json"), "utf8");
      const t = fs.readFileSync(path.join(dir, "elo-table.json"), "utf8");
      const hash = crypto.createHash("sha256").update(p).update(t).digest("hex");
      expect(hash).to.equal(fixture.eloParamsHash);
    });

    it("경기 순서를 바꾸면 결과가 달라진다 (Elo 는 비가환)", function () {
      const shuffled = [...fixture.matches].reverse();
      const a = computeRatings(fixture.matches);
      const b = computeRatings(shuffled);
      const differs = fixture.expected.some(
        (e) => a.get(e.workId).rating !== b.get(e.workId).rating
      );
      expect(differs, "순서를 바꿨는데 결과가 같다 — 처리 순서 규정이 무의미해진다").to.be.true;
    });

    it("§4-3 정규화 형태다 (workA < workB)", function () {
      for (const m of fixture.matches) {
        expect(m.workA, `match ${m.matchId}`).to.be.lessThan(m.workB);
        expect(m.choice).to.be.oneOf([0, 1]);
      }
    });
  });

  describe("불변 조건", function () {
    it("레이팅은 하한 아래로 내려가지 않는다", function () {
      const state = computeRatings(fixture.matches);
      for (const s of state.values()) {
        expect(s.rating >= BigInt(PARAMS.ratingFloor)).to.be.true;
      }
    });

    it("초기 레이팅은 SILVER 시작점과 같다 (RTG-01 + 화면 23)", function () {
      expect(PARAMS.initialRating).to.equal(PARAMS.tierBounds.SILVER);
    });
  });
});
