package ru.finance.infra;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import ru.finance.core.Model.State;
import ru.finance.core.StateRepository;

/** Single versioned file keeps both sides of every transfer in one atomic snapshot. */
public final class JsonStateRepository implements StateRepository {
  private final Path path;

  public JsonStateRepository(Path path) {
    this.path = path;
  }

  @Override
  public State load() throws IOException {
    return Files.notExists(path) ? State.empty() : JsonFiles.read(path, State.class);
  }

  @Override
  public void save(State state) throws IOException {
    JsonFiles.write(path, state);
  }
}
