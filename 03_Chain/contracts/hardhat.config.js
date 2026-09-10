require("@nomicfoundation/hardhat-toolbox");
require("dotenv").config();

const { CHAIN_RPC_URL, DEPLOYER_PRIVATE_KEY } = process.env;

// 개인키가 비어 있어도 로컬 테스트는 돌아가야 하므로 조건부로 넣는다.
const accounts = DEPLOYER_PRIVATE_KEY ? [DEPLOYER_PRIVATE_KEY] : [];

module.exports = {
  solidity: {
    version: "0.8.24",
    settings: {
      optimizer: { enabled: true, runs: 200 },
    },
  },
  networks: {
    // 기본 네트워크. 인메모리 EVM 이라 가스가 없고 시간 조작이 된다.
    hardhat: {
      chainId: 31337,
    },

    // 운영 네트워크. Hyperledger Besu 기반 허가형 체인.
    //
    // gasPrice 가 0 이라 잔액이 없어도 트랜잭션이 나간다. 그래서 faucet 이 필요 없고,
    // 사용자가 직접 가스를 내는 구조가 성립한다(Sepolia 는 유저마다 faucet 을 통과해야 해서
    // 외부 피드백 참여자에게 요구할 수 없었다).
    //
    // 확인된 사실 (2026-09-10 실측)
    //   - 잔액 0 · 미등록 계정으로 전송·배포 모두 성공. 계정 화이트리스트 없음
    //   - eth_getLogs 지원. 검증 화면의 이벤트 조회가 가능하다
    //   - 인증 없이 외부에서 조회된다. /verify 가 우리 서버를 거치지 않는 전제가 성립한다
    //   - 블록 탐색기가 없다. 검증 화면에서 RPC 원본 응답을 노출해 보완한다
    ssafy: {
      url: CHAIN_RPC_URL || "https://rpc.ssafy-blockchain.com",
      chainId: 31221,          // 06_Infra/.env 의 VITE_CHAIN_ID 와 같아야 한다
      gasPrice: 0,             // 체인이 0 을 요구한다. 값을 넣으면 거부된다
      accounts,
    },
  },
  mocha: {
    timeout: 60000,
  },
};
