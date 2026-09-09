// SPDX-License-Identifier: MIT
pragma solidity 0.8.24;

import {AccessControl} from "@openzeppelin/contracts/access/AccessControl.sol";

/// @title SeasonRegistry
/// @notice 시즌(스타일 x 기간) 단위로 경기 로그의 머클루트와 Elo 계산 규칙 해시를 온체인에 봉인한다.
///         이 컨트랙트가 프로젝트에서 블록체인을 쓰는 이유다(기능명세서 §2).
///
///         투표는 오프체인 PostgreSQL에 append-only로 쌓이고, 시즌이 끝나면 그 구간
///         전체 경기 로그의 머클루트(datasetRoot)와 Elo 파라미터 해시(eloParamsHash),
///         최종 순위 해시(rankingHash)를 이 컨트랙트에 한 번 봉인한다.
///         한 번 봉인된 시즌은 SEALER_ROLE은 물론 ADMIN_ROLE도 고칠 수 없다
///         (require(sealedAt == 0) — 기술 스펙 2-2).
///
///         머클루트 자체를 어떻게 만드는지(리프 인코딩·정렬 페어·홀수 승급)는
///         오프체인(Node.js 서비스)의 책임이며, 이 컨트랙트는 최종 루트값만 저장한다.
///         온체인에서 개별 경기의 포함 증명(inclusion proof)을 검증하지 않는다 —
///         검증은 `/verify` 화면에서 브라우저가 공개 RPC로 직접 재계산해 대조한다.
contract SeasonRegistry is AccessControl {
    /// @notice 파라미터 변경 전반(역할 부여 등)을 담당. 자금 이동에는 관여하지 않는다.
    bytes32 public constant ADMIN_ROLE = keccak256("ADMIN_ROLE");

    /// @notice Node 릴레이어(스케줄러)만 시즌·체크포인트를 봉인할 수 있다.
    bytes32 public constant SEALER_ROLE = keccak256("SEALER_ROLE");

    struct Season {
        uint8 styleId;
        uint32 seasonNo; // 스타일별 순번. 캘린더 라벨이 아니다 — 주기 변경이 온체인 키에 영향을 주지 않는다.
        uint40 startsAt;
        uint40 endsAt;
        uint32 matchCount;
        uint32 workCount;
        bytes32 datasetRoot; // 시즌 전체 경기 로그의 머클루트 — 재계산 검증의 기준값
        bytes32 eloParamsHash; // Elo 파라미터 + 룩업테이블 해시 (elo/lib/elo-params.json 등)
        bytes32 rankingHash; // 최종 순위 결과 해시 (배열 원문 아님)
        bytes32 voterAuditRoot; // 채택 여부 미확정(§9 결정 대기) — 안 쓰면 bytes32(0)
        uint40 sealedAt;
    }

    /// @dev key = keccak256(styleId, seasonNo). seasonKeyOf()로 동일하게 계산할 수 있다.
    mapping(bytes32 => Season) private _seasons;

    /// @dev 일 단위 중간 체크포인트. key = keccak256(styleId, dayDate).
    ///      §9 결정 대기 #1 — 채택 시 매일 00시(KST) 스케줄러가 전일 구간을 봉인한다.
    ///      봉인 전 구간이 조작될 수 있는 창을 최대 24시간으로 줄이는 장치다.
    mapping(bytes32 => bytes32) private _dailyCheckpoints;

    event SeasonSealed(
        bytes32 indexed seasonKey,
        uint8 indexed styleId,
        uint32 seasonNo,
        bytes32 datasetRoot,
        bytes32 eloParamsHash,
        bytes32 rankingHash,
        uint40 sealedAt
    );

    event DailyCheckpointSealed(uint8 indexed styleId, uint32 indexed dayDate, bytes32 dailyRoot, uint40 sealedAt);

    /// @dev 이미 봉인된 시즌을 다시 봉인하려 할 때. ADMIN_ROLE을 포함해 누구도 우회할 수 없다.
    error AlreadySealed(bytes32 seasonKey);

    /// @dev 같은 날짜의 체크포인트를 다시 봉인하려 할 때.
    error AlreadyCheckpointed(uint8 styleId, uint32 dayDate);

    constructor(address admin, address sealer) {
        _grantRole(DEFAULT_ADMIN_ROLE, admin);
        _grantRole(ADMIN_ROLE, admin);
        _setRoleAdmin(SEALER_ROLE, ADMIN_ROLE);
        _grantRole(SEALER_ROLE, sealer);
    }

    /// @notice 시즌 키를 계산한다. `keccak256(styleId, seasonNo)` — 기술 스펙 2-1.
    function seasonKeyOf(uint8 styleId, uint32 seasonNo) public pure returns (bytes32) {
        return keccak256(abi.encodePacked(styleId, seasonNo));
    }

    /// @notice 시즌을 봉인한다. 동일 (styleId, seasonNo)에 대해 단 한 번만 성공한다.
    /// @dev checks-effects: require(sealedAt == 0) 다음 즉시 저장(외부 호출 없음이라 CEI 순서 이슈 없음).
    function sealSeason(
        uint8 styleId,
        uint32 seasonNo,
        uint40 startsAt,
        uint40 endsAt,
        uint32 matchCount,
        uint32 workCount,
        bytes32 datasetRoot,
        bytes32 eloParamsHash,
        bytes32 rankingHash,
        bytes32 voterAuditRoot
    ) external onlyRole(SEALER_ROLE) returns (bytes32 seasonKey) {
        seasonKey = seasonKeyOf(styleId, seasonNo);

        if (_seasons[seasonKey].sealedAt != 0) revert AlreadySealed(seasonKey);

        uint40 sealedAt = uint40(block.timestamp);

        _seasons[seasonKey] = Season({
            styleId: styleId,
            seasonNo: seasonNo,
            startsAt: startsAt,
            endsAt: endsAt,
            matchCount: matchCount,
            workCount: workCount,
            datasetRoot: datasetRoot,
            eloParamsHash: eloParamsHash,
            rankingHash: rankingHash,
            voterAuditRoot: voterAuditRoot,
            sealedAt: sealedAt
        });

        emit SeasonSealed(seasonKey, styleId, seasonNo, datasetRoot, eloParamsHash, rankingHash, sealedAt);
    }

    /// @notice 일 단위 중간 체크포인트를 봉인한다(§9 결정 대기 #1, 채택 시 사용).
    ///         `dayDate`는 Node 스케줄러가 KST 기준 `_today()`로 계산해 넘긴다.
    function sealDailyCheckpoint(uint8 styleId, uint32 dayDate, bytes32 dailyRoot)
        external
        onlyRole(SEALER_ROLE)
        returns (bytes32 checkpointKey)
    {
        checkpointKey = keccak256(abi.encodePacked(styleId, dayDate));

        if (_dailyCheckpoints[checkpointKey] != bytes32(0)) revert AlreadyCheckpointed(styleId, dayDate);

        _dailyCheckpoints[checkpointKey] = dailyRoot;

        emit DailyCheckpointSealed(styleId, dayDate, dailyRoot, uint40(block.timestamp));
    }

    /// @notice 시즌 정보를 조회한다. 아직 봉인되지 않았으면 `sealedAt == 0`인 빈 구조체가 반환된다
    ///         (`/chain/read/season/{styleId}/{seasonNo}`가 이 값을 보고 404 SEASON_NOT_SEALED를 내려준다).
    function getSeason(uint8 styleId, uint32 seasonNo) external view returns (Season memory) {
        return _seasons[seasonKeyOf(styleId, seasonNo)];
    }

    function isSealed(uint8 styleId, uint32 seasonNo) external view returns (bool) {
        return _seasons[seasonKeyOf(styleId, seasonNo)].sealedAt != 0;
    }

    function dailyCheckpointOf(uint8 styleId, uint32 dayDate) external view returns (bytes32) {
        return _dailyCheckpoints[keccak256(abi.encodePacked(styleId, dayDate))];
    }

    /// @notice KST 기준 일자. 스펙 2-7·6-4의 `_today()`와 같은 계산식이다(SmokeTest.today()와 동일).
    ///         온체인·Redis·화면 표시가 전부 이 경계를 공유해야 KST 00~09시 이중 지급/집계 버그가 나지 않는다.
    function today() external view returns (uint32) {
        return uint32((block.timestamp + 9 hours) / 86400);
    }
}
