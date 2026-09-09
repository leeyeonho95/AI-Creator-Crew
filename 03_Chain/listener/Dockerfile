# 06_Infra 규격
#   - 빌드 컨텍스트는 ../03_Chain/listener (docker-compose.yml 의 chain-listener)
#   - 호스트 포트를 열지 않는다. Nginx 와 Spring 이 컨테이너 이름으로 붙는다
#   - CLAUDE.md 규칙 1·2: DB 에 직접 붙지 않는다. 서버 지갑은 이 컨테이너에만 둔다
FROM node:24-alpine
WORKDIR /app

# 의존성 레이어를 먼저 굳힌다. 소스만 바뀌면 npm ci 를 건너뛴다.
COPY package.json package-lock.json ./
RUN npm ci --omit=dev --no-audit --no-fund

COPY src ./src

ENV NODE_ENV=production
ENV PORT=3000
EXPOSE 3000

CMD ["node", "src/index.js"]
