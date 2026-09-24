proxy_http_version 1.1;
proxy_set_header Host $host;
proxy_set_header X-Real-IP $remote_addr;
proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
proxy_set_header X-Forwarded-Proto $aicc_forwarded_proto;
# dev 배포는 호스트 nginx 가 /dev 를 떼고 X-Forwarded-Prefix: /dev 를 적는다. 그대로 넘긴다(없으면 빈 값이라 안 붙는다)
proxy_set_header X-Forwarded-Prefix $http_x_forwarded_prefix;
proxy_set_header X-Trace-Id $http_x_trace_id;
proxy_connect_timeout 2s;
proxy_read_timeout 30s;
proxy_send_timeout 30s;
