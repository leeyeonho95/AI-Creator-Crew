// SPDX-License-Identifier: MIT
pragma solidity 0.8.24;

import {AccessControl} from "@openzeppelin/contracts/access/AccessControl.sol";

/// @title WorkRegistry
/// @notice 작품(이미지)의 "지문"을 온체인에 기록한다 — 누가, 언제, 무엇을 등록했는지를
///         위변조 불가능하게 증명하고 동일 파일의 재등록을 막는다(기술 스펙 2-2, WRK-03).
///         화면 26 공개 포트폴리오의 근거가 이 컨트랙트다.
///
///         이미지 원본은 오프체인(MinIO)에 저장하고, 이 컨트랙트에는 해시와 최소한의
///         메타데이터만 남긴다. 유해성·스타일 판정을 통과한 작품만 등록 대상이며,
///         그 판정은 오프체인(Spring)에서 하고 이 컨트랙트는 결과만 받아 기록한다.
///
///         register()는 사용자가 직접 호출하지 않는다 — ORACLE_ROLE(Node 릴레이어)만
///         호출한다. "이 창작자가 실제로 이 작품을 만들었다"는 판정 자체는 오프체인
///         검수 로그(moderation_logs)에서 오며, 이 컨트랙트는 그 결과를 사후에
///         고칠 수 없게 봉인하는 역할만 한다 — SeasonRegistry와 같은 신뢰 구조다.
contract WorkRegistry is AccessControl {
    /// @notice 역할 부여 등 파라미터 변경 전반을 담당. register()를 직접 호출할 수 없다.
    bytes32 public constant ADMIN_ROLE = keccak256("ADMIN_ROLE");

    /// @notice Node 릴레이어만 작품을 등록할 수 있다. 사용자가 직접 호출하는 함수가 아니다.
    bytes32 public constant ORACLE_ROLE = keccak256("ORACLE_ROLE");

    /// @dev 생성 경로 구분 — 프롬프트 신뢰도가 다른 두 소스를 구분해야 안목 게임(화면 09)
    ///      문항 품질이 유지된다(기술 스펙 2-2).
    ///      Generated = 스튜디오 생성(서버가 프롬프트를 보증), Uploaded = 자진 신고 업로드.
    enum Origin {
        Generated,
        Uploaded
    }

    struct Work {
        uint8 styleId;
        bytes32 contentHash;
        bytes32 metadataHash;
        Origin origin;
        address creatorAddress;
        string metadataURI;
        uint40 timestamp;
    }

    /// @dev 온체인 workId는 오프체인 works.work_id와 다른 별도 채번이다. 등록 후
    ///      반환값을 오프체인 works.onchain_work_id에 저장하는 건 호출자(Spring) 책임이다.
    uint256 private _nextWorkId = 1;

    mapping(uint256 => Work) private _works;

    /// @dev contentHash → workId. 0은 "미등록"을 의미한다(workId는 1부터 시작).
    ///      WRK-03: 동일 파일 재등록을 막는 기준이 이 매핑이다.
    mapping(bytes32 => uint256) private _workIdByContentHash;

    event WorkRegistered(
        uint256 indexed workId,
        uint8 indexed styleId,
        address indexed creatorAddress,
        bytes32 contentHash,
        bytes32 metadataHash,
        Origin origin,
        string metadataURI,
        uint40 timestamp
    );

    /// @dev 이미 등록된 contentHash로 다시 등록을 시도할 때(WRK-03).
    error DuplicateContent(bytes32 contentHash, uint256 existingWorkId);

    /// @dev contentHash가 비어 있다 — 이대로 등록되면 "지문"이 성립하지 않는다.
    error EmptyContentHash();

    /// @dev metadataHash가 비어 있다 — 프롬프트가 판매 상품(−80 T)이라 무결성 근거가 필요하다.
    error EmptyMetadataHash();

    /// @dev 창작자 주소가 0이면 "누가 등록했는지"를 증명할 수 없다.
    error InvalidCreatorAddress();

    /// @dev oracle을 address(0)로 배포하면 아무도 등록할 수 없는 상태로 배포된다.
    error InvalidOracle();

    constructor(address admin, address oracle) {
        if (oracle == address(0)) revert InvalidOracle();

        _grantRole(DEFAULT_ADMIN_ROLE, admin);
        _grantRole(ADMIN_ROLE, admin);
        _setRoleAdmin(ORACLE_ROLE, ADMIN_ROLE);
        _grantRole(ORACLE_ROLE, oracle);
    }

    /// @notice 작품 지문을 등록한다. 동일 contentHash는 단 한 번만 성공한다.
    /// @dev checks-effects: 검증 → 저장 → 이벤트 (외부 호출 없음, CEI 순서 이슈 없음).
    ///      timestamp는 인자로 받지 않고 컨트랙트가 block.timestamp로 채운다 — 호출자가
    ///      과거 시각을 위조할 수 없게 한다(SeasonRegistry.sealedAt과 동일 원칙).
    function register(
        uint8 styleId,
        bytes32 contentHash,
        bytes32 metadataHash,
        Origin origin,
        address creatorAddress,
        string calldata metadataURI
    ) external onlyRole(ORACLE_ROLE) returns (uint256 workId) {
        if (contentHash == bytes32(0)) revert EmptyContentHash();
        if (metadataHash == bytes32(0)) revert EmptyMetadataHash();
        if (creatorAddress == address(0)) revert InvalidCreatorAddress();

        uint256 existing = _workIdByContentHash[contentHash];
        if (existing != 0) revert DuplicateContent(contentHash, existing);

        workId = _nextWorkId++;
        uint40 ts = uint40(block.timestamp);

        _works[workId] = Work({
            styleId: styleId,
            contentHash: contentHash,
            metadataHash: metadataHash,
            origin: origin,
            creatorAddress: creatorAddress,
            metadataURI: metadataURI,
            timestamp: ts
        });
        _workIdByContentHash[contentHash] = workId;

        emit WorkRegistered(workId, styleId, creatorAddress, contentHash, metadataHash, origin, metadataURI, ts);
    }

    /// @notice workId로 작품 지문을 조회한다. 미등록 workId는 모든 필드가 0/빈 값인
    ///         빈 구조체를 반환한다(sealedAt이 없으므로 timestamp == 0으로 판별한다).
    function getWork(uint256 workId) external view returns (Work memory) {
        return _works[workId];
    }

    /// @notice 이 contentHash가 이미 등록되어 있는지 확인한다(등록 전 사전 체크용).
    function isRegistered(bytes32 contentHash) external view returns (bool) {
        return _workIdByContentHash[contentHash] != 0;
    }

    /// @notice contentHash에 대응하는 workId를 조회한다. 미등록이면 0을 반환한다.
    function workIdOf(bytes32 contentHash) external view returns (uint256) {
        return _workIdByContentHash[contentHash];
    }

    /// @notice 지금까지 등록된 작품 수(다음에 발급될 workId - 1).
    function totalWorks() external view returns (uint256) {
        return _nextWorkId - 1;
    }
}
