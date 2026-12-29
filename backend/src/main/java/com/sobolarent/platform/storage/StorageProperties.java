package com.sobolarent.platform.storage;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * {@code app.storage.*}.
 *
 * @param store LOCAL (dev and tests only) or S3
 */
@ConfigurationProperties(prefix = "app.storage")
public record StorageProperties(ObjectStore.Kind store, Local local, S3 s3) {

    public StorageProperties {
        store = store == null ? ObjectStore.Kind.LOCAL : store;
        local = local == null ? new Local(null) : local;
        s3 = s3 == null ? new S3(null, null, null, null, null, null) : s3;
        if (store == ObjectStore.Kind.S3 && (s3.bucket() == null || s3.bucket().isBlank())) {
            throw new IllegalArgumentException(
                    "app.storage.s3.bucket (S3_BUCKET) is required when app.storage.store=S3");
        }
    }

    /** @param root directory for LOCAL; a relative path is relative to the working directory */
    public record Local(String root) {

        public Local {
            root = root == null || root.isBlank() ? "var/files" : root;
        }
    }

    /**
     * Credentials: leave both keys empty to use the AWS default chain (an instance role, the best
     * option on EC2); set them for a dedicated IAM user limited to this bucket.
     *
     * @param endpoint only for S3-compatible stores and tests; empty means AWS
     * @param pathStyle path-style addressing ({@code host/bucket/key}), needed by most S3-compatible stores
     */
    public record S3(
            String bucket,
            String region,
            String endpoint,
            Boolean pathStyle,
            String accessKeyId,
            String secretAccessKey) {

        public S3 {
            bucket = bucket == null || bucket.isBlank() ? null : bucket;
            region = region == null || region.isBlank() ? "af-south-1" : region;
            endpoint = endpoint == null || endpoint.isBlank() ? null : endpoint;
            pathStyle = pathStyle != null && pathStyle;
            accessKeyId = accessKeyId == null || accessKeyId.isBlank() ? null : accessKeyId;
            secretAccessKey = secretAccessKey == null || secretAccessKey.isBlank() ? null : secretAccessKey;
        }

        @Override
        public String toString() {
            return "S3[bucket=" + bucket + ", region=" + region + ", endpoint=" + endpoint + ", accessKeyId="
                    + (accessKeyId == null ? "default chain" : "***") + "]";
        }
    }
}
