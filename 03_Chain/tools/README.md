# 03_Chain/tools

체인 동작을 사람이 눈으로 확인하기 위한 도구들. 서비스 코드가 아니라 검증·시연용이다.

## spend-demo.html — 토큰 소각 확인

`CrewToken.spend(amount, reason)` 을 지갑으로 직접 호출한다. 스튜디오 생성 시
토큰이 **소각**되는 그 동작이다.

### 왜 따로 필요한가

`spend()` 는 `_burn(msg.sender, amount)` 라서 **토큰을 가진 본인이 호출해야 한다.**

- 릴레이어가 대신 못 한다 — 릴레이어 잔액에서 빠질 뿐이고, 애초에 릴레이어는 CREW 를 갖고 있지 않다
- MetaMask 화면만으로는 임의 함수를 호출할 수 없다. 송금 버튼은 `transfer` 전용이다
- 스크립트로 하려면 개인키를 넘겨야 한다 — 그럴 필요가 없다

그래서 브라우저에서 지갑에 서명을 요청하는 형태로 만들었다. **개인키를 입력하지 않는다.**
프론트엔드가 나중에 할 일과 같은 방식이라, 붙이기 전에 컨트랙트 쪽이 맞는지 먼저 볼 수 있다.

### 실행

`file://` 로 열면 MetaMask 가 주입되지 않는다(확장 설정에서 파일 URL 접근을 막아둔 게
기본값이다). HTTP 로 띄워야 한다.

```bash
npx --yes http-server 03_Chain/tools -p 8088 -c-1
```

띄운 뒤 `http://localhost:8088/spend-demo.html` 을 연다.

python 이 있으면 이것도 된다.

```bash
python -m http.server 8088 --directory 03_Chain/tools
```

### 쓰는 법

1. **지갑 연결** — MetaMask 가 주소를 묻는다
2. 네트워크가 SSAFY 가 아니면 **전환** 버튼이 뜬다. 지갑에 없으면 추가까지 제안한다
3. 수량을 넣고 **소각하기**
4. 지갑에서 서명하면 확정까지 기다렸다가 결과를 보여준다

결과에 **내 잔액**과 **총발행량**이 before → after 로 같이 나온다. 둘 다 같은 만큼
줄어야 정상이다. 총발행량이 그대로면 소각이 아니라 이동이 일어난 것이다.

### 확인 포인트

- **소각은 되돌릴 수 없다.** 줄어든 총발행량은 다시 늘지 않는다. 운영자에게 보내는
  게 아니라 태워 없애는 동작이라 회수할 주체가 없다
- `reason` 은 `AI_STUDIO_GENERATE` 로 고정된다. 컨트랙트가 받는 유일한 값이고
  다른 값을 넣으면 `InvalidSpendReason` 으로 거부한다 (`CrewToken.sol` 참고)
- 가스비는 0 이다. 결과의 "수수료" 가 `0 wei` 로 나온다

### 의존성

없다. 외부 라이브러리를 불러오지 않고 `window.ethereum` 과 RPC 만 쓴다.
함수 셀렉터와 `AI_STUDIO_GENERATE` 해시는 파일 안에 상수로 박혀 있다 — 출처는 주석에 적어뒀다.

```
spend(uint256,bytes32)  0xc1955e62
AI_STUDIO_GENERATE      0xa6684b9296befc89dc8f19f5068b8b62918ae71f385c8e3414500f0a357961de
```

컨트랙트를 재배포하면 `spend-demo.html` 상단의 `TOKEN` 주소를 바꿔야 한다.
정본은 `03_Chain/contracts/deployments/ssafy.json` 이다.
