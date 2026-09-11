// SPDX-License-Identifier: MIT
pragma solidity 0.8.24;

import {IERC20} from "@openzeppelin/contracts/token/ERC20/IERC20.sol";
import {AccessControl} from "@openzeppelin/contracts/access/AccessControl.sol";

/// @title PaidUnlock
/// @notice 프롬프트 열람권 구매(구 -164, S15P21A302-156 하위 작업으로 축소 통합). 창작자가
///         고정가를 등록하면 다른 유저가 CrewToken으로 사서 즉시 열람권을 얻는다. 전액
///         창작자 지급 — 플랫폼 수수료(feeBps)는 v8 스펙에서 삭제됐다.
///
///         CrewToken.spend()와 분리한 이유(기술 스펙 §2-4): spend()는 플랫폼이 원가를 쓰는
///         단방향 소비(소각)이고, 여기는 다른 유저(창작자)에게 흘러가는 이전이다. 자금 흐름의
///         방향과 수신자 수가 달라 같은 함수로 묶을 수 없다.
///
///         트러스트리스 전달은 하지 않는다 — 그리고 그걸 코드에도 명시한다. 프롬프트 본문은
///         오프체인이므로 결제는 온체인이지만, 본문 접근 허가는 백엔드(Spring) 판단이다. 이
///         컨트랙트가 보장하는 범위는 "누가 얼마를 내고 무엇을 샀는지"까지다.
contract PaidUnlock is AccessControl {
    bytes32 public constant ADMIN_ROLE = keccak256("ADMIN_ROLE");

    /// @notice 결제에 쓰는 CrewToken. 배포 후 바뀌지 않는다.
    IERC20 public immutable token;

    struct Listing {
        address creator;
        uint256 price; // CREW, 18 decimals
    }

    /// @dev workId => 등록 정보. creator == address(0)이면 미등록.
    mapping(uint256 => Listing) public prompts;

    /// @dev workId => buyer => 열람권 보유 여부.
    mapping(uint256 => mapping(address => bool)) public hasAccess;

    event PromptListed(uint256 indexed workId, address indexed creator, uint256 price);
    event PromptPurchased(uint256 indexed workId, address indexed buyer, address indexed creator, uint256 price);

    /// @dev 이미 등록된 workId를 다시 등록하려 할 때. 가격 변경은 13일 범위 밖이다.
    error AlreadyListed(uint256 workId);

    /// @dev 등록되지 않은 workId를 구매하려 할 때.
    error NotListed(uint256 workId);

    /// @dev 같은 buyer가 같은 workId를 중복 구매하려 할 때.
    error AlreadyPurchased(uint256 workId, address buyer);

    /// @dev price를 0으로 등록하려 할 때 — 등록 여부 판별(creator != address(0))과 무료 열람이
    ///      뒤섞이지 않게 막는다.
    error InvalidPrice();

    /// @dev token 주소를 address(0)로 배포하려 할 때.
    error InvalidToken();

    constructor(address admin, address tokenAddress) {
        if (tokenAddress == address(0)) revert InvalidToken();

        _grantRole(DEFAULT_ADMIN_ROLE, admin);
        _grantRole(ADMIN_ROLE, admin);
        token = IERC20(tokenAddress);
    }

    /// @notice 창작자가 프롬프트 열람 고정가를 등록한다(기획 3-f "등록하는 사람이 고정 가격으로
    ///         설정"). 호출자 본인이 creator로 기록된다 — 대리 등록은 지원하지 않는다.
    function listPrompt(uint256 workId, uint256 price) external {
        if (prompts[workId].creator != address(0)) revert AlreadyListed(workId);
        if (price == 0) revert InvalidPrice();

        prompts[workId] = Listing({creator: msg.sender, price: price});
        emit PromptListed(workId, msg.sender, price);
    }

    /// @notice 프롬프트 열람권을 구매한다. 구매 전 buyer가 이 컨트랙트에 `approve`를 먼저 해야
    ///         한다(표준 ERC-20 2단계 승인). 전액 창작자에게 즉시 이전된다.
    function purchase(uint256 workId) external {
        Listing memory listing = prompts[workId];
        if (listing.creator == address(0)) revert NotListed(workId);
        if (hasAccess[workId][msg.sender]) revert AlreadyPurchased(workId, msg.sender);

        // checks-effects-interactions: 외부 호출(transferFrom) 전에 상태를 먼저 확정한다.
        hasAccess[workId][msg.sender] = true;

        bool ok = token.transferFrom(msg.sender, listing.creator, listing.price);
        require(ok, "TRANSFER_FAILED");

        emit PromptPurchased(workId, msg.sender, listing.creator, listing.price);
    }
}
