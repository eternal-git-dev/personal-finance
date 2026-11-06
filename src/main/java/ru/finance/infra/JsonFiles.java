package ru.finance.infra;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/** Strict JSON codec and atomic file replacement shared by storage and exports. */
public final class JsonFiles {
  private static final ObjectMapper MAPPER =
      JsonMapper.builder()
          .addModule(new JavaTimeModule())
          .enable(SerializationFeature.INDENT_OUTPUT)
          .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
          .disable(MapperFeature.ALLOW_COERCION_OF_SCALARS)
          .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
          .enable(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES)
          .enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
          .build();

  private JsonFiles() {}

  public static <T> T read(Path path, Class<T> type) throws IOException {
    if (Files.size(path) > 32 * 1024 * 1024) throw new IOException("Размер JSON превышает 32 МБ.");
    try {
      T result = MAPPER.readValue(Files.readString(path, StandardCharsets.UTF_8), type);
      if (result == null) throw new IOException("Пустой JSON вместо объекта.");
      return result;
    } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
      throw new IOException(
          "Некорректный JSON или нарушена структура данных: " + path.getFileName() + ".", e);
    }
  }

  public static void write(Path path, Object value) throws IOException {
    atomicWrite(path, MAPPER.writeValueAsString(value) + System.lineSeparator());
  }

  public static void atomicWrite(Path path, String content) throws IOException {
    Path target = path.toAbsolutePath().normalize();
    Files.createDirectories(target.getParent());
    Path temporary = Files.createTempFile(target.getParent(), ".finance-", ".tmp");
    try {
      Files.writeString(temporary, content, StandardCharsets.UTF_8);
      // Do not fall back to non-atomic replacement: preserve the previous snapshot on failure.
      Files.move(
          temporary, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
    } finally {
      Files.deleteIfExists(temporary);
    }
  }
}
