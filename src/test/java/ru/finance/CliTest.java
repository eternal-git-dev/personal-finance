package ru.finance;

import static org.junit.jupiter.api.Assertions.*;
import static ru.finance.TestSupport.*;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringReader;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import ru.finance.cli.Cli;
import ru.finance.cli.CommandLine;
import ru.finance.core.FinanceException;
import ru.finance.core.Money;
import ru.finance.core.Statistics;
import ru.finance.infra.WalletFiles;

class CliTest {
  @TempDir Path directory;

  private String run(String commands, MemoryRepository repository) throws IOException {
    var app = service(repository);
    var reader = new BufferedReader(new StringReader(commands));
    var output = new StringWriter();
    new Cli(
            app,
            reader,
            new PrintWriter(output),
            () -> {
              String line = reader.readLine();
              return line == null ? null : line.toCharArray();
            },
            new WalletFiles(),
            CLOCK,
            directory.resolve("data"))
        .run();
    return output.toString();
  }

  private String auth() {
    return "register alice\ntest-password\nlogin alice\ntest-password\n";
  }

  @Test
  void quotesEmptyArgumentsAndWindowsPathsAreParsed() {
    assertEquals(
        List.of("export", "json", "C:\\My Files\\wallet.json"),
        CommandLine.parse("export json \"C:\\My Files\\wallet.json\""));
    assertEquals(
        List.of("category", "add", "expense", ""), CommandLine.parse("category add expense \"\""));
    assertThrows(FinanceException.class, () -> CommandLine.parse("expense \"Еда"));
  }

  @Test
  void commandLoopHandlesErrorsAndSavesOnExit() throws IOException {
    var repository = new MemoryRepository();
    String result =
        run(
            auth()
                + "category add income Зарплата\nincome Зарплата 100\nunknown\nexpense Еда bad\ncategory add expense Еда\nexpense Еда 20\nreport\nexit\n",
            repository);
    assertTrue(result.contains("Неизвестная команда"));
    assertTrue(result.contains("Доходы выборки: 100.00"));
    assertTrue(result.contains("Расходы выборки: 20.00"));
    assertEquals(
        Money.parse("80"),
        Statistics.all(repository.state.accounts().get("alice").wallet()).balance());
  }

  @Test
  void eofSavesAndEmptyInputDoesNotCrash() throws IOException {
    var repository = new MemoryRepository();
    String result =
        run(auth() + "\ncategory add income Зарплата\nincome Зарплата 10\n", repository);
    assertTrue(result.contains("Ввод завершен"));
    assertEquals(
        Money.parse("10"),
        Statistics.all(repository.state.accounts().get("alice").wallet()).income());
  }

  @Test
  void reportSupportsMultipleCategoriesAndDateFilters() throws IOException {
    String result =
        run(
            auth()
                + "category add expense Еда\ncategory add expense Такси\nexpense Еда 10 2026-06-15\nexpense Такси 20 2026-06-14\nreport expense --category Еда --category Такси --from 2026-06-15 --to 2026-06-15\nreport expense --category Нет\nreport --from 2026-02-30\nexit\n",
            new MemoryRepository());
    assertTrue(result.contains("Расходы выборки: 10.00"));
    assertTrue(result.contains("Категория не найдена: Нет"));
    assertTrue(result.contains("Несуществующая дата"));
  }

  @Test
  void exportsImportsAndTextReportsWorkThroughCli() throws IOException {
    Path json = directory.resolve("wallet.json");
    Path csv = directory.resolve("wallet.csv");
    Path report = directory.resolve("report.txt");
    var repository = new MemoryRepository();
    String result =
        run(
            auth()
                + "category add income Зарплата\nincome Зарплата 10\nexport json \""
                + json
                + "\"\nexport csv \""
                + csv
                + "\"\nincome Зарплата 20\nimport json \""
                + json
                + "\" --replace\nreport --file \""
                + report
                + "\"\nexit\n",
            repository);
    assertFalse(result.contains("Ошибка:"));
    assertTrue(Files.readString(report).contains("Доходы выборки: 10.00"));
    assertTrue(Files.readString(csv).contains("Зарплата"));
    assertEquals(
        Money.parse("10"),
        Statistics.all(repository.state.accounts().get("alice").wallet()).income());
  }

  @Test
  void exportsCannotOverwriteFilesOrInternalState() throws IOException {
    Path existing = directory.resolve("keep.txt");
    Files.writeString(existing, "keep");
    String result =
        run(
            auth()
                + "export json \""
                + existing
                + "\"\nexport json \""
                + directory.resolve("data/state.json")
                + "\"\nexit\n",
            new MemoryRepository());
    assertTrue(result.contains("Файл уже существует"));
    assertTrue(result.contains("вне каталога данных"));
    assertEquals("keep", Files.readString(existing));
  }

  @Test
  void helpAndEmptySelectionAreInformative() throws IOException {
    String result = run(auth() + "help\nreport\nhistory\nexit\n", new MemoryRepository());
    assertTrue(result.contains("--category можно повторять"));
    assertTrue(result.contains("нет операций"));
  }
}
