package ru.finance.cli;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.PrintWriter;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.time.Clock;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import ru.finance.core.FinanceException;
import ru.finance.core.FinanceService;
import ru.finance.core.Model.Kind;
import ru.finance.core.Model.Wallet;
import ru.finance.core.Money;
import ru.finance.core.Statistics;
import ru.finance.infra.JsonFiles;
import ru.finance.infra.WalletFiles;

/** REPL adapter. Expected input and I/O errors leave the command loop usable. */
public final class Cli {
  public static final String HELP =
      """
      Команды до входа:
        register <логин>                 Создать пользователя, затем ввести пароль
        login <логин>                    Войти, затем ввести пароль
      Команды после входа:
        category add income|expense "Название"
        category rename income|expense "Название" "Новое название"
        category delete income|expense "Название"
        categories
        budget "Категория расходов" <сумма|off>
        income "Категория" <сумма> [YYYY-MM-DD] ["Комментарий"]
        expense "Категория" <сумма> [YYYY-MM-DD] ["Комментарий"]
        transfer <логин получателя> <сумма> ["Комментарий"]
        report [income|expense] [--category "Название"] [--from YYYY-MM-DD] [--to YYYY-MM-DD] [--file "путь"]
        history [income|expense] [--category "Название"] [--from YYYY-MM-DD] [--to YYYY-MM-DD] [--file "путь"]
        export json|csv "путь"
        import json "путь" --replace     Заменить свой кошелек снимком JSON
        save                            Сохранить данные всех пользователей
        logout                          Сохранить данные и выйти из учетной записи
      Общие команды: help, exit (сохранить и завершить).
      --category можно повторять. Даты фильтра включены в период.
      Суммы: 100, 100.50 или 100,50. Бюджеты действуют за всю историю.
      Пример: expense "Еда" 300 2026-01-15 "Обед"
      Пример: report expense --category "Еда" --category "Такси"
      """;

  @FunctionalInterface
  public interface PasswordReader {
    char[] read() throws IOException;
  }

  private final FinanceService service;
  private final BufferedReader input;
  private final PrintWriter out;
  private final PasswordReader passwords;
  private final WalletFiles walletFiles;
  private final Clock clock;
  private final Path dataDirectory;

  public Cli(
      FinanceService service,
      BufferedReader input,
      PrintWriter out,
      PasswordReader passwords,
      WalletFiles walletFiles,
      Clock clock,
      Path dataDirectory) {
    this.service = service;
    this.input = input;
    this.out = out;
    this.passwords = passwords;
    this.walletFiles = walletFiles;
    this.clock = clock;
    this.dataDirectory = dataDirectory.toAbsolutePath().normalize();
  }

  public void run() throws IOException {
    out.println("Личные финансы. help - справка. Все суммы в одной условной валюте.");
    while (true) {
      out.print((service.currentLogin() == null ? "guest" : service.currentLogin()) + "> ");
      out.flush();
      String line = input.readLine();
      if (line == null) {
        synchronized (service) {
          service.save();
        }
        out.println("Данные сохранены. Ввод завершен.");
        out.flush();
        return;
      }
      try {
        if (!execute(CommandLine.parse(line))) return;
      } catch (FinanceException | DateTimeParseException | InvalidPathException e) {
        out.println("Ошибка: " + e.getMessage());
      } catch (IOException e) {
        out.println(
            "Ошибка файла: "
                + e.getMessage()
                + " Данные в памяти сохранены. Исправьте путь или доступ и повторите команду.");
      }
      out.flush();
    }
  }

  private boolean execute(List<String> args) throws IOException {
    if (args.isEmpty()) return true;
    switch (args.get(0)) {
      case "help" -> {
        count(args, 1, 1);
        out.print(HELP);
      }
      case "exit" -> {
        count(args, 1, 1);
        service.save();
        out.println("Данные сохранены. До свидания.");
        out.flush();
        return false;
      }
      case "register", "login" -> {
        count(args, 2, 2);
        out.print("Пароль: ");
        out.flush();
        char[] password = passwords.read();
        if (password == null) throw new FinanceException("Ввод пароля отменен.");
        try {
          if (args.get(0).equals("register")) {
            service.register(args.get(1), password);
            out.println("Пользователь создан. Выполните login.");
          } else {
            service.login(args.get(1), password);
            out.println("Вход выполнен.");
            alerts();
          }
        } finally {
          Arrays.fill(password, '\0');
        }
      }
      case "logout" -> {
        count(args, 1, 1);
        service.logout();
        out.println("Данные сохранены. Вы вышли из учетной записи.");
      }
      case "save" -> {
        count(args, 1, 1);
        service.wallet();
        service.save();
        out.println("Данные сохранены.");
      }
      case "category" -> category(args);
      case "categories" -> {
        count(args, 1, 1);
        Wallet wallet = service.wallet();
        if (wallet.categories().isEmpty())
          out.println("Категорий пока нет. Используйте category add.");
        wallet
            .categories()
            .forEach(
                c ->
                    out.println(
                        c.kind()
                            + " | "
                            + c.name()
                            + " | бюджет: "
                            + (c.budget() == null ? "не задан" : c.budget())));
      }
      case "budget" -> {
        count(args, 3, 3);
        service.budget(args.get(1), args.get(2).equals("off") ? null : Money.parse(args.get(2)));
        out.println("Бюджет обновлен.");
        alerts();
      }
      case "income", "expense" -> {
        count(args, 3, 5);
        service.add(
            kind(args.get(0)),
            args.get(1),
            Money.parse(args.get(2)),
            args.size() >= 4 ? date(args.get(3)) : LocalDate.now(clock),
            args.size() == 5 ? args.get(4) : "");
        out.println("Операция добавлена.");
        alerts();
      }
      case "transfer" -> {
        count(args, 3, 4);
        service.transfer(
            args.get(1), Money.parse(args.get(2)), args.size() == 4 ? args.get(3) : "");
        out.println("Перевод выполнен. Расход отправителя и доход получателя добавлены.");
        alerts();
      }
      case "report", "history" -> report(args);
      case "export" -> {
        count(args, 3, 3);
        Wallet wallet = service.wallet();
        Path path = outputPath(args.get(2));
        switch (args.get(1)) {
          case "json" -> walletFiles.exportJson(path, wallet);
          case "csv" -> walletFiles.exportCsv(path, wallet);
          default -> throw new FinanceException("Формат экспорта: json или csv.");
        }
        out.println("Файл сохранен: " + path);
      }
      case "import" -> {
        count(args, 4, 4);
        service.wallet();
        if (!args.get(1).equals("json") || !args.get(3).equals("--replace")) {
          throw new FinanceException(
              "Используйте import json \"путь\" --replace. Команда заменяет ваш кошелек.");
        }
        service.importWallet(walletFiles.importJson(Path.of(args.get(2))));
        out.println("Кошелек заменен снимком. Исторические переводы повторно не выполняются.");
        alerts();
      }
      default -> throw new FinanceException("Неизвестная команда. Введите help.");
    }
    return true;
  }

