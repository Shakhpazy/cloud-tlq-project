package tlq.lambda;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

class FakeObjectStorage implements ObjectStorage {

    record UploadedObject(byte[] content, String contentType) {}

    private final Map<String, Path> inputObjects = new HashMap<>();
    private final Map<String, UploadedObject> uploadedObjects = new HashMap<>();

    void addInput(String bucket, String key, Path source) {
        inputObjects.put(objectKey(bucket, key), source);
    }

    UploadedObject getUploaded(String bucket, String key) {
        return uploadedObjects.get(objectKey(bucket, key));
    }

    Map<String, UploadedObject> getUploadedObjects() {
        return Map.copyOf(uploadedObjects);
    }

    @Override
    public void download(String bucket, String key, Path destination) {
        Path source = inputObjects.get(objectKey(bucket, key));

        if (source == null) {
            throw new IllegalArgumentException("Input object not found.");
        }

        try {
            Files.copy(source, destination);
        } catch (IOException exception) {
            throw new IllegalStateException("Could not copy test input.", exception);
        }
    }

    @Override
    public void upload(
            String bucket,
            String key,
            Path source,
            String contentType
    ) {
        try {
            uploadedObjects.put(
                    objectKey(bucket, key),
                    new UploadedObject(Files.readAllBytes(source), contentType)
            );
        } catch (IOException exception) {
            throw new IllegalStateException("Could not capture test output.", exception);
        }
    }

    private String objectKey(String bucket, String key) {
        return bucket + "/" + key;
    }
}
