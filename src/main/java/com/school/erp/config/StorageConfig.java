package com.school.erp.config;

import com.school.erp.storage.AmazonS3StorageProvider;
import com.school.erp.storage.MockStorageProvider;
import com.school.erp.storage.ObjectStorageProvider;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.util.StringUtils;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.AwsCredentialsProvider;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

import java.net.URI;

@Slf4j
@Configuration
public class StorageConfig {

    @Value("${app.storage.provider:${APP_STORAGE_PROVIDER:local}}")
    private String storageProvider;

    @Value("${app.r2.endpoint:${R2_ENDPOINT:}}")
    private String r2Endpoint;

    @Value("${app.r2.access-key-id:${R2_ACCESS_KEY_ID:}}")
    private String accessKeyId;

    @Value("${app.r2.secret-access-key:${R2_SECRET_ACCESS_KEY:}}")
    private String secretAccessKey;

    @Bean
    @Primary
    public ObjectStorageProvider objectStorageProvider() {
        if ("r2".equalsIgnoreCase(storageProvider)) {
            log.info("Initializing Cloudflare R2 storage provider (S3-compatible API)");
            try {
                boolean hasEndpoint = StringUtils.hasText(r2Endpoint)
                        && !r2Endpoint.contains("PASTE_")
                        && !r2Endpoint.contains("<ACCOUNT_ID>")
                        && !r2Endpoint.contains("your_account_id");

                boolean hasExplicitCredentials = StringUtils.hasText(accessKeyId) && StringUtils.hasText(secretAccessKey)
                        && !accessKeyId.contains("PASTE_") && !secretAccessKey.contains("PASTE_")
                        && !accessKeyId.contains("your_r2_") && !secretAccessKey.contains("your_r2_")
                        && !accessKeyId.equalsIgnoreCase("mock") && !accessKeyId.equalsIgnoreCase("dummy");

                if (hasEndpoint && hasExplicitCredentials) {
                    URI endpointUri = URI.create(r2Endpoint.trim());
                    Region region = Region.of("auto");

                    AwsCredentialsProvider credentialsProvider = StaticCredentialsProvider.create(
                            AwsBasicCredentials.create(accessKeyId.trim(), secretAccessKey.trim())
                    );

                    S3Configuration s3Config = S3Configuration.builder()
                            .pathStyleAccessEnabled(true)
                            .build();

                    S3Client s3Client = S3Client.builder()
                            .endpointOverride(endpointUri)
                            .region(region)
                            .serviceConfiguration(s3Config)
                            .credentialsProvider(credentialsProvider)
                            .build();

                    S3Presigner s3Presigner = S3Presigner.builder()
                            .endpointOverride(endpointUri)
                            .region(region)
                            .serviceConfiguration(s3Config)
                            .credentialsProvider(credentialsProvider)
                            .build();

                    log.info("Cloudflare R2 client initialized for endpoint {}", endpointUri.getHost());
                    return new AmazonS3StorageProvider(s3Client, s3Presigner);
                } else {
                    log.info("Cloudflare R2 endpoint or credentials not configured; using MockStorageProvider with local file persistence for development");
                    return new MockStorageProvider();
                }
            } catch (Exception e) {
                log.warn("Failed to initialize Cloudflare R2 client ({}), falling back to MockStorageProvider", e.getMessage());
                return new MockStorageProvider();
            }
        }

        log.info("Initializing MockStorageProvider for local/test execution");
        return new MockStorageProvider();
    }
}