  private void category(List<String> args) {
    count(args, 4, 5);
    Kind kind = kind(args.get(2));
    switch (args.get(1)) {
      case "add" -> {
        count(args, 4, 4);
        service.addCategory(kind, args.get(3));
      }
      case "rename" -> {
        count(args, 5, 5);
        service.renameCategory(kind, args.get(3), args.get(4));
      }
      case "delete" -> {
        count(args, 4, 4);
        service.deleteCategory(kind, args.get(3));
      }
      default -> throw new FinanceException("Действие категории: add, rename или delete.");
    }
    out.println("Категории обновлены.");
  }

  private void report(List<String> args) throws IOException {
    Wallet wallet = service.wallet();
    Kind kind = null;
    int index = 1;
    if (index < args.size() && !args.get(index).startsWith("--")) kind = kind(args.get(index++));
    LocalDate from = null;
    LocalDate to = null;
    Path file = null;
    List<String> names = new ArrayList<>();
    while (index < args.size()) {
      String option = args.get(index++);
      if (index == args.size()) throw new FinanceException("Не указано значение " + option + ".");
      String value = args.get(index++);
      switch (option) {
        case "--category" -> names.add(value);
        case "--from" -> {
          if (from != null) throw new FinanceException("Повтор --from.");
          from = date(value);
        }
        case "--to" -> {
          if (to != null) throw new FinanceException("Повтор --to.");
          to = date(value);
        }
        case "--file" -> {
          if (file != null) throw new FinanceException("Повтор --file.");
          file = outputPath(value);
        }
        default -> throw new FinanceException("Неизвестный параметр: " + option + ".");
      }
    }
    Statistics.Summary selected = Statistics.calculate(wallet, kind, names, from, to);
    String content =
        args.get(0).equals("report")
            ? Reports.summary(wallet, selected)
            : Reports.history(wallet, selected);
    if (file == null) out.print(content);
    else {
      JsonFiles.atomicWrite(file, content);
      out.println("Отчет сохранен: " + file);
    }
  }

  private Path outputPath(String value) throws IOException {
    Path path = Path.of(value).toAbsolutePath().normalize();
    if (path.startsWith(dataDirectory))
      throw new FinanceException("Отчеты сохраняются вне каталога данных приложения.");
    if (Files.exists(path)) throw new FinanceException("Файл уже существует. Укажите новый путь.");
    // Resolve existing parents to prevent writing into data through a directory junction.
    Path parent = path.getParent();
    while (parent != null && !Files.exists(parent)) parent = parent.getParent();
    if (parent != null
        && Files.exists(dataDirectory)
        && parent.toRealPath().startsWith(dataDirectory.toRealPath())) {
      throw new FinanceException("Путь ведет в каталог данных приложения.");
    }
    return path;
  }

  private void alerts() {
    Statistics.alerts(service.wallet()).forEach(message -> out.println("Внимание: " + message));
  }

  private static Kind kind(String value) {
    return switch (value) {
      case "income" -> Kind.INCOME;
      case "expense" -> Kind.EXPENSE;
      default -> throw new FinanceException("Тип категории: income или expense.");
    };
  }

  private static LocalDate date(String value) {
    if (!value.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}"))
      throw new FinanceException("Дата в формате YYYY-MM-DD.");
    try {
      LocalDate result = LocalDate.parse(value);
      if (result.getYear() == 0) throw new FinanceException("Год начинается с 0001.");
      return result;
    } catch (DateTimeParseException e) {
      throw new FinanceException("Несуществующая дата: " + value + ".");
    }
  }

  private static void count(List<String> args, int min, int max) {
    if (args.size() < min || args.size() > max)
      throw new FinanceException(
          "Неверное число аргументов. Введите help. Названия с пробелами заключайте в кавычки.");
  }
}
