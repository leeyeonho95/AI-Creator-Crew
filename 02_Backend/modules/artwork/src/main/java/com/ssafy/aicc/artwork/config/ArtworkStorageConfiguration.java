package com.ssafy.aicc.artwork.config;

import java.net.URI;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;

@Configuration(proxyBeanMethods = false)
public class ArtworkStorageConfiguration {

	@Bean(destroyMethod = "close")
	S3Presigner artworkS3Presigner(
			@Value("${aicc.storage.public-endpoint:http://localhost:9000}") String publicEndpoint,
			@Value("${aicc.storage.access-key:aicc}") String accessKey,
			@Value("${aicc.storage.secret-key:aicc-local-password}") String secretKey
	) {
		return S3Presigner.builder()
				.endpointOverride(URI.create(publicEndpoint))
				.region(Region.US_EAST_1)
				.credentialsProvider(StaticCredentialsProvider.create(AwsBasicCredentials.create(accessKey, secretKey)))
				.serviceConfiguration(S3Configuration.builder().pathStyleAccessEnabled(true).build())
				.build();
	}

	@Bean(destroyMethod = "close")
	S3Client artworkS3Client(
			@Value("${aicc.storage.internal-endpoint:http://localhost:9000}") String internalEndpoint,
			@Value("${aicc.storage.access-key:aicc}") String accessKey,
			@Value("${aicc.storage.secret-key:aicc-local-password}") String secretKey
	) {
		return S3Client.builder()
				.endpointOverride(URI.create(internalEndpoint))
				.region(Region.US_EAST_1)
				.credentialsProvider(StaticCredentialsProvider.create(AwsBasicCredentials.create(accessKey, secretKey)))
				.httpClientBuilder(UrlConnectionHttpClient.builder())
				.serviceConfiguration(S3Configuration.builder().pathStyleAccessEnabled(true).build())
				.build();
	}
}
