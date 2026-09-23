// SPDX-License-Identifier: MIT
pragma solidity 0.8.24;

import {IERC20} from "@openzeppelin/contracts/token/ERC20/IERC20.sol";
import {AccessControl} from "@openzeppelin/contracts/access/AccessControl.sol";

/// @title MentoringEscrow
/// @notice 멘토링 요청 토큰을 예치하고, 답변 완료 시 멘토에게 넘긴다. 거절하거나 72시간이
///         지나면 멘티에게 반환한다(기술 스펙 2-3, 화면 19·25, Jira S15P21A302-207).
///
///         **이 컨트랙트만 타 유저 자금을 한 주소에 모아 보관한다.** CrewToken 은 각자의
///         잔고를 건드리고 WorkRegistry·SeasonRegistry 는 자금을 다루지 않지만, 여기는
///         모든 요청의 예치금이 `address(this)` 한 곳에 쌓인다. 그래서 상태 가드가 빠지면
///         **인플레이션이 아니라 다른 유저 자금 절도**가 된다 — release() 가 두 번 돌면
///         두 번째 지급의 재원은 남의 예치금이고, 그 사람의 refund() 가 잔액 부족으로
///         실패한다(기술 스펙 2-3 v7 가드 감사 7).
///
///         **자금을 옮기는 세 함수가 같은 순서를 쓴다** — 상태 확인 → 상태 변경 → 전송
///         (checks-effects-interactions). 세 함수가 동일해야 감사가 쉽고 재진입 여지가 없다.
///
///         **request() 는 멘티 본인이 호출한다.** `transferFrom(msg.sender, ...)` 라
///         릴레이어가 대신 부르면 릴레이어 잔고에서 빠진다 — 구조적으로 대행이 불가능하다.
///         `CrewToken.spend()` · `PaidUnlock.purchase()` 와 같은 패턴이다. 멘티는 먼저
///         `CrewToken.approve(escrow, price)` 를 호출해야 한다(팝업 2회).
///
///         **release() 만 ORACLE_ROLE 이다.** "답변이 실제로 등록됐다" 는 판정이 오프체인
///         (Spring)에 있기 때문이다. 이건 우리 서버를 신뢰해야 하는 지점이고 기술 스펙
///         6-8 신뢰 가정 2번에 그대로 적혀 있다.
contract MentoringEscrow is AccessControl {
    /// @notice 역할 부여 등 파라미터 변경 전반. 예치금을 직접 움직일 수 없다.
    bytes32 public constant ADMIN_ROLE = keccak256("ADMIN_ROLE");

    /// @notice Node 릴레이어만 release() 를 호출한다. Spring 의 답변 등록 기록을 확인한 뒤 부른다.
    bytes32 public constant ORACLE_ROLE = keccak256("ORACLE_ROLE");

    /// @notice 요청 후 이 시간이 지나면 누구나 refund() 를 호출할 수 있다(화면 19).
    uint64 public constant DEADLINE = 72 hours;

    /// @notice 멘토가 설정할 수 있는 요청 비용 범위. 화면 25 의 60·80·120 T 를 감싼다.
    ///         상한이 없으면 멘토가 가격을 올려둔 사이 멘티가 실수로 큰 금액을 예치할 수 있다.
    uint256 public constant MIN_PRICE = 1e18;
    uint256 public constant MAX_PRICE = 1_000e18;

    /// @notice 멘토 일일 수신 상한의 범위. 기술 스펙 0장 확정값은 기본 3, 범위 1~10 이다.
    uint16 public constant MIN_DAILY_CAP = 1;
    uint16 public constant MAX_DAILY_CAP = 10;

    IERC20 public immutable token;

    enum Status {
        None,
        Requested,
        Released,
        Declined,
        Refunded
    }

    /// @notice 멘토가 스타일별로 직접 설정한다(화면 25). 가격과 상한이 온체인에 있어야
    ///         컨트랙트가 예치 금액과 수신 건수를 스스로 검증할 수 있다. 오프체인이면
    ///         릴레이를 우회한 직접 호출로 둘 다 넘길 수 있다(기술 스펙 2-3 정정 4).
    struct MentorConfig {
        uint256 price;
        uint16 dailyCap;
        bool active;
    }

    struct Request {
        address mentee;
        address mentor;
        uint8 styleId;
        uint256 amount;
        uint64 deadline;
        Status status;
    }

    /// @dev 멘토 × 스타일
    mapping(address => mapping(uint8 => MentorConfig)) public configs;

    /// @dev 멘토 × KST 일자 => 그날 받은 요청 수. CrewToken·SeasonRegistry 와 같은 _today() 를 쓴다.
    mapping(address => mapping(uint32 => uint16)) public received;

    mapping(uint256 => Request) public requests;

    /// @dev 요청 id 를 컨트랙트가 발급한다. 외부에서 받으면 같은 id 로 두 번 호출됐을 때
    ///      앞선 Request 가 덮어써지고 그 예치금이 어떤 함수로도 꺼낼 수 없게 영구히 잠긴다.
    ///      기술 스펙 2-3 v4 정정 1 이 "더 안전한 대안"으로 권한 방식이다 — id 충돌 자체를
    ///      없애고, 멘티가 남의 id 를 선점하는 경로도 함께 막힌다.
    uint256 public nextRequestId = 1;

    event ConfigSet(address indexed mentor, uint8 indexed styleId, uint256 price, uint16 dailyCap, bool active);
    event Requested(uint256 indexed id, address indexed mentee, address indexed mentor, uint8 styleId, uint256 amount, uint64 deadline);
    event Released(uint256 indexed id, address indexed mentor, uint256 amount);

    /// @dev Declined 와 Refunded 를 따로 둔다. 응답률은 **무응답만 반영하고 거절은 깎지 않는다**
    ///      (화면 20 — 거절이 불이익이면 답할 수 없는 질문에도 대충 답하게 된다).
    ///      두 경로가 이벤트로 구분돼야 오프체인 지표가 이 규칙대로 계산된다(기술 스펙 2-3).
    event Declined(uint256 indexed id, address indexed mentee, uint256 amount);
    event Refunded(uint256 indexed id, address indexed mentee, uint256 amount);

    error InvalidPrice(uint256 price);
    error InvalidDailyCap(uint16 dailyCap);
    error MentorInactive(address mentor, uint8 styleId);
    error MentorDailyCap(address mentor, uint32 day, uint16 cap);
    error SelfRequest();
    error RequestNotPending(uint256 id, Status status);
    error NotMentor(uint256 id, address caller);
    error DeadlineNotExpired(uint256 id, uint64 deadline);
    error TransferFailed();

    constructor(address admin, address oracle, address token_) {
        _grantRole(DEFAULT_ADMIN_ROLE, admin);
        _grantRole(ADMIN_ROLE, admin);
        _grantRole(ORACLE_ROLE, oracle);
        token = IERC20(token_);
    }

    /// @notice 멘토가 자기 설정을 바꾼다. 남의 설정은 건드릴 수 없다 — msg.sender 로 고정한다.
    function setConfig(uint8 styleId, uint256 price, uint16 dailyCap, bool active) external {
        if (price < MIN_PRICE || price > MAX_PRICE) revert InvalidPrice(price);
        if (dailyCap < MIN_DAILY_CAP || dailyCap > MAX_DAILY_CAP) revert InvalidDailyCap(dailyCap);

        configs[msg.sender][styleId] = MentorConfig(price, dailyCap, active);
        emit ConfigSet(msg.sender, styleId, price, dailyCap, active);
    }

    /// @notice 멘티가 직접 호출한다. 먼저 CrewToken.approve(이 컨트랙트, price) 가 필요하다.
    ///         가격은 호출 시점의 멘토 설정값을 쓰고 Request 에 박아둔다 — 예치 후 멘토가
    ///         가격을 바꿔도 이미 잠긴 금액은 변하지 않는다.
    /// @return id 컨트랙트가 발급한 요청 번호. Spring 은 Requested 이벤트에서 읽는다.
    function request(address mentor, uint8 styleId) external returns (uint256 id) {
        if (mentor == msg.sender) revert SelfRequest();

        MentorConfig memory c = configs[mentor][styleId];
        if (!c.active) revert MentorInactive(mentor, styleId);

        uint32 day = _today();
        if (received[mentor][day] >= c.dailyCap) revert MentorDailyCap(mentor, day, c.dailyCap);

        id = nextRequestId++;
        uint64 deadline = uint64(block.timestamp) + DEADLINE;

        received[mentor][day] += 1;
        requests[id] = Request(msg.sender, mentor, styleId, c.price, deadline, Status.Requested);

        _pull(msg.sender, c.price);

        emit Requested(id, msg.sender, mentor, styleId, c.price, deadline);
    }

    /// @notice 답변 등록이 확인되면 멘토에게 지급한다. 판정이 오프체인이라 ORACLE_ROLE 이다
    ///         — 기술 스펙 6-8 신뢰 가정 2번.
    function release(uint256 id) external onlyRole(ORACLE_ROLE) {
        Request storage r = requests[id];
        if (r.status != Status.Requested) revert RequestNotPending(id, r.status);

        r.status = Status.Released;
        _push(r.mentor, r.amount);

        emit Released(id, r.mentor, r.amount);
    }

    /// @notice 멘토가 요청을 거절한다. 멘토 본인만 호출할 수 있다 — 접근제어가 없으면
    ///         아무나 남의 요청을 취소시켜 멘토 수입을 막을 수 있다(기술 스펙 2-3 v7 가드 감사 8).
    function decline(uint256 id) external {
        Request storage r = requests[id];
        if (msg.sender != r.mentor) revert NotMentor(id, msg.sender);
        if (r.status != Status.Requested) revert RequestNotPending(id, r.status);

        r.status = Status.Declined;
        _push(r.mentee, r.amount);

        emit Declined(id, r.mentee, r.amount);
    }

    /// @notice 72시간이 지나면 누구나 호출할 수 있다.
    ///
    ///         **permissionless 인 이유**: 컨트랙트는 스스로 시간을 재서 움직이지 않는다.
    ///         운영자만 호출 가능하게 만들면 운영자가 안 눌러줄 때 멘티 토큰이 영구히 잠긴다.
    ///         조건을 revert 로 확실히 걸고 호출은 열어두면, 조건이 안 맞을 때 아무도 성공할 수
    ///         없고 조건이 맞으면 멘티가 직접 회수할 수 있다. 실무에서는 Node 스케줄러가 대신
    ///         누르고, 그게 죽어도 멘티에게 경로가 남는다(기술 스펙 2-3).
    function refund(uint256 id) external {
        Request storage r = requests[id];
        if (r.status != Status.Requested) revert RequestNotPending(id, r.status);
        if (block.timestamp <= r.deadline) revert DeadlineNotExpired(id, r.deadline);

        r.status = Status.Refunded;
        _push(r.mentee, r.amount);

        emit Refunded(id, r.mentee, r.amount);
    }

    /// @notice 요청 전체를 한 번에 조회한다. public mapping 은 struct 를 튜플로 흩어 주므로
    ///         프론트·listener 가 쓰기 불편하다.
    function getRequest(uint256 id) external view returns (Request memory) {
        return requests[id];
    }

    /// @notice 지금 이 멘토가 요청을 더 받을 수 있는지. 프론트가 요청 버튼을 막는 데 쓴다.
    function canRequest(address mentor, uint8 styleId) external view returns (bool) {
        MentorConfig memory c = configs[mentor][styleId];
        return c.active && received[mentor][_today()] < c.dailyCap;
    }

    /// @dev 반환값을 무시하지 않는다. CrewToken 은 revert 하지만 IERC20 구현이 false 만
    ///      돌려주는 경우가 있어, 실패를 조용히 넘기면 상태만 바뀌고 자금이 안 움직인다.
    function _pull(address from, uint256 amount) private {
        if (!token.transferFrom(from, address(this), amount)) revert TransferFailed();
    }

    function _push(address to, uint256 amount) private {
        if (!token.transfer(to, amount)) revert TransferFailed();
    }

    function _today() internal view returns (uint32) {
        return uint32((block.timestamp + 9 hours) / 86400);
    }

    /// @notice KST 기준 일자. CrewToken·SeasonRegistry 와 같은 경계를 쓴다.
    function today() external view returns (uint32) {
        return _today();
    }
}
