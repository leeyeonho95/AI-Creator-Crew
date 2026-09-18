package com.ssafy.aicc.artwork.storage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.Test;

import com.ssafy.aicc.common.error.BusinessException;

class ArtworkImageInspectorTest {

	private final ArtworkImageInspector inspector = new ArtworkImageInspector();

	@Test
	void acceptsSupportedImageMeetingSizePolicy() throws Exception {
		byte[] image = png(1024, 1200);

		var inspected = inspector.inspect(image, "image/png");

		assertThat(inspected.contentType()).isEqualTo("image/png");
		assertThat(inspected.width()).isEqualTo(1024);
		assertThat(inspected.height()).isEqualTo(1200);
		assertThat(inspected.sizeBytes()).isEqualTo(image.length);
		assertThat(inspected.sha256()).hasSize(64);
	}

	@Test
	void rejectsImageWhoseShortSideIsBelow1024() throws Exception {
		assertThatThrownBy(() -> inspector.inspect(png(1023, 1200), "image/png"))
				.isInstanceOf(BusinessException.class)
				.hasMessage("이미지의 짧은 변은 1024px 이상이어야 합니다.");
	}

	@Test
	void rejectsContentTypeThatDoesNotMatchImageBytes() throws Exception {
		assertThatThrownBy(() -> inspector.inspect(png(1024, 1024), "image/jpeg"))
				.isInstanceOf(BusinessException.class)
				.hasMessage("올바른 이미지 파일이 아닙니다.");
	}

	private byte[] png(int width, int height) throws Exception {
		BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
		ByteArrayOutputStream output = new ByteArrayOutputStream();
		ImageIO.write(image, "png", output);
		return output.toByteArray();
	}
}
