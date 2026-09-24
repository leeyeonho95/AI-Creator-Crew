#!/usr/bin/env bash
# Gateway 뒤 서비스들이 요청을 받을 준비가 됐는지 확인한다.
#
# /actuator/health           — Gateway(nginx) 생존만. 늘 200 이다(뒤 서비스를 보지 않는다)
# /actuator/health/ready/<x> — 서비스 x 의 /actuator/health/readiness(애플리케이션 준비 상태 + DB 연결)를 전달한다.
#                              서비스에 연결이 안 되거나 3초 안에 답이 없으면 Gateway 가 503 {"status":"DOWN"} 을 준다.
#
# 사용: scripts/msa-verify/gateway_ready.sh [gateway 주소, 기본 http://localhost:8080]
# 하나라도 준비가 안 됐으면 종료 코드 1.
set -u
GATEWAY="${1:-http://localhost:8080}"
failed=0
printf '%-12s %s\n' gateway "$(curl -s -o /dev/null -w '%{http_code}' "$GATEWAY/actuator/health")"
for service in identity artwork evaluation studio mentoring legacy-app; do
  body=$(curl -s -w ' %{http_code}' --max-time 5 "$GATEWAY/actuator/health/ready/$service")
  code="${body##* }"
  printf '%-12s %s %s\n' "$service" "$code" "${body% *}"
  [ "$code" = "200" ] || failed=1
done
exit $failed
