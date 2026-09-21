package com.ssafy.aicc.artwork.storage;

import java.io.ByteArrayInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Set;

import org.springframework.stereotype.Component;

import com.drew.imaging.ImageMetadataReader;
import com.drew.imaging.ImageProcessingException;
import com.drew.metadata.Metadata;
import com.drew.metadata.jpeg.JpegDirectory;
import com.drew.metadata.png.PngDirectory;
import com.drew.metadata.webp.WebpDirectory;
import com.ssafy.aicc.artwork.error.ArtworkErrorCode;
import com.ssafy.aicc.artwork.service.EthereumKeccak256;
import com.ssafy.aicc.common.error.BusinessException;

@Component
public class ArtworkImageInspector {

	public static final long MAXIMUM_BYTES = 10L * 1024 * 1024;
	public static final int MINIMUM_SIDE = 1024;
	public static final Set<String> SUPPORTED_CONTENT_TYPES = Set.of("image/png", "image/jpeg", "image/webp");

	public InspectedImage inspect(byte[] bytes, String storedContentType) {
		if (bytes.length == 0 || bytes.length > MAXIMUM_BYTES) {
			throw new BusinessException(ArtworkErrorCode.FILE_TOO_LARGE);
		}
		String normalizedContentType = normalizeContentType(storedContentType);
		if (!SUPPORTED_CONTENT_TYPES.contains(normalizedContentType)) {
			throw new BusinessException(ArtworkErrorCode.UNSUPPORTED_IMAGE_TYPE);
		}

		try {
			Metadata metadata = ImageMetadataReader.readMetadata(new ByteArrayInputStream(bytes));
			Dimensions dimensions = dimensions(metadata, normalizedContentType);
			if (Math.min(dimensions.width(), dimensions.height()) < MINIMUM_SIDE) {
				throw new BusinessException(ArtworkErrorCode.IMAGE_TOO_SMALL);
			}
			return new InspectedImage(
					normalizedContentType,
					bytes.length,
					dimensions.width(),
					dimensions.height(),
					sha256(bytes),
					EthereumKeccak256.hash(bytes)
			);
		} catch (ImageProcessingException | java.io.IOException | com.drew.metadata.MetadataException exception) {
			throw new BusinessException(ArtworkErrorCode.INVALID_IMAGE);
		}
	}

	private Dimensions dimensions(Metadata metadata, String contentType) throws com.drew.metadata.MetadataException {
		return switch (contentType) {
			case "image/jpeg" -> {
				JpegDirectory directory = metadata.getFirstDirectoryOfType(JpegDirectory.class);
				if (directory == null) throw new BusinessException(ArtworkErrorCode.INVALID_IMAGE);
				yield new Dimensions(directory.getImageWidth(), directory.getImageHeight());
			}
			case "image/png" -> {
				PngDirectory directory = metadata.getFirstDirectoryOfType(PngDirectory.class);
				if (directory == null) throw new BusinessException(ArtworkErrorCode.INVALID_IMAGE);
				yield new Dimensions(directory.getInt(PngDirectory.TAG_IMAGE_WIDTH), directory.getInt(PngDirectory.TAG_IMAGE_HEIGHT));
			}
			case "image/webp" -> {
				WebpDirectory directory = metadata.getFirstDirectoryOfType(WebpDirectory.class);
				if (directory == null) throw new BusinessException(ArtworkErrorCode.INVALID_IMAGE);
				yield new Dimensions(directory.getInt(WebpDirectory.TAG_IMAGE_WIDTH), directory.getInt(WebpDirectory.TAG_IMAGE_HEIGHT));
			}
			default -> throw new BusinessException(ArtworkErrorCode.UNSUPPORTED_IMAGE_TYPE);
		};
	}

	private String normalizeContentType(String contentType) {
		if (contentType == null) return "";
		int parameters = contentType.indexOf(';');
		return (parameters < 0 ? contentType : contentType.substring(0, parameters)).trim().toLowerCase(java.util.Locale.ROOT);
	}

	private String sha256(byte[] bytes) {
		try {
			return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
		} catch (NoSuchAlgorithmException exception) {
			throw new IllegalStateException("SHA-256 is unavailable", exception);
		}
	}

	public record InspectedImage(
			String contentType, long sizeBytes, int width, int height, String sha256, String keccak256) {
	}

	private record Dimensions(int width, int height) {
	}
}
