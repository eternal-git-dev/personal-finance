package ru.finance.core;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** Immutable domain objects. Constructors also validate data loaded from JSON. */
public final class Model {
  private Model() {}

  public enum Kind {
    INCOME,
    EXPENSE
  }

  public static String text(String value, String field, int max) {
    if (value == null
        || value.isBlank()
        || !value.equals(value.strip())
        || value.length() > max
        || value.chars().anyMatch(Character::isISOControl)) {
      throw new FinanceException(
          field
              + ": пустое значение, лишние пробелы, управляющие символы или превышена длина "
              + max
              + ".");
    }
    return value;
  }

  public static String login(String value) {
    if (value == null || !value.matches("[A-Za-z0-9_]{3,32}")) {
      throw new FinanceException("Логин: 3-32 латинские буквы, цифры или символ _.");
    }
    return value.toLowerCase(Locale.ROOT);
  }

  public record Category(String id, String name, Kind kind, BigDecimal budget) {
    public Category {
      text(id, "ID категории", 64);
      text(name, "Название категории", 80);
      Objects.requireNonNull(kind, "Тип категории");
      if (budget != null) {
        budget = Money.nonNegative(budget);
        if (kind != Kind.EXPENSE)
          throw new FinanceException("Бюджет доступен только для расходов.");
      }
    }
  }

  public record Transaction(
      String id,
      String categoryId,
      BigDecimal amount,
      LocalDate date,
      String note,
      String counterparty,
      String transferId) {
    public Transaction {
      text(id, "ID операции", 64);
      text(categoryId, "ID категории", 64);
      amount = Money.positive(amount);
      Objects.requireNonNull(date, "Дата операции");
      if (date.getYear() < 1 || date.getYear() > 9999)
        throw new FinanceException("Некорректный год.");
      if (note == null || note.length() > 300 || note.chars().anyMatch(Character::isISOControl)) {
        throw new FinanceException("Комментарий: до 300 символов без переводов строк.");
      }
      if ((counterparty == null) != (transferId == null))
        throw new FinanceException("Неполные данные перевода.");
      if (counterparty != null) {
        counterparty = login(counterparty);
        text(transferId, "ID перевода", 64);
      }
    }
  }

  public record Wallet(List<Category> categories, List<Transaction> transactions) {
    public Wallet {
      categories = List.copyOf(categories);
      transactions = List.copyOf(transactions);
      Set<String> ids = new HashSet<>();
      Set<String> names = new HashSet<>();
      for (Category c : categories) {
        if (!ids.add(c.id()) || !names.add(c.kind() + ":" + c.name().toLowerCase(Locale.ROOT))) {
          throw new FinanceException("Повтор категории в кошельке.");
        }
      }
      Set<String> transactionIds = new HashSet<>();
      for (Transaction t : transactions) {
        if (!ids.contains(t.categoryId()))
          throw new FinanceException("Операция ссылается на неизвестную категорию.");
        if (!transactionIds.add(t.id())) throw new FinanceException("Повтор ID операции.");
      }
    }

    public static Wallet empty() {
      return new Wallet(List.of(), List.of());
    }

    public Category category(Kind kind, String name) {
      return categories.stream()
          .filter(c -> c.kind() == kind && c.name().equalsIgnoreCase(name))
          .findFirst()
          .orElseThrow(() -> new FinanceException("Категория не найдена: " + name + "."));
    }

    public Category categoryById(String id) {
      return categories.stream().filter(c -> c.id().equals(id)).findFirst().orElseThrow();
    }
  }

  public record Account(String login, String passwordHash, Wallet wallet) {
    public Account {
      login = Model.login(login);
      if (passwordHash == null
          || !passwordHash.matches("pbkdf2\\$210000\\$[A-Za-z0-9+/]{22}==\\$[A-Za-z0-9+/]{43}=")) {
        throw new FinanceException("Некорректный формат хеша пароля.");
      }
      Objects.requireNonNull(wallet, "Кошелек");
    }

    public Account withWallet(Wallet newWallet) {
      return new Account(login, passwordHash, newWallet);
    }
  }

  public record State(int version, Map<String, Account> accounts) {
    public State {
      if (version != 1) throw new FinanceException("Неподдерживаемая версия файла данных.");
      accounts = java.util.Collections.unmodifiableMap(new LinkedHashMap<>(accounts));
      accounts.forEach(
          (key, value) -> {
            if (!key.equals(value.login()))
              throw new FinanceException("Логин не совпадает с ключом учетной записи.");
          });
    }

    public static State empty() {
      return new State(1, Map.of());
    }
  }
}
