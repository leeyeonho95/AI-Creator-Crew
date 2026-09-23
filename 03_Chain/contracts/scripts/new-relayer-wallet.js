// 정산용 릴레이어 지갑을 새로 만든다.
//
//   node scripts/new-relayer-wallet.js <저장할 경로>
//
// 개인키를 화면에 찍지 않는다. 파일에만 쓴다. 터미널에 한 번 찍히면 셸 히스토리와
// 스크롤백, 화면 공유, 로그에 남고 그걸 되돌릴 방법이 없다. 주소만 출력한다.
//
// 왜 따로 만드나
//   2026-09-16 이전에는 배포자 지갑 하나가 admin, sealer, minter, oracle 을 전부
//   겸했다. 그 키를 서버에 올리면, 키가 샜을 때 멘토링 지급과 작품 등록이 뚫리고
//   admin 까지 같은 키라 권한 회수도 함께 뚫려서 되돌릴 방법이 없어진다.
//
//   그래서 서버에 두는 키와 권한을 쥔 키를 나눴다. 이 스크립트는 전자를 만든다.
//   현재 배정은 deployments/ssafy.json 의 roles 를 보면 된다.
"use strict";

const fs = require("node:fs");
const path = require("node:path");
const { ethers } = require("ethers");

const USAGE = [
  "사용법: node scripts/new-relayer-wallet.js <저장할 경로>",
  "  예:   node scripts/new-relayer-wallet.js ~/relayer-key.txt",
].join("\n");

function main() {
  const out = process.argv[2];
  if (!out) {
    console.error(USAGE);
    process.exit(2);
  }

  const abs = path.resolve(out);

  // 덮어쓰지 않는다. 기존 키를 날리면 그 주소에 준 온체인 권한을 못 쓰게 된다.
  if (fs.existsSync(abs)) {
    console.error("오류: " + abs + " 가 이미 있다. 덮어쓰지 않는다.");
    process.exit(1);
  }

  const wallet = ethers.Wallet.createRandom();

  const body = [
    "# 정산용 릴레이어 개인키. 저장소에 넣지 말 것.",
    "# 생성 " + new Date().toISOString(),
    "# 주소 " + wallet.address,
    "",
    "ADMIN_PRIVATE_KEY=" + wallet.privateKey,
    "",
  ].join("\n");

  fs.writeFileSync(abs, body, { mode: 0o600 });

  const L = "-".repeat(66);
  const lines = [
    "",
    L,
    " 릴레이어 지갑 생성 완료",
    L,
    "  주소   " + wallet.address,
    "  파일   " + abs,
    "",
    "  개인키는 화면에 찍지 않았다. 위 파일에서 직접 확인할 것.",
    L,
    "",
    " 다음 순서",
    "",
    "  1. 온체인 권한 부여 (배포자 지갑으로 서명)",
    "       RELAYER_ADDRESS=" + wallet.address + " \\",
    "         npx hardhat run scripts/grant-relayer-roles.js --network ssafy",
    "",
    "  2. 로컬 리스너에 넣기",
    "       03_Chain/listener/.env 의 ADMIN_PRIVATE_KEY 를 위 파일 값으로",
    "",
    "  3. 서버에 넣기 - 인프라 담당자에게 파일로 전달",
    "       /srv/a302/dev/.env 와 /srv/a302/prod/.env 의 ADMIN_PRIVATE_KEY",
    "       메신저 본문에 붙여넣지 말 것. 한 번 붙이면 대화 기록에 남는다",
    "",
    "  4. 06_Infra/scripts/lib.sh 의 APP_SERVICES 에 chain-listener 복귀",
    "       docker-compose.yml 의 chain-listener profiles 도 함께",
    "",
  ];
  console.log(lines.join("\n"));
}

main();
