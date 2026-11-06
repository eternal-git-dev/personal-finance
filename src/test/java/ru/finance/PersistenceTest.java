package ru.finance;

import static org.junit.jupiter.api.Assertions.*;
import static ru.finance.TestSupport.*;
import static ru.finance.core.Model.Kind.*;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import ru.finance.core.FinanceService;
import ru.finance.core.Money;
import ru.finance.core.Statistics;
import ru.finance.infra.JsonStateRepository;
import ru.finance.infra.Pbkdf2Passwords;
import ru.finance.infra.WalletFiles;

class PersistenceTest {
  @TempDir Path directory;

  @Test
  void realRepositoryRestoresWalletAndBothSidesOfTransfer() throws IOException {
    var repository = new JsonStateRepository(directory.resolve("state.json"));
    FinanceService app = signedIn(repository);
    app.logout();
    app.register("bob", PASSWORD);
    app.login("alice", PASSWORD);
    app.addCategory(INCOME, "Зарплата");
    app.add(INCOME, "Зарплата", Money.parse("100"), TODAY, "");
    app.transfer("bob", Money.parse("25"), "");
    app.save();
    FinanceService restarted = service(repository);
    restarted.login("alice", PASSWORD);
    assertEquals(Money.parse("75"), Statistics.all(restarted.wallet()).balance());
    restarted.logout();
    restarted.login("bob", PASSWORD);
    assertEquals(Money.parse("25"), Statistics.all(restarted.wallet()).balance());
    assertFalse(Files.readString(directory.resolve("state.json")).contains(new String(PASSWORD)));
  }

  @Test
  void corruptedFileIsNotSilentlyOverwritten() throws IOException {
    Path file = directory.resolve("state.json");
    Files.writeString(file, "{broken}");
    assertThrows(IOException.class, () -> service(new JsonStateRepository(file)));
    assertEquals("{broken}", Files.readString(file));
  }

  @Test
  void unsupportedVersionNullAndDuplicateKeysAreRejected() throws IOException {
    Path file = directory.resolve("state.json");
    for (String json :
        new String[] {
          "null",
          "{\"version\":2,\"accounts\":{}}",
          "{\"version\":1,\"version\":1,\"accounts\":{}}",
          "{\"version\":1,\"accounts\":{}} {}"
        }) {
      Files.writeString(file, json);
      assertThrows(IOException.class, () -> new JsonStateRepository(file).load());
    }
  }

  @Test
  void jsonSnapshotRoundTripPreservesBudgetsCategoriesAndTransactions() throws IOException {
    FinanceService app = signedIn(new MemoryRepository());
    app.addCategory(EXPENSE, "Еда");
    app.budget("Еда", Money.parse("100"));
    app.add(EXPENSE, "Еда", Money.parse("12.25"), TODAY, "Обед");
    WalletFiles files = new WalletFiles();
    Path snapshot = directory.resolve("wallet.json");
    files.exportJson(snapshot, app.wallet());
    assertEquals(app.wallet(), files.importJson(snapshot));
    assertFalse(Files.readString(snapshot).contains("passwordHash"));
    var before = app.wallet();
    app.add(EXPENSE, "Еда", Money.parse("5"), TODAY, "");
    app.importWallet(files.importJson(snapshot));
    assertEquals(before, app.wallet());
  }

  @Test
  void failedImportDoesNotChangeWallet() throws IOException {
    FinanceService app = signedIn(new MemoryRepository());
    Path snapshot = directory.resolve("wallet.json");
    Files.writeString(
        snapshot, "{\"version\":1,\"wallet\":{\"categories\":[],\"transactions\":[{}]}}");
    var before = app.wallet();
    assertThrows(IOException.class, () -> app.importWallet(new WalletFiles().importJson(snapshot)));
    assertEquals(before, app.wallet());
  }

  @Test
  void csvEscapesQuotesCommasAndFormulaPrefixes() throws IOException {
    FinanceService app = signedIn(new MemoryRepository());
    app.addCategory(INCOME, "=Test");
    app.add(INCOME, "=Test", Money.parse("1.25"), TODAY, "a,\"b\"");
    Path csv = directory.resolve("wallet.csv");
    new WalletFiles().exportCsv(csv, app.wallet());
    String content = Files.readString(csv);
    assertTrue(content.contains("\"'=Test\""));
    assertTrue(content.contains("\"a,\"\"b\"\"\""));
    assertTrue(content.contains("1.25"));
  }

  @Test
  void passwordHashesUseDifferentSaltsAndVerifyCorrectly() {
    var passwords = new Pbkdf2Passwords();
    String first = passwords.hash(PASSWORD);
    String second = passwords.hash(PASSWORD);
    assertNotEquals(first, second);
    assertTrue(passwords.matches(PASSWORD, first));
    assertFalse(passwords.matches("wrong".toCharArray(), first));
    assertFalse(passwords.matches(PASSWORD, "broken"));
  }
}
