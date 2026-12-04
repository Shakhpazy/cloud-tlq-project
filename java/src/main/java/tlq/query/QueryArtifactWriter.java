package tlq.query;

import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

public class QueryArtifactWriter {

    private final ObjectMapper objectMapper = new ObjectMapper();

    public void write(QueryResult result, Path outputPath)
            throws IOException {

        Path parent = outputPath.toAbsolutePath().getParent();

        if (parent != null) {
            Files.createDirectories(parent);
        }

        String contents = objectMapper.writerWithDefaultPrettyPrinter()
                .writeValueAsString(result.results());

        Files.writeString(
                outputPath,
                contents + "\n",
                StandardCharsets.UTF_8
        );
    }
}
