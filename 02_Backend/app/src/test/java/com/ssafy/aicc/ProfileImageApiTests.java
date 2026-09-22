package com.ssafy.aicc;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.List;
import java.util.UUID;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import com.ssafy.aicc.artwork.service.ArtworkImageUrlResolver;
import com.ssafy.aicc.artwork.storage.ArtworkObjectStorage;
import com.ssafy.aicc.identity.domain.UserRole;
import com.ssafy.aicc.identity.domain.UserStatus;
import com.ssafy.aicc.identity.token.TokenSubject;

/**
 * 프로필 사진 올리기·지우기(SC-27).
 *
 * <p><b>왜 PATCH 가 아니라 제 엔드포인트인지를 여기서 못박는다.</b> 설정 PATCH 에
 * {@code {profileImage: null}} 을 넣는 방법을 쓰려다 접었다 — 거기서 null 은 「안 바꾼다」는
 * 뜻이라 「비운다」와 구분되지 않고, 화면이 스위치 하나만 보내도 이 칸은 null 로 오므로
 * <b>토글을 누를 때마다 사진이 날아간다.</b> 마지막 시험이 그 사고를 막는다.
 *
 * <p><b>DB 에는 키가, 응답에는 주소가 있어야 한다.</b> 버킷이 비공개라 주소에 서명이 붙고
 * 서명은 만료된다. 주소를 저장하면 그 시간이 지난 뒤 사진이 통째로 깨진다.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class ProfileImageApiTests {

	private static final String PATH = "/api/users/me/profile-image";
	private static final String SETTINGS = "/api/users/me/settings";

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JdbcClient jdbc;

	@MockitoBean
	private ArtworkObjectStorage objectStorage;

	@MockitoBean
	private ArtworkImageUrlResolver imageUrlResolver;

	private long userId;

	@BeforeEach
	void seed() {
		userId = jdbc.sql("INSERT INTO users (nickname) VALUES (:n) RETURNING id")
				.param("n", "img-" + UUID.randomUUID().toString().substring(0, 8))
				.query(Long.class).single();
		when(imageUrlResolver.resolve(anyString()))
				.thenAnswer(call -> "https://signed.example/" + call.getArgument(0) + "?sig=x");
	}

	@AfterEach
	void cleanUp() {
		jdbc.sql("DELETE FROM users WHERE id = :id").param("id", userId).update();
	}

	@Test
	void storesTheKeyAndAnswersWithASignedUrl() throws Exception {
		mockMvc.perform(multipart(PATH).file(image(256, 256))
						.with(authentication(actor(userId))).with(csrf()))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.profileImage",
						org.hamcrest.Matchers.startsWith("https://signed.example/avatars/" + userId + "/")));

		// 저장된 값은 주소가 아니라 키다. 주소를 넣으면 서명이 만료된 뒤 깨진다.
		String stored = jdbc.sql("SELECT profile_image FROM users WHERE id = :id")
				.param("id", userId).query(String.class).single();
		org.assertj.core.api.Assertions.assertThat(stored)
				.startsWith("avatars/" + userId + "/")
				.endsWith(".png");

		ArgumentCaptor<String> key = ArgumentCaptor.forClass(String.class);
		verify(objectStorage).write(key.capture(), any(byte[].class), eq("image/png"));
		org.assertj.core.api.Assertions.assertThat(key.getValue()).isEqualTo(stored);
	}

	/** 작품 규격(짧은 변 1024px)을 얼굴 사진에 대면 휴대폰으로 찍은 것이 거의 다 거부된다. */
	@Test
	void acceptsPicturesSmallerThanTheArtworkMinimum() throws Exception {
		mockMvc.perform(multipart(PATH).file(image(128, 128))
						.with(authentication(actor(userId))).with(csrf()))
				.andExpect(status().isOk());
	}

	@Test
	void rejectsPicturesBelowTheAvatarMinimum() throws Exception {
		mockMvc.perform(multipart(PATH).file(image(127, 400))
						.with(authentication(actor(userId))).with(csrf()))
				.andExpect(status().isBadRequest());
	}

	@Test
	void clearsThePicture() throws Exception {
		mockMvc.perform(multipart(PATH).file(image(256, 256))
				.with(authentication(actor(userId))).with(csrf()));

		mockMvc.perform(delete(PATH).with(authentication(actor(userId))).with(csrf()))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.profileImage").value(org.hamcrest.Matchers.nullValue()));

		org.assertj.core.api.Assertions.assertThat(
						jdbc.sql("SELECT profile_image FROM users WHERE id = :id")
								.param("id", userId).query(String.class).optional().orElse(null))
				.isNull();
	}

	/**
	 * <b>이 시험이 이 설계의 이유다.</b> 화면은 스위치 하나만 바꿔도 설정 PATCH 를 친다.
	 * 그때 사진이 날아가면 안 된다.
	 */
	@Test
	void keepsThePictureWhenAnUnrelatedSettingChanges() throws Exception {
		mockMvc.perform(multipart(PATH).file(image(256, 256))
				.with(authentication(actor(userId))).with(csrf()));

		mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
						.patch(SETTINGS)
						.contentType(org.springframework.http.MediaType.APPLICATION_JSON)
						.content("{\"rankVisible\":false}")
						.with(authentication(actor(userId))).with(csrf()))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.profileImage").isString());

		mockMvc.perform(get(SETTINGS).with(authentication(actor(userId))))
				.andExpect(jsonPath("$.data.profileImage").isString());
	}

	/**
	 * <b>세션 응답이 사진을 실어야 한다.</b> 네브바 아바타가 거기서 온다 — 칸이 없어서
	 * 동그라미가 늘 비어 있었다.
	 */
	@Test
	void carriesThePictureInTheSessionResponse() throws Exception {
		mockMvc.perform(get("/api/users/me").with(authentication(actor(userId))))
				.andExpect(jsonPath("$.data").value(org.hamcrest.Matchers.hasKey("profileImage")))
				.andExpect(jsonPath("$.data.profileImage").value(org.hamcrest.Matchers.nullValue()));

		mockMvc.perform(multipart(PATH).file(image(256, 256))
				.with(authentication(actor(userId))).with(csrf()));

		mockMvc.perform(get("/api/users/me").with(authentication(actor(userId))))
				.andExpect(jsonPath("$.data.profileImage",
						org.hamcrest.Matchers.startsWith("https://signed.example/avatars/" + userId + "/")));
	}

	@Test
	void requiresAuthentication() throws Exception {
		mockMvc.perform(multipart(PATH).file(image(256, 256)).with(csrf()))
				.andExpect(status().isUnauthorized());
		mockMvc.perform(delete(PATH).with(csrf()))
				.andExpect(status().isUnauthorized());
	}

	private static MockMultipartFile image(int width, int height) throws Exception {
		BufferedImage canvas = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		ImageIO.write(canvas, "png", bytes);
		return new MockMultipartFile("file", "avatar.png", "image/png", bytes.toByteArray());
	}

	private UsernamePasswordAuthenticationToken actor(long id) {
		TokenSubject subject = new TokenSubject(id, UserRole.USER, UserStatus.ACTIVE);
		return new UsernamePasswordAuthenticationToken(
				subject, null, List.of(new SimpleGrantedAuthority("ROLE_USER")));
	}
}
