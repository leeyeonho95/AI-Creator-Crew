package com.ssafy.aicc.artwork.storage;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.Iterator;
import java.util.Optional;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.MemoryCacheImageOutputStream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * 원본에서 화면용 파생 이미지를 만든다.
 *
 * <p><b>왜 필요한가.</b> 모든 화면이 원본 Presigned GET 하나를 쓰고 있었다. 업로드 상한이 10MB 이고
 * 갤러리 한 쪽이 20장이라 최악의 경우 한 쪽에서 200MB 를 받는다. 투표는 한 세션이 20쌍, 곧 40장이다.
 *
 * <p><b>형식은 JPEG 다.</b> 설계 논의에서는 WebP 가 나왔지만 JDK 의 {@code ImageIO} 에는 WebP
 * <i>writer</i> 가 없다. 쓰려면 네이티브 라이브러리를 Docker 이미지에 넣어야 하고, 그 위험에 비해
 * 얻는 것이 작다 — 줄어드는 양의 대부분은 <b>크기를 줄이는 데서</b> 오지 형식에서 오지 않는다
 * (10MB PNG → 1024px JPEG 는 대략 200KB 다). 나중에 바꾸더라도 저장하는 것은 objectKey 라
 * 컬럼은 그대로 두고 인코더와 content type 만 갈면 된다.
 *
 * <p><b>확대하지 않는다.</b> 원본이 목표보다 작으면 크기는 두고 다시 인코딩만 한다. 늘려 봐야
 * 화질은 그대로이고 바이트만 커진다.
 *
 * <p><b>실패는 던지지 않는다.</b> 그림은 이미 저장소에 올라가 있다. 썸네일을 못 만들었다고 등록을
 * 거부하면 사용자가 잃는 것이 더 크다. 비어 있으면 읽는 쪽이 원본으로 떨어진다.
 */
@Component
public class ArtworkImageDerivativeFactory {

	private static final Logger log = LoggerFactory.getLogger(ArtworkImageDerivativeFactory.class);

	/** 격자 화면. 갤러리·내 작품·랭킹·프로필 최근 작품. */
	public static final int THUMB_LONGEST_SIDE = 512;

	/** 한 장을 크게 보는 화면. 작품 상세·투표 비교·검수. */
	public static final int MEDIUM_LONGEST_SIDE = 1024;

	public static final String CONTENT_TYPE = "image/jpeg";

	/**
	 * 화질. 0.82 는 격자에서 열화가 보이지 않으면서 크기가 충분히 주는 값이다.
	 * 더 올리면 이 작업을 하는 이유가 사라지고, 더 내리면 그림 평가용으로 못 쓴다.
	 */
	private static final float QUALITY = 0.82f;

	/**
	 * 원본 바이트에서 두 파생본을 만든다.
	 *
	 * <p>디코딩은 한 번만 한다. 두 번 읽으면 큰 이미지에서 그만큼 더 걸린다.
	 *
	 * @return 만들지 못했으면 {@link Optional#empty()}. 부르는 쪽은 원본을 그대로 쓴다
	 */
	public Optional<Derivatives> create(byte[] original, long artworkId) {
		BufferedImage source;
		try {
			source = ImageIO.read(new ByteArrayInputStream(original));
		} catch (Exception exception) {
			log.warn("Could not decode artwork image for derivatives. artworkId={}", artworkId, exception);
			return Optional.empty();
		}
		if (source == null) {
			// WebP 업로드가 여기 걸린다. JDK 에 WebP reader 가 없다.
			log.warn("No ImageIO reader for artwork image. artworkId={}", artworkId);
			return Optional.empty();
		}
		try {
			return Optional.of(new Derivatives(
					encode(scale(source, THUMB_LONGEST_SIDE)),
					encode(scale(source, MEDIUM_LONGEST_SIDE))));
		} catch (Exception exception) {
			log.warn("Could not encode artwork derivatives. artworkId={}", artworkId, exception);
			return Optional.empty();
		}
	}

	/**
	 * 긴 변을 {@code longestSide} 에 맞춘다. 비율은 유지한다.
	 *
	 * <p>결과를 {@code TYPE_INT_RGB} 로 만드는 것은 <b>JPEG 에 알파가 없기 때문</b>이다. 투명한 PNG 를
	 * 그대로 넘기면 투명한 자리가 검게 나온다. 흰색을 먼저 깔아 그 자리를 채운다.
	 */
	private static BufferedImage scale(BufferedImage source, int longestSide) {
		int width = source.getWidth();
		int height = source.getHeight();
		int longest = Math.max(width, height);
		if (longest > longestSide) {
			double ratio = (double) longestSide / longest;
			width = Math.max(1, (int) Math.round(width * ratio));
			height = Math.max(1, (int) Math.round(height * ratio));
		}

		BufferedImage target = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
		Graphics2D graphics = target.createGraphics();
		try {
			graphics.setRenderingHint(
					RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
			graphics.setRenderingHint(
					RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
			graphics.setColor(java.awt.Color.WHITE);
			graphics.fillRect(0, 0, width, height);
			graphics.drawImage(source, 0, 0, width, height, null);
		} finally {
			graphics.dispose();
		}
		return target;
	}

	private static byte[] encode(BufferedImage image) throws java.io.IOException {
		Iterator<ImageWriter> writers = ImageIO.getImageWritersByMIMEType(CONTENT_TYPE);
		if (!writers.hasNext()) {
			throw new IllegalStateException("no JPEG writer available");
		}
		ImageWriter writer = writers.next();
		ByteArrayOutputStream output = new ByteArrayOutputStream();
		try (MemoryCacheImageOutputStream stream = new MemoryCacheImageOutputStream(output)) {
			writer.setOutput(stream);
			ImageWriteParam params = writer.getDefaultWriteParam();
			if (params.canWriteCompressed()) {
				params.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
				params.setCompressionQuality(QUALITY);
			}
			writer.write(null, new IIOImage(image, null, null), params);
		} finally {
			writer.dispose();
		}
		return output.toByteArray();
	}

	public record Derivatives(byte[] thumb, byte[] medium) {
	}
}
