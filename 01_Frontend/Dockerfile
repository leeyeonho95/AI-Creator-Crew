# 06_Infra 규격
#   - 빌드 인자 BASE_PATH, VITE_API_BASE 를 받는다
#   - 결과물을 nginx 로 80 포트에 서빙한다
# 이 파일이 생기는 순간 Jenkins 파이프라인에 편입된다. 06_Infra/README.md 참조.

# ---------------------------------------------------------------- build
FROM node:24-alpine AS build
WORKDIR /app

# 의존성 레이어를 먼저 굳힌다. 소스만 바뀌면 npm ci 를 건너뛴다.
COPY package.json package-lock.json ./
RUN npm ci

COPY . .

# BASE_PATH 를 반영하지 않으면 dev 환경이 흰 화면으로 뜬다.
#   dev  → /dev/   prod → /
ARG BASE_PATH=/
ARG VITE_API_BASE=/api
# SSAFY 체인(Hyperledger Besu 기반). 2026-09-10 Sepolia(11155111)에서 이전했다.
# 틀리면 MetaMask 가 네트워크를 전환하라고 요구한다.
# compose 가 값을 넘기면 덮어쓰지만, docker build 를 직접 돌릴 때는 이 기본값이 쓰인다.
ARG VITE_CHAIN_ID=31221
ARG VITE_CONTRACT_TOKEN_ADDRESS=
ARG VITE_CONTRACT_ESCROW_ADDRESS=
ARG VITE_CONTRACT_WORK_ADDRESS=
ARG VITE_CONTRACT_UNLOCK_ADDRESS=
# SeasonRegistry. 예전 이름이 VOTE 였다 — 온체인 커밋-리빌 투표 설계의 잔재다.
# src 가 아직 VOTE 를 읽고 있어 전환기 동안 둘 다 선언한다.
# src 전환이 끝나면 VOTE 줄과 06_Infra/docker-compose.yml 의 호환 줄을 함께 지운다.
ARG VITE_CONTRACT_SEASON_ADDRESS=
ARG VITE_CONTRACT_VOTE_ADDRESS=

ENV BASE_PATH=$BASE_PATH \
    VITE_API_BASE=$VITE_API_BASE \
    VITE_CHAIN_ID=$VITE_CHAIN_ID \
    VITE_CONTRACT_TOKEN_ADDRESS=$VITE_CONTRACT_TOKEN_ADDRESS \
    VITE_CONTRACT_ESCROW_ADDRESS=$VITE_CONTRACT_ESCROW_ADDRESS \
    VITE_CONTRACT_WORK_ADDRESS=$VITE_CONTRACT_WORK_ADDRESS \
    VITE_CONTRACT_UNLOCK_ADDRESS=$VITE_CONTRACT_UNLOCK_ADDRESS \
    VITE_CONTRACT_SEASON_ADDRESS=$VITE_CONTRACT_SEASON_ADDRESS \
    VITE_CONTRACT_VOTE_ADDRESS=$VITE_CONTRACT_VOTE_ADDRESS

RUN npm run build

# ---------------------------------------------------------------- serve
FROM nginx:alpine
COPY --from=build /app/dist /usr/share/nginx/html
COPY nginx.conf /etc/nginx/conf.d/default.conf
EXPOSE 80
