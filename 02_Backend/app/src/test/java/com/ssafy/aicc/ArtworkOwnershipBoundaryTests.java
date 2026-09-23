package com.ssafy.aicc;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

/**
 * app(Artwork 밖 도메인)이 Artwork 의 엔티티·저장소·AI 클라이언트를 직접 쓰지 않는다(MSA 3c). 작품을 바꾸거나 작품
 * 사실을 읽으려면 Artwork 서비스({@code com.ssafy.aicc.artwork.service}, {@code .generated})를 부른다 — 서비스는
 * Artwork 를 떼어낼 때 내부 API 로 바뀐다. Gradle 경계 검사는 프로젝트 의존만 보므로 패키지 규칙은 여기서 본다.
 */
class ArtworkOwnershipBoundaryTests {

	/**
	 * import·static import·코드 속 전체 이름 어디에 나와도 잡는다(3c 검증 🟠 — 줄 머리 import 만 보면 우회된다).
	 * 허용: service·generated(명령·조회), storage(프로필 사진 저장), web.dto·error(스튜디오 화면이 같은 응답 모양을 쓴다)
	 */
	private static final java.util.regex.Pattern FORBIDDEN = java.util.regex.Pattern.compile(
			"com[.]ssafy[.]aicc[.]artwork[.](domain|repository|client|creator|outbox|cache|internal|remote)[.;]");

	@Test
	void appDoesNotReachIntoArtworkInternals() throws IOException {
		Path root = Path.of("src/main/java");
		List<String> violations;
		try (Stream<Path> files = Files.walk(root)) {
			violations = files.filter(path -> path.toString().endsWith(".java"))
					.flatMap(path -> lines(path).stream()
							.filter(line -> !line.startsWith("package ") && FORBIDDEN.matcher(line).find())
							.map(line -> root.relativize(path) + ": " + line))
					.toList();
		}
		assertThat(violations).isEmpty();
	}

	private static List<String> lines(Path path) {
		try {
			return Files.readAllLines(path, StandardCharsets.UTF_8);
		} catch (IOException exception) {
			throw new IllegalStateException(exception);
		}
	}
}
