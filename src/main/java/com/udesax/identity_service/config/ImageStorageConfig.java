package com.udesax.identity_service.config;

import com.udesax.identity_service.service.ImageStorage;
import com.udesax.identity_service.service.LocalImageStorage;
import com.udesax.identity_service.service.S3ImageStorage;
import java.net.URI;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;

@Configuration
public class ImageStorageConfig {

    record S3Settings(String bucket, String prefix, String region, URI endpoint, boolean pathStyle) {}

    @Bean
    public ImageStorage imageStorage(
            @Value("${app.media.storage:local}") String storage,
            @Value("${app.media.root:./data/media}") String root,
            @Value("${app.media.s3.bucket:}") String bucket,
            @Value("${app.media.s3.prefix:identity/}") String prefix,
            @Value("${app.media.s3.region:}") String region,
            @Value("${app.media.s3.endpoint:}") String endpoint,
            @Value("${app.media.s3.path-style:false}") String pathStyle) {

        String cleanStorage = validateStorage(storage);
        if ("local".equals(cleanStorage)) {
            return new LocalImageStorage(root);
        }

        S3Settings settings = s3Settings(bucket, prefix, region, endpoint, pathStyle);
        var builder = S3Client.builder().region(Region.of(settings.region())).forcePathStyle(settings.pathStyle());
        if (settings.endpoint() != null) {
            builder.endpointOverride(settings.endpoint());
        }
        return new S3ImageStorage(builder.build(), settings.bucket(), settings.prefix());
    }

    static String validateStorage(String storage) {
        String cleanStorage = storage != null ? storage.strip() : "";
        if (!"local".equals(cleanStorage) && !"s3".equals(cleanStorage)) {
            throw new IllegalArgumentException("MEDIA_STORAGE debe ser 'local' o 's3': " + storage);
        }
        return cleanStorage;
    }

    static S3Settings s3Settings(String bucket, String prefix, String region, String endpoint, String pathStyle) {
        String cleanBucket = bucket != null ? bucket.strip() : "";
        if (cleanBucket.isEmpty()) {
            throw new IllegalArgumentException("MEDIA_S3_BUCKET es obligatorio con storage s3");
        }

        String cleanPrefix = prefix != null ? prefix.strip() : "";
        if (cleanPrefix.isEmpty()) {
            throw new IllegalArgumentException("MEDIA_S3_PREFIX no puede estar vacío");
        }
        if (cleanPrefix.startsWith("/")) {
            throw new IllegalArgumentException("MEDIA_S3_PREFIX no puede empezar con '/'");
        }
        String[] segments = cleanPrefix.split("/");
        for (String segment : segments) {
            if ("..".equals(segment)) {
                throw new IllegalArgumentException("MEDIA_S3_PREFIX no puede contener segmento '..'");
            }
        }
        if (!cleanPrefix.endsWith("/")) {
            cleanPrefix += "/";
        }

        String cleanRegion = region != null ? region.strip() : "";
        if (cleanRegion.isEmpty()) {
            throw new IllegalArgumentException("AWS_REGION es obligatoria con storage s3");
        }

        URI endpointUri = null;
        if (endpoint != null && !endpoint.strip().isEmpty()) {
            String cleanEndpoint = endpoint.strip();
            try {
                URI uri = URI.create(cleanEndpoint);
                String scheme = uri.getScheme();
                if (scheme == null
                        || (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme))
                        || uri.getHost() == null) {
                    throw new IllegalArgumentException("MEDIA_S3_ENDPOINT debe ser una URI http o https válida");
                }
                endpointUri = uri;
            } catch (IllegalArgumentException e) {
                if (e.getMessage() != null && e.getMessage().startsWith("MEDIA_S3_ENDPOINT")) {
                    throw e;
                }
                throw new IllegalArgumentException("MEDIA_S3_ENDPOINT debe ser una URI http o https válida", e);
            }
        }

        String cleanPathStyle = pathStyle != null ? pathStyle.strip() : "";
        if (!"true".equalsIgnoreCase(cleanPathStyle) && !"false".equalsIgnoreCase(cleanPathStyle)) {
            throw new IllegalArgumentException("MEDIA_S3_FORCE_PATH_STYLE debe ser 'true' o 'false'");
        }
        boolean forcePathStyle = Boolean.parseBoolean(cleanPathStyle);

        return new S3Settings(cleanBucket, cleanPrefix, cleanRegion, endpointUri, forcePathStyle);
    }
}
