# postgres/init

이 디렉터리는 **비어 있어야 한다.** `.sql` 파일을 넣지 않는다.

## 왜

스키마 관리 주체는 **02_Backend 의 Flyway 하나**다.

```
02_Backend/app/src/main/resources/db/migration/V{n}__{설명}.sql
```

여기에 `.sql` 을 두면 postgres 컨테이너가 볼륨 생성 시 먼저 실행해
`public` 스키마를 채운다. 그러면 뒤이어 뜨는 백엔드에서 Flyway 가 이렇게 거부한다.

```
FlywayException: Found non-empty schema(s) "public" but no schema history table.
```

실제로 `001_schema.sql` 이 `chain_event` · `chain_cursor` 를 만들어
백엔드 컨테이너가 재시작 루프에 빠졌다.

## 두 방식의 차이

| | `postgres/init/` | Flyway |
| --- | --- | --- |
| 실행 시점 | 볼륨이 **빌 때 단 한 번** | 앱이 뜰 때마다 |
| 이미 데이터가 있는 DB | **반영되지 않는다** | 미적용분만 적용 |
| 적용 이력 | 없음 | `flyway_schema_history` |
| 검증 | 없음 | 체크섬 대조 |

운영 중 DB에 반영되지 않는다는 점 하나만으로 마이그레이션 도구로는 쓸 수 없다.

## 그럼 여기는 언제 쓰나

스키마가 아닌 것. 예를 들어 추가 역할(role) 생성이나 확장 설치처럼
Flyway 가 붙기 전에 있어야 하는 것들이다. 그런 경우에도
`public` 스키마에 **객체를 만들지 않는지** 먼저 확인해야 한다.

## 체인 이벤트 테이블은 어디로 갔나

`chain_event` · `chain_cursor` 는 Flyway 마이그레이션으로 옮겨야 한다.
CLAUDE.md 아키텍처 불변 규칙 3(`tx_hash + log_index` 유니크)을 강제하는
유일한 방어선이므로, 리스너가 붙기 전에 백엔드 쪽에 들어가 있어야 한다.
