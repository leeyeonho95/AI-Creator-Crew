package com.ssafy.aicc.artwork.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.ssafy.aicc.artwork.domain.Artwork;

import jakarta.persistence.LockModeType;

public interface ArtworkRepository extends JpaRepository<Artwork, Long> {

	boolean existsByImageObjectKey(String imageObjectKey);

	Optional<Artwork> findByImageObjectKey(String imageObjectKey);

	Optional<Artwork> findByCreatorIdAndImageSha256Hash(Long creatorId, String imageSha256Hash);

	/**
	 * 소유자 확인 없이 잠근다. 업로드 완료·AI 분석처럼 이미 소유권을 확인한 흐름이 쓴다.
	 */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select artwork from Artwork artwork where artwork.id = :artworkId")
	Optional<Artwork> findByIdForUpdate(@Param("artworkId") Long artworkId);

	/**
	 * 소유자까지 조건에 넣고 잠근다. 숨김·재공개처럼 본인 작품만 건드려야 하는 흐름이 쓴다.
	 *
	 * <p>조회와 소유권 검사를 한 문장으로 합치는 것이 핵심이다. 먼저 찾고 뒤에서
	 * creatorId 를 비교하면, 그 사이에 소유자가 바뀌는 경쟁이 생긴다.
	 * 없으면 빈 값이 돌아오고 호출부가 RESOURCE_NOT_FOUND 로 바꾼다 —
	 * 남의 작품인지 없는 작품인지 구분해주지 않는다(존재 여부가 새지 않게).
	 *
	 * <p>035822c 에서 들어왔다가 dev 머지 과정에서 사라졌다. 호출부
	 * (MyArtworkService.changeHidden)는 그대로 남아 컴파일이 깨졌다.
	 * 같은 머지가 import 도 두 벌로 남겨 두었기에 함께 정리한다.
	 */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select artwork from Artwork artwork where artwork.id = :artworkId and artwork.creatorId = :creatorId")
	Optional<Artwork> findOwnedByIdForUpdate(
			@Param("artworkId") long artworkId,
			@Param("creatorId") long creatorId
	);
}
