/// <reference types="vite/client" />

/* 06_Infra/docker-compose.yml 의 frontend.build.args 와 이름이 정확히 같아야 한다.
 * 여기 없는 이름을 쓰면 빌드는 되고 런타임에 undefined 가 된다. */
interface ImportMetaEnv {
  /** dev → /dev/api · prod → /api */
  readonly VITE_API_BASE: string
  /** 31221 = SSAFY 체인 */
  readonly VITE_CHAIN_ID: string
  readonly VITE_CONTRACT_TOKEN_ADDRESS: string
  readonly VITE_CONTRACT_SEASON_ADDRESS: string
  readonly VITE_CONTRACT_WORK_ADDRESS: string
  readonly VITE_CONTRACT_ESCROW_ADDRESS: string
  /** @deprecated SEASON 으로 옮겨간다. 전환기 호환용 */
  readonly VITE_CONTRACT_VOTE_ADDRESS: string
  /** 'off' 면 목을 끄고 실제 백엔드로 나간다. 로컬 개발 전용 */
  readonly VITE_MSW?: string
  /** 05_ML 주소(예: `http://127.0.0.1:8000`). 넣으면 스튜디오 생성이 목 대신
   *  05_ML 로 나가고, 지갑·소각을 건너뛴다. **로컬 확인 전용** —
   *  `mocks/realGen.ts` · `features/studio/model/useGenerate.ts` */
  readonly VITE_REAL_GEN?: string
}

interface ImportMeta {
  readonly env: ImportMetaEnv
}
