// SPDX-License-Identifier: MIT
pragma solidity 0.8.24;

/// @title SmokeTest
/// @notice 환경 구축 검증용 최소 컨트랙트. 실제 서비스 로직은 없다.
///         본 컨트랙트 4종을 만들기 전에 아래 세 가지가 되는지 확인하는 목적이다.
///           1) 컴파일·배포·호출이 되는가
///           2) 이벤트가 발생하고 구독할 수 있는가        (listener 전제)
///           3) block.timestamp 기반 시간을 다룰 수 있는가 (에스크로 72시간 전제)
contract SmokeTest {
    /// @dev 스펙 2-9 상태 가드 감사 표와 같은 패턴. 같은 id 로 두 번 호출되면 revert 한다.
    mapping(uint256 => bool) public used;

    event Pinged(address indexed sender, uint256 indexed id, uint256 value, uint64 at);

    error IdAlreadyUsed(uint256 id);

    function ping(uint256 id, uint256 value) external {
        // 상태 가드: 외부에서 받은 id 를 그대로 쓰는 함수는 반드시 소진 검사를 둔다.
        if (used[id]) revert IdAlreadyUsed(id);
        used[id] = true;

        emit Pinged(msg.sender, id, value, uint64(block.timestamp));
    }

    /// @notice KST 기준 일자. 스펙 2-7 의 _today() 와 같은 계산식이다.
    function today() external view returns (uint32) {
        return uint32((block.timestamp + 9 hours) / 86400);
    }
}
