# API 적재 점검 페이지. 정적 파일 하나뿐이라 빌드 단계가 없다.
#
# 빌드 도구를 쓰지 않는 것은 의도적이다. 이 페이지는 "배포가 제대로 됐는지"를
# 확인하는 도구인데, 그 도구 자체가 번들러·의존성 때문에 깨지면 쓸모가 없다.
# 의존성 0개, 파일 1개로 유지한다.
FROM nginx:1.27-alpine

# 기본 설정은 / 에서 서빙한다. 외부에는 호스트 nginx 가 /dev/test/ 로 프록시한다.
COPY nginx.conf /etc/nginx/conf.d/default.conf
COPY index.html /usr/share/nginx/html/index.html

EXPOSE 80

HEALTHCHECK --interval=30s --timeout=3s --start-period=5s --retries=3 \
  CMD wget -q -O /dev/null http://127.0.0.1/ || exit 1
