package ru.finance.core;

import java.io.IOException;
import ru.finance.core.Model.State;

/** Persistence port; financial operations do not depend on the filesystem. */
public interface StateRepository {
  State load() throws IOException;

  void save(State state) throws IOException;
}
