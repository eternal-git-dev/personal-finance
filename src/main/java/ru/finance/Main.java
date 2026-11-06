package ru.finance;

import java.io.BufferedReader;
import java.io.Console;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Clock;
import ru.finance.cli.Cli;
import ru.finance.core.FinanceService;
import ru.finance.infra.JsonStateRepository;
import ru.finance.infra.Pbkdf2Passwords;
import ru.finance.infra.WalletFiles;

/** Composition root and exclusive data-directory lock for a single local process. */
public final class Main {
  private Main() {}

  public static void main(String[] args) {
    try {
      run(args);
    } catch (Exception e) {
      System.err.println("Не удалось запустить или завершить приложение: " + e.getMessage());
      System.err.println(
          "Проверьте каталог данных и JSON. Поврежденный файл не перезаписывается при запуске.");
      System.exit(1);
    }
  }

  private static void run(String[] args) throws IOException {
    if (args.length != 0 && !(args.length == 2 && args[0].equals("--data-dir"))) {
      throw new IllegalArgumentException(
          "Запуск: java -jar personal-finance-1.0.0.jar [--data-dir путь]");
    }
    Path directory =
        (args.length == 0 ? Path.of("data") : Path.of(args[1])).toAbsolutePath().normalize();
    Files.createDirectories(directory);
    try (FileChannel channel =
            FileChannel.open(
                directory.resolve(".lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE);
        FileLock lock = channel.tryLock()) {
      if (lock == null) throw new IOException("Этот каталог данных уже открыт другим процессом.");
      Clock clock = Clock.systemDefaultZone();
      FinanceService service =
          new FinanceService(
              new JsonStateRepository(directory.resolve("state.json")),
              new Pbkdf2Passwords(),
              clock);
      Console console = System.console();
      BufferedReader reader =
          new BufferedReader(
              console == null
                  ? new InputStreamReader(System.in, StandardCharsets.UTF_8)
                  : console.reader());
      PrintWriter out =
          console == null
              ? new PrintWriter(System.out, true, StandardCharsets.UTF_8)
              : console.writer();
      Cli.PasswordReader passwords =
          () -> {
            if (console != null) return console.readPassword();
            out.println(
                "В этом режиме пароль читается строкой без скрытия. В терминале ввод скрыт.");
            String line = reader.readLine();
            return line == null ? null : line.toCharArray();
          };
      Thread shutdown =
          new Thread(
              () -> {
                synchronized (service) {
                  try {
                    service.save();
                  } catch (IOException e) {
                    System.err.println(
                        "Не удалось сохранить данные при завершении: " + e.getMessage());
                  }
                }
              },
              "wallet-save");
      Runtime.getRuntime().addShutdownHook(shutdown);
      try {
        new Cli(service, reader, out, passwords, new WalletFiles(), clock, directory).run();
      } finally {
        Runtime.getRuntime().removeShutdownHook(shutdown);
      }
    }
  }
}
