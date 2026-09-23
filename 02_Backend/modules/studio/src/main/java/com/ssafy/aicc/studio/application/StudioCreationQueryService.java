package com.ssafy.aicc.studio.application;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Service;

/**
 * 내가 만든 그림 목록(프론트 `useCreations`).
 *
 * <p>생성은 서버에서 도는데 <b>만든 것을 다시 볼 방법이 없었다.</b> 폴링
 * ({@link StudioJobQueryService})은 진행 중인 잡 하나만 본다.
 */
@Service
public class StudioCreationQueryService {

	/**
	 * 한 번에 내보내는 상한.
	 *
	 * <p>화면 스키마가 배열 하나라 커서를 실을 자리가 없다. 상한이 없으면 오래 쓴 사용자에게
	 * presigned URL 을 수백 개 만들게 되고, 그 비용이 전부 이 요청 한 번에 몰린다.
	 */
	private static final int MAX_ITEMS = 100;

	/**
	 * 날짜 경계. 투표의 「오늘」(`PlayService.REWARD_ZONE`)과 같은 KST 자정이다.
	 * 한 화면 안에서 어제 만든 그림과 오늘 받은 토큰의 기준일이 다르면 설명할 방법이 없다.
	 */
	private static final ZoneId ZONE = ZoneId.of("Asia/Seoul");

	private final StudioCreationQuery creationQuery;
	private final GeneratedArtworkStatePort artworkStates;
	private final GeneratedImageUrlPort imageUrlPort;
	private final Clock clock;

	public StudioCreationQueryService(
			StudioCreationQuery creationQuery,
			GeneratedArtworkStatePort artworkStates,
			GeneratedImageUrlPort imageUrlPort,
			Clock clock
	) {
		this.creationQuery = creationQuery;
		this.artworkStates = artworkStates;
		this.imageUrlPort = imageUrlPort;
		this.clock = clock;
	}

	/**
	 * <b>오늘(KST) 만든 것만</b> 준다. 화면이 「오늘 만든 것」으로 쓰고
	 * (`features/studio/api/mutations.ts` 의 `useCreations`), 명세도 같은 말을 한다.
	 * 전부 돌려주면 스튜디오 화면이 지난달 습작으로 가득 찬다.
	 *
	 * <p>없으면 빈 목록이다. 404 가 아니다 — 「아직 만든 것이 없다」는 정상 상태다.
	 *
	 * <p>작품이 철회됐거나 유해 판정으로 내려갔거나 지워졌으면 뺀다(목록에서 눌렀을 때 열리지 않는다). 분석 중인
	 * 작품은 넣는다 — 화면은 그림이 나오자마자 「올리기」로 넘어가는데 분석은 수십 초 걸린다.
	 *
	 * <p><b>트랜잭션을 걸지 않는다.</b> 작품 상태를 원격으로 묻는 동안 DB 커넥션을 쥐지 않는다.
	 */
	public List<StudioCreationView> mine(long userId) {
		Instant from = LocalDate.ofInstant(clock.instant(), ZONE).atStartOfDay(ZONE).toInstant();
		List<StudioCreationQuery.StudioCreationRow> rows = creationQuery.findMine(userId, from, MAX_ITEMS);
		if (rows.isEmpty()) {
			return List.of();
		}
		Map<Long, GeneratedArtworkStatePort.ArtworkState> states = artworkStates.find(
				rows.stream().map(StudioCreationQuery.StudioCreationRow::artworkId).distinct().toList());
		return rows.stream()
				.filter(row -> states.containsKey(row.artworkId()) && states.get(row.artworkId()).listed())
				.map(row -> toView(row, states.get(row.artworkId())))
				.toList();
	}

	private StudioCreationView toView(
			StudioCreationQuery.StudioCreationRow row, GeneratedArtworkStatePort.ArtworkState state) {
		return new StudioCreationView(
				String.valueOf(row.artworkId()),
				imageUrlPort.mediumUrl(row.outputKey()),
				// 워커가 치수를 안 준 옛 잡이 있을 수 있다. 화면은 비율 계산에만 쓰므로 0 으로 둔다
				row.width() == null ? 0 : row.width(),
				row.height() == null ? 0 : row.height(),
				row.prompt(),
				row.modelName(),
				row.createdAt(),
				!state.hidden());
	}
}
