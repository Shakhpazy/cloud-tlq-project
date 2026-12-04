package tlq.lambda;

import software.amazon.awssdk.core.retry.RetryMode;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.core.sync.ResponseTransformer;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;

import java.nio.file.Path;

public class S3ObjectStorage implements ObjectStorage, AutoCloseable {

    private final S3Client s3Client;

    public S3ObjectStorage() {
        this.s3Client = S3Client.builder()
                .overrideConfiguration(configuration ->
                        configuration.retryStrategy(RetryMode.STANDARD))
                .build();
    }

    S3ObjectStorage(S3Client s3Client) {
        this.s3Client = s3Client;
    }

    @Override
    public void download(String bucket, String key, Path destination) {
        GetObjectRequest request = GetObjectRequest.builder()
                .bucket(bucket)
                .key(key)
                .build();

        s3Client.getObject(request, ResponseTransformer.toFile(destination));
    }

    @Override
    public void upload(
            String bucket,
            String key,
            Path source,
            String contentType
    ) {
        PutObjectRequest request = PutObjectRequest.builder()
                .bucket(bucket)
                .key(key)
                .contentType(contentType)
                .build();

        s3Client.putObject(request, RequestBody.fromFile(source));
    }

    @Override
    public void close() {
        s3Client.close();
    }
}
