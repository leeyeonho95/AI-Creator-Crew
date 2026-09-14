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
ARG VITE_CHAIN_ID=31221
ARG VITE_CONTRACT_TOKEN_ADDRESS=
ARG VITE_CONTRACT_SEASON_ADDRESS=
ARG VITE_CONTRACT_WORK_ADDRESS=
ARG VITE_CONTRACT_ESCROW_ADDRESS=
# 전환기 호환. 프론트 코드가 SEASON 으로 옮겨가면 이 줄을 지운다
# (06_Infra/docker-compose.yml 의 같은 이름 줄과 함께).
ARG VITE_CONTRACT_VOTE_ADDRESS=

ENV BASE_PATH=$BASE_PATH \
    VITE_API_BASE=$VITE_API_BASE \
    VITE_CHAIN_ID=$VITE_CHAIN_ID \
    VITE_CONTRACT_TOKEN_ADDRESS=$VITE_CONTRACT_TOKEN_ADDRESS \
    VITE_CONTRACT_SEASON_ADDRESS=$VITE_CONTRACT_SEASON_ADDRESS \
    VITE_CONTRACT_WORK_ADDRESS=$VITE_CONTRACT_WORK_ADDRESS \
    VITE_CONTRACT_ESCROW_ADDRESS=$VITE_CONTRACT_ESCROW_ADDRESS \
    VITE_CONTRACT_VOTE_ADDRESS=$VITE_CONTRACT_VOTE_ADDRESS

RUN npm run build

# ---------------------------------------------------------------- serve
FROM nginx:alpine
COPY --from=build /app/dist /usr/share/nginx/html
COPY nginx.conf /etc/nginx/conf.d/default.conf
EXPOSE 80
