package com.ssafy.aicc.artwork.storage;

import static org.assertj.core.api.Assertions.assertThat;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.Optional;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.Test;

/**
 * 파생 이미지 생성.
 *
 * <p>Docker 없이 도는 순수 단위 테스트다 — 이 클래스는 저장소도 DB 도 건드리지 않는다.
 */
class ArtworkImageDerivativeFactoryTest {

	private final ArtworkImageDerivativeFactory factory = new ArtworkImageDerivativeFactory();

	@Test
	void shrinksTheLongestSideAndKeepsTheRatio() throws Exception {
		byte[] original = png(2048, 1024);

		var derivatives = factory.create(original, 1L).orElseThrow();

		BufferedImage thumb = decode(derivatives.thumb());
		assertThat(thumb.getWidth()).isEqualTo(ArtworkImageDerivativeFactory.THUMB_LONGEST_SIDE);
		assertThat(thumb.getHeight()).isEqualTo(256);

		BufferedImage medium = decode(derivatives.medium());
		assertThat(medium.getWidth()).isEqualTo(ArtworkImageDerivativeFactory.MEDIUM_LONGEST_SIDE);
		assertThat(medium.getHeight()).isEqualTo(512);
	}

	/** 늘려 봐야 화질은 그대로이고 바이트만 커진다. */
	@Test
	void doesNotEnlargeAnImageSmallerThanTheTarget() throws Exception {
		byte[] original = png(1024, 1024);

		var derivatives = factory.create(original, 1L).orElseThrow();

		assertThat(decode(derivatives.medium()).getWidth()).isEqualTo(1024);
		assertThat(decode(derivatives.thumb()).getWidth())
				.isEqualTo(ArtworkImageDerivativeFactory.THUMB_LONGEST_SIDE);
	}

	/**
	 * 이 작업을 하는 이유다. <b>무엇을 올리든 화면이 받는 양에 상한이 있어야 한다.</b>
	 *
	 * <p>입력은 잡음이다 — JPEG 에게 가장 불리한 그림이라 여기서 지키는 상한은 실제 작품에서는
	 * 훨씬 여유롭게 지켜진다(2026-09-21 실측: 잡음 2048² 기준 썸네일 184KB · 중간본 743KB).
	 * 원본 대비 비율로 재지 않는 것은 원본이 압축이 잘 되는 그림이면 비율이 무의미해지기 때문이다.
	 *
	 * <p>업로드 상한이 10MB 이고 갤러리 한 쪽이 20장이므로, 이 상한이 곧 「한 쪽에서 200MB 를
	 * 받는 일은 없다」는 보장이다.
	 */
	@Test
	void keepsDerivativesUnderAPredictableSizeEvenForTheWorstInput() throws Exception {
		byte[] original = noisePng(2048, 2048);

		var derivatives = factory.create(original, 1L).orElseThrow();

		assertThat(derivatives.thumb().length).isLessThan(300 * 1024);
		assertThat(derivatives.medium().length).isLessThan(1024 * 1024);
		assertThat(derivatives.thumb().length).isLessThan(derivatives.medium().length);
	}

	/**
	 * 읽을 수 없는 바이트는 예외가 아니라 빈 값이다.
	 *
	 * <p>그림은 이미 저장소에 올라가 있다. 썸네일을 못 만들었다고 등록을 거부하면 사용자가 잃는
	 * 것이 더 크다 — WebP 업로드가 실제로 여기 걸린다(JDK 에 WebP reader 가 없다).
	 */
	@Test
	void returnsEmptyInsteadOfThrowingWhenTheImageCannotBeRead() {
		Optional<ArtworkImageDerivativeFactory.Derivatives> derivatives =
				factory.create("not an image".getBytes(), 1L);

		assertThat(derivatives).isEmpty();
	}

	/** 투명한 PNG 를 JPEG 로 옮기면 알파가 사라진다. 그 자리가 검게 나오면 안 된다. */
	@Test
	void flattensTransparencyOntoWhite() throws Exception {
		BufferedImage transparent = new BufferedImage(1024, 1024, BufferedImage.TYPE_INT_ARGB);
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		ImageIO.write(transparent, "png", out);

		var derivatives = factory.create(out.toByteArray(), 1L).orElseThrow();

		Color corner = new Color(decode(derivatives.thumb()).getRGB(0, 0));
		assertThat(corner.getRed()).isGreaterThan(200);
		assertThat(corner.getGreen()).isGreaterThan(200);
		assertThat(corner.getBlue()).isGreaterThan(200);
	}

	private static BufferedImage decode(byte[] bytes) throws Exception {
		return ImageIO.read(new ByteArrayInputStream(bytes));
	}

	private static byte[] png(int width, int height) throws Exception {
		BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
		ByteArrayOutputStream output = new ByteArrayOutputStream();
		ImageIO.write(image, "png", output);
		return output.toByteArray();
	}

	/** JPEG 에게 가장 불리한 입력. 단색 PNG 는 거의 완전히 압축돼 상한 검증에 쓸 수 없다. */
	private static byte[] noisePng(int width, int height) throws Exception {
		BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
		Graphics2D graphics = image.createGraphics();
		java.util.Random random = new java.util.Random(42);
		for (int x = 0; x < width; x += 4) {
			for (int y = 0; y < height; y += 4) {
				graphics.setColor(new Color(random.nextInt(0xFFFFFF)));
				graphics.fillRect(x, y, 4, 4);
			}
		}
		graphics.dispose();
		ByteArrayOutputStream output = new ByteArrayOutputStream();
		ImageIO.write(image, "png", output);
		return output.toByteArray();
	}
}
