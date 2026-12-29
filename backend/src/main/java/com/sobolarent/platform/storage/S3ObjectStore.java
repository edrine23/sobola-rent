package com.sobolarent.platform.storage;

import java.util.Objects;
import java.util.Optional;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.ServerSideEncryption;

/**
 * Amazon S3. The bucket is private (Block Public Access on): nothing outside reaches it, the
 * application streams every file itself. Objects are also encrypted at rest by S3 (SSE-S3), on top
 * of the application's own sealing of sensitive documents.
 */
public class S3ObjectStore implements ObjectStore {

    private final S3Client s3;
    private final String bucket;

    public S3ObjectStore(S3Client s3, String bucket) {
        this.s3 = Objects.requireNonNull(s3, "s3");
        this.bucket = Objects.requireNonNull(bucket, "bucket");
    }

    @Override
    public Kind kind() {
        return Kind.S3;
    }

    @Override
    public void put(String key, byte[] bytes, String contentType) {
        try {
            s3.putObject(
                    request -> request.bucket(bucket)
                            .key(ObjectStore.requireValidKey(key))
                            .contentType(contentType)
                            .contentLength((long) bytes.length)
                            .serverSideEncryption(ServerSideEncryption.AES256),
                    RequestBody.fromBytes(bytes));
        } catch (SdkException ex) {
            throw new StorageUnavailableException("Could not write to S3", ex);
        }
    }

    @Override
    public Optional<byte[]> get(String key) {
        try {
            return Optional.of(s3.getObjectAsBytes(GetObjectRequest.builder()
                            .bucket(bucket)
                            .key(ObjectStore.requireValidKey(key))
                            .build())
                    .asByteArray());
        } catch (NoSuchKeyException ex) {
            return Optional.empty();
        } catch (SdkException ex) {
            throw new StorageUnavailableException("Could not read from S3", ex);
        }
    }

    @Override
    public void delete(String key) {
        try {
            s3.deleteObject(request -> request.bucket(bucket).key(ObjectStore.requireValidKey(key)));
        } catch (SdkException ex) {
            throw new StorageUnavailableException("Could not delete from S3", ex);
        }
    }
}
