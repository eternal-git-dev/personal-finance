package ru.finance;

import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import ru.finance.core.FinanceService;
import ru.finance.core.Model.State;
import ru.finance.core.StateRepository;
import ru.finance.infra.Pbkdf2Passwords;

public final class TestSupport {
  public static final Clock CLOCK =
      Clock.fixed(Instant.parse("2026-06-15T12:00:00Z"), ZoneOffset.UTC);
  public static final LocalDate TODAY = LocalDate.now(CLOCK);
  public static final char[] PASSWORD = "test-password".toCharArray();

  private TestSupport() {}

  public static class MemoryRepository implements StateRepository {
    public State state = State.empty();
    public boolean failSave;

    @Override
    public State load() {
      return state;
    }

    @Override
    public void save(State state) throws IOException {
      if (failSave) throw new IOException("Simulated disk failure");
      this.state = state;
    }
  }

  public static FinanceService service(StateRepository repository) throws IOException {
    return new FinanceService(repository, new Pbkdf2Passwords(), CLOCK);
  }

  public static FinanceService signedIn(StateRepository repository) throws IOException {
    FinanceService service = service(repository);
    service.register("alice", PASSWORD);
    service.login("alice", PASSWORD);
    return service;
  }
}
