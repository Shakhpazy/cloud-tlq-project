package tlq.lambda;

import java.nio.file.Path;

public interface ObjectStorage {

    void download(String bucket, String key, Path destination);

    void upload(String bucket, String key, Path source, String contentType);
}
