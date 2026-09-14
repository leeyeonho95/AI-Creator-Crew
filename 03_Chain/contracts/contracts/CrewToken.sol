// SPDX-License-Identifier: MIT
pragma solidity 0.8.24;

import {ERC20} from "@openzeppelin/contracts/token/ERC20/ERC20.sol";
import {AccessControl} from "@openzeppelin/contracts/access/AccessControl.sol";

/// @title CrewToken
/// @notice 플랫폼 내 활동 보상(가입/투표 세션/안목 게임), 스튜디오 생성 결제에 공통으로
///         쓰이는 자체 토큰(ERC-20). 현금으로 살 수 없고 활동으로만 얻는다(TKN-08) —
///         그래서 판매·온램프 함수를 만들지 않는다. Jira S15P21A302-156.
///
///         2026-09-10 결정: 싸피 체인에 이미 배포된 SSF(ERC-20) 풀을 재활용하는 방안도
///         검토했으나, ① SSF는 싸피 컨트랙트라 온체인 한도 로직을 못 넣는다
///         ② 풀을 지갑/래퍼에 예치하면 키 유출 시 전량 도난 위험이 있다 ③ 직접 mint는
///         훔칠 잔고 자체가 없다 — 세 가지 이유로 자체 mint 방식을 그대로 채택했다.
///         (프로젝트 문서 `v11_검토_및_다음결정사항.md` 결정 3 참고.)
///
///         2026-09-09 결정: 보상 함수에 sig 파라미터를 두지 않는다. 서명 주체가 호출자와
///         같은 Node 릴레이어(REWARD_MINTER_ROLE)라 재검증이 보안을 더해주지 않는다.
///         "이 사람이 그 세션의 투표자였다"는 판정은 Spring의 vote_sessions 완주 기록에서
///         온다 — 신뢰 가정은 처음부터 이것이었다(기술 스펙 6-8 항목 3).
contract CrewToken is ERC20, AccessControl {
    /// @notice 파라미터 변경 전반을 담당. 보상 지급 자체에는 관여하지 않는다.
    bytes32 public constant ADMIN_ROLE = keccak256("ADMIN_ROLE");

    /// @notice Node 릴레이어만 보상을 지급할 수 있다. Spring의 세션 완주 기록을 확인한 뒤 호출한다.
    bytes32 public constant REWARD_MINTER_ROLE = keccak256("REWARD_MINTER_ROLE");

    /// @notice spend()가 받는 유일한 reason. 원가가 실제로 발생하는 지점은 스튜디오 생성 하나다
    ///         (AI_MENTORING은 MTR-12가 P3라 제외, AI_GUIDE는 기능목록에 항목이 없어 보류 — Jira -156).
    bytes32 public constant AI_STUDIO_GENERATE = keccak256("AI_STUDIO_GENERATE");

    /// @notice 하루 보상 총 상한(주소당). 투표(50쌍×2T)와 안목 게임을 이 토큰 단위 한도로 합산한다
    ///         — 기능목록 GAM-06 "게임 보상 — 투표와 한도 합산" 반영(기술 스펙 v8 확정).
    uint256 public constant DAILY_REWARD_CAP = 100e18;

    /// @notice 투표 세션 보상 단가. 10쌍 = 20 T 확정값(기술 스펙 §0, v6 확정)에서 페어 1개당 값.
    uint256 public constant PAIR_REWARD_RATE = 2e18;

    /// @notice 발행 총량 상한. `constant`가 아니라 배포 시점에 고정하는 `immutable`로 둔다 —
    ///         값은 배포 후 절대 안 바뀌므로 "상한이 불변"이라는 성질은 그대로 유지되면서,
    ///         테스트에서 작은 상한으로 배포해 한도 로직을 검증할 수 있다(코드 리뷰 반영).
    ///         운영 배포 스크립트는 10_000_000e18을 넘긴다 — 결정 3 문서 그대로.
    uint256 public immutable MAX_SUPPLY;

    /// @notice claimAccruedReward 1회 호출당 상한. DAILY_REWARD_CAP을 의도적으로 안 걸었기
    ///         때문에(정산은 여러 날 누적분을 한 번에 반영하는 것이라 하루 한도로 쪼갤 이유가
    ///         없음) amount의 유일한 온체인 방어선이 MAX_SUPPLY(전체 발행량 상한) 하나뿐이었다.
    ///         이 amount는 전적으로 Spring token_ledger 값을 신뢰하는 구조라, 값 하나가
    ///         잘못 넘어와도 온체인에서 걸러줄 장치가 사실상 없었던 셈이다(코드 리뷰 반영,
    ///         2026-09-11). 그 이상이 들어오면 Spring 계산 오류일 가능성이 높다고 보고 막는다.
    ///
    ///         ★ 2026-09-14 — 이 상한이 실제보다 훨씬 넉넉해졌다. 정하던 당시에는 지갑 없이
    ///         활동한 기간의 누적분(가입 + 세션 다수)이 들어올 수 있다고 봤는데, 팀 결정(B안)으로
    ///         가입에 지갑이 필수가 되면서 이 함수로는 가입 보상 40 T 하나만 흐른다.
    ///         값은 배포됐고 constant 라 못 바꾼다. 느슨해도 방어선 역할은 그대로다 —
    ///         40 T 가 와야 할 자리에 10,000 T 를 넘는 값이 오면 여전히 막는다.
    uint256 public constant MAX_ACCRUED_SETTLE = 10_000e18;

    /// @dev sessionId(투표)와 setId(안목 게임)가 같은 키 공간을 쓴다 — 세션당/세트당 1회 지급만
    ///      허용한다. 오프체인에서 두 id가 겹치지 않도록 발급해야 한다(기술 스펙 §2-7 v8 확정).
    mapping(uint256 => bool) public rewardedSessions;

    /// @dev voter/player => KST 기준 day => 그날 누적 지급 토큰. `_today()`는 SeasonRegistry와
    ///      동일한 계산식을 쓴다 — 온체인·Redis·화면 표시가 같은 경계를 공유해야
    ///      KST 00~09시 사이 이중 지급 버그가 나지 않는다(기술 스펙 §2-7 v7 수정 ③).
    mapping(address => mapping(uint32 => uint256)) public dailyRewarded;

    /// @dev 가입 보상(40 T)을 주소당 1회만 주기 위한 중복 방지 가드. sessionId/setId 공간과
    ///      분리한다 — 이건 세션 단위 사건이 아니라 주소당 1회뿐인 사건이다
    ///      (Jira -161 "★ 추가 요구사항").
    mapping(address => bool) public accruedSettled;

    event RewardGranted(address indexed to, uint256 indexed id, uint256 amount, bytes32 indexed kind);
    event Spent(address indexed from, uint256 amount, bytes32 indexed reason);
    event AccruedSettled(address indexed to, uint256 amount);

    /// @dev 같은 sessionId/setId로 두 번째 지급을 시도했을 때.
    error AlreadyRewarded(uint256 id);

    /// @dev 이 지급을 반영하면 그 주소의 하루 누적 지급이 DAILY_REWARD_CAP을 넘을 때.
    error DailyCapExceeded(address to, uint32 day, uint256 attempted, uint256 cap);

    /// @dev 이 발행을 반영하면 totalSupply가 MAX_SUPPLY를 넘을 때.
    error SupplyCapExceeded(uint256 attempted, uint256 cap);

    /// @dev 이미 정산된 주소에 claimAccruedReward를 다시 시도했을 때.
    error AlreadySettled(address to);

    /// @dev claimAccruedReward의 amount가 MAX_ACCRUED_SETTLE을 넘을 때.
    error AccruedTooLarge(uint256 amount);

    /// @dev spend()에 AI_STUDIO_GENERATE 이외의 reason이 들어왔을 때 — 잘못된 소비 경로를
    ///      막아 오프체인 집계(어디에 얼마나 쓰였는지)가 항상 알려진 reason만 보도록 한다.
    error InvalidSpendReason(bytes32 reason);

    /// @dev amount가 0인 지급/소비 요청 — 이벤트만 남고 상태는 안 바뀌는 무의미한 호출을 막는다.
    error InvalidAmount();

    /// @dev admin 또는 rewardMinter를 address(0)로 배포하면 그 역할을 아무도 못 쓰는 상태가 된다.
    error InvalidRole();

    constructor(address admin, address rewardMinter, uint256 maxSupply) ERC20("CrewToken", "CREW") {
        if (admin == address(0) || rewardMinter == address(0)) revert InvalidRole();

        MAX_SUPPLY = maxSupply;

        _grantRole(DEFAULT_ADMIN_ROLE, admin);
        _grantRole(ADMIN_ROLE, admin);
        _setRoleAdmin(REWARD_MINTER_ROLE, ADMIN_ROLE);
        _grantRole(REWARD_MINTER_ROLE, rewardMinter);
    }

    /// @notice 투표 세션 보상을 지급한다. 세션당 1회, 하루 누적 상한 안에서만.
    /// @param voter 투표자 지갑 주소 — Spring의 vote_sessions에서 이미 확인된 값.
    /// @param sessionId 투표 세션 ID (rewardedSessions와 같은 키 공간, setId와 겹치면 안 된다).
    /// @param pairCount 그 세션에서 비교한 쌍 수. reward = pairCount * PAIR_REWARD_RATE.
    function claimSessionReward(address voter, uint256 sessionId, uint16 pairCount)
        external
        onlyRole(REWARD_MINTER_ROLE)
    {
        uint256 reward = uint256(pairCount) * PAIR_REWARD_RATE;
        _claimReward(voter, sessionId, reward, keccak256("SESSION"));
    }

    /// @notice 안목 게임 보상을 지급한다. setId당 1회, 하루 누적 상한은 투표 보상과 합산된다.
    /// @param player 플레이어 지갑 주소.
    /// @param setId 게임 세트 ID (rewardedSessions와 같은 키 공간, sessionId와 겹치면 안 된다).
    /// @param amount 지급할 토큰 양 — 세트당 단가는 오프체인에서 계산해 넘긴다(기술 스펙 §0 참고).
    function claimGameReward(address player, uint256 setId, uint256 amount)
        external
        onlyRole(REWARD_MINTER_ROLE)
    {
        _claimReward(player, setId, amount, keccak256("GAME"));
    }

    /// @notice 가입 보상(40 T)을 주소당 1회 mint한다. 이후에는 평소대로
    ///         claimSessionReward/claimGameReward가 세션마다 mint한다 (Jira -161).
    ///
    ///         ★ 2026-09-14 — 용도가 좁아졌다. 원래는 "지갑 없이 활동한 기간의 누적 적립분"을
    ///         지갑 연결 시점에 한 번에 반영하는 함수였다. 그런데 팀 결정(B안)으로 가입·로그인에
    ///         지갑이 필수가 되면서 **지갑 없이 활동하는 기간이 존재하지 않게 됐다.**
    ///         남는 용도는 가입 보상 1회 지급이다.
    ///
    ///         함수와 가드는 그대로 둔다 — 주소당 1회라는 성질이 가입 보상에도 정확히 맞고,
    ///         금액을 서버가 정하는 구조라 정책이 또 바뀌어도 컨트랙트를 안 건드린다.
    ///         amount 파라미터도 유지한다(가입 보상 금액은 100 → 40 으로 이미 한 번 바뀌었다).
    ///
    ///         DAILY_REWARD_CAP을 적용하지 않는다 — 이 mint는 "오늘 새로 버는" 행위가
    ///         아니라 여러 날에 걸쳐 이미 확정된 적립분을 늦게 반영하는 것이라, 하루 한도로
    ///         쪼개어 볼 이유가 없다(하루 한도의 목적은 스튜디오 생성 원가 방어선이지 이
    ///         정산 자체를 막으려는 게 아니다). 총량 상한(MAX_SUPPLY)은 _grantCapped로
    ///         그대로 적용된다.
    ///
    ///         주소당 1회만 허용한다 — accruedSettled로 재호출을 막아 이중 mint를
    ///         구조적으로 차단한다(멱등 보장).
    ///
    ///         amount는 전적으로 Spring token_ledger 값을 그대로 신뢰한다 — 온체인에서는
    ///         그 값이 "맞는" 적립분인지 재계산할 방법이 없다. 대신 MAX_ACCRUED_SETTLE로
    ///         1회 호출당 상한을 둬서, 값 하나가 잘못 넘어와도 피해 범위를 그 상한 안으로
    ///         제한한다(코드 리뷰 반영, 2026-09-11).
    /// @param to 지갑을 막 연결한 유저 주소.
    /// @param amount 그때까지 오프체인 원장에 쌓인 누적 적립분.
    function claimAccruedReward(address to, uint256 amount)
        external
        onlyRole(REWARD_MINTER_ROLE)
    {
        if (amount == 0) revert InvalidAmount();
        if (amount > MAX_ACCRUED_SETTLE) revert AccruedTooLarge(amount);
        if (accruedSettled[to]) revert AlreadySettled(to);

        accruedSettled[to] = true;
        _grantCapped(to, amount);

        emit AccruedSettled(to, amount);
    }

    /// @notice 플랫폼 소비(스튜디오 이미지 생성) — 소각한다. 다른 유저에게 흘러가는 이전이
    ///         아니라 플랫폼이 원가를 쓰는 단방향 소비라 burn이 맞다(기술 스펙 §2-4의 spend/열람
    ///         분리 논리와 같은 이유).
    function spend(uint256 amount, bytes32 reason) external {
        if (reason != AI_STUDIO_GENERATE) revert InvalidSpendReason(reason);
        if (amount == 0) revert InvalidAmount();

        _burn(msg.sender, amount);
        emit Spent(msg.sender, amount, reason);
    }

    /// @dev 보상 지급 공통 경로 — 재청구 방지, 하루 한도, 총량 상한을 한곳에 모은다
    ///      (기술 스펙 v7 수정 근거: "한도 검사·카운터 증가·소진 가드가 한 곳에 모여야
    ///      리뷰에서 지적된 누락이 재발하기 어려워진다").
    function _claimReward(address to, uint256 id, uint256 amount, bytes32 kind) internal {
        if (amount == 0) revert InvalidAmount();
        if (rewardedSessions[id]) revert AlreadyRewarded(id);

        uint32 day = _today();
        uint256 newDailyTotal = dailyRewarded[to][day] + amount;
        if (newDailyTotal > DAILY_REWARD_CAP) {
            revert DailyCapExceeded(to, day, newDailyTotal, DAILY_REWARD_CAP);
        }

        // effects 먼저 — 아래 _grantCapped의 _mint는 표준 ERC-20이라 재진입 경로가 없지만,
        // SeasonRegistry와 같은 checks-effects-interactions 순서를 컨벤션으로 유지한다.
        rewardedSessions[id] = true;
        dailyRewarded[to][day] = newDailyTotal;

        _grantCapped(to, amount);

        emit RewardGranted(to, id, amount, kind);
    }

    /// @dev MAX_SUPPLY를 넘지 않는 한도 안에서만 mint한다 — "무제한 발행" 우려를 상수 하나로 해소.
    function _grantCapped(address to, uint256 amount) internal {
        uint256 newSupply = totalSupply() + amount;
        if (newSupply > MAX_SUPPLY) revert SupplyCapExceeded(newSupply, MAX_SUPPLY);
        _mint(to, amount);
    }

    /// @dev KST 기준 일자. SeasonRegistry._today()와 완전히 같은 계산식 — 온체인 곳곳에서
    ///      일자 경계가 흩어지면 안 된다(기술 스펙 §2-7 v7 수정 ③과 동일한 이유).
    function _today() internal view returns (uint32) {
        return uint32((block.timestamp + 9 hours) / 86400);
    }

    /// @notice KST 기준 오늘 일자. 백엔드/프론트가 dailyRewarded를 조회할 때 같은 값을 쓴다.
    function today() external view returns (uint32) {
        return _today();
    }
}
