package com.ssafy.aicc;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

/**
 * Studio 코드(모듈과 studio-service)가 Artwork·Identity·Blockchain·Evaluation 의 Java 코드와 표를 직접 쓰지 않는다
 * (MSA 5단계 완료 조건). Java 의존은 Gradle 경계 검사가 막고(모듈 의존이 {@code shared:common} 뿐), 여기서는 SQL 문자열에
 * 남의 표 이름이 나오는지와 코드 속 전체 이름을 본다.
 */
class StudioOwnershipBoundaryTests {

	private static final List<Path> ROOTS = List.of(
			Path.of("../modules/studio/src/main/java"),
			Path.of("../services/studio-service/src/main/java"));

	private static final Pattern FOREIGN_CODE = Pattern.compile(
			"com[.]ssafy[.]aicc[.](artwork|identity|blockchain|evaluation|admin|mentoring|userprofile)[.]");

	/** Studio 소유가 아닌 표. 단어 경계로 본다(예: {@code artwork_id} 열 이름은 잡지 않는다) */
	private static final Pattern FOREIGN_TABLE = Pattern.compile(
			"(?i)\\b(FROM|JOIN|INTO|UPDATE)\\s+(\\w+[.])?(artworks|artwork_tags|artwork_generation_metadata|tags|users"
					+ "|user_profiles|auth_identities|artwork_ratings|votes|play_sessions|game_sessions"
					+ "|ai_analysis_jobs|user_sanctions|mentoring_\\w+|prompt_unlocks)\\b");

	@Test
	void studioCodeStaysInsideItsOwnModuleAndTables() throws IOException {
		List<String> violations = new java.util.ArrayList<>();
		for (Path root : ROOTS) {
			try (Stream<Path> files = Files.walk(root)) {
				files.filter(path -> path.toString().endsWith(".java"))
						.forEach(path -> lines(path).stream()
								.filter(line -> FOREIGN_CODE.matcher(line).find() || FOREIGN_TABLE.matcher(line).find())
								.map(line -> path + ": " + line.strip())
								.forEach(violations::add));
			}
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
