package ru.finance.core;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import ru.finance.core.Model.Account;
import ru.finance.core.Model.Category;
import ru.finance.core.Model.Kind;
import ru.finance.core.Model.State;
import ru.finance.core.Model.Transaction;
import ru.finance.core.Model.Wallet;

/** Application use cases and session ownership. All mutations take place in memory. */
public final class FinanceService {
  private final StateRepository repository;
  private final PasswordHasher passwords;
  private final Clock clock;
  private State state;
  private String currentLogin;

  public FinanceService(StateRepository repository, PasswordHasher passwords, Clock clock)
      throws IOException {
    this.repository = repository;
    this.passwords = passwords;
    this.clock = clock;
    state = repository.load();
  }

  public synchronized String currentLogin() {
    return currentLogin;
  }

  public synchronized void register(String rawLogin, char[] password) throws IOException {
    requireLoggedOut();
    String login = Model.login(rawLogin);
    if (state.accounts().containsKey(login)) throw new FinanceException("Логин уже занят.");
    if (password == null
        || password.length < 8
        || password.length > 128
        || new String(password).isBlank())
      throw new FinanceException("Пароль: от 8 до 128 символов, не только пробелы.");
    Map<String, Account> accounts = new LinkedHashMap<>(state.accounts());
    accounts.put(login, new Account(login, passwords.hash(password), Wallet.empty()));
    State next = new State(1, accounts);
    repository.save(next);
    state = next;
  }

  public synchronized void login(String rawLogin, char[] password) throws IOException {
    requireLoggedOut();
    String login = Model.login(rawLogin);
    State loaded = repository.load();
    Account account = loaded.accounts().get(login);
    if (account == null
        || password == null
        || password.length > 128
        || !passwords.matches(password, account.passwordHash())) {
      throw new FinanceException("Неверный логин или пароль.");
    }
    state = loaded;
    currentLogin = login;
  }

  public synchronized Wallet wallet() {
    requireLoggedIn();
    return state.accounts().get(currentLogin).wallet();
  }

  public synchronized void save() throws IOException {
    repository.save(state);
  }

  public synchronized void logout() throws IOException {
    requireLoggedIn();
    save();
    currentLogin = null;
  }

  public synchronized void addCategory(Kind kind, String name) {
    Wallet wallet = wallet();
    Category category = new Category(id(), name, kind, null);
    List<Category> categories = new ArrayList<>(wallet.categories());
    categories.add(category);
    replaceWallet(new Wallet(categories, wallet.transactions()));
  }

  public synchronized void renameCategory(Kind kind, String name, String newName) {
    Wallet wallet = wallet();
    Category old = wallet.category(kind, name);
    replaceCategory(new Category(old.id(), newName, kind, old.budget()));
  }

  public synchronized void deleteCategory(Kind kind, String name) {
    Wallet wallet = wallet();
    Category old = wallet.category(kind, name);
    if (wallet.transactions().stream().anyMatch(t -> t.categoryId().equals(old.id()))) {
      throw new FinanceException("Нельзя удалить категорию с операциями. Можно переименовать ее.");
    }
    replaceWallet(
        new Wallet(
            wallet.categories().stream().filter(c -> !c.id().equals(old.id())).toList(),
            wallet.transactions()));
  }

  public synchronized void budget(String name, BigDecimal amount) {
    Category old = wallet().category(Kind.EXPENSE, name);
    replaceCategory(new Category(old.id(), old.name(), old.kind(), amount));
  }

  public synchronized void add(
      Kind kind, String categoryName, BigDecimal amount, LocalDate date, String note) {
    Wallet wallet = wallet();
    Category category = wallet.category(kind, categoryName);
    validateDate(date);
    replaceWallet(
        append(wallet, new Transaction(id(), category.id(), amount, date, note, null, null)));
  }

  public synchronized void transfer(String rawRecipient, BigDecimal amount, String note) {
    Wallet sender = wallet();
    String recipientLogin = Model.login(rawRecipient);
    if (recipientLogin.equals(currentLogin))
      throw new FinanceException("Перевод самому себе недоступен.");
    Account recipient = state.accounts().get(recipientLogin);
    if (recipient == null) throw new FinanceException("Получатель не найден.");
    amount = Money.positive(amount);
    if (Statistics.all(sender).balance().compareTo(amount) < 0)
      throw new FinanceException("Недостаточно средств для перевода.");
    sender = withTransferCategory(sender, Kind.EXPENSE);
    Wallet receiver = withTransferCategory(recipient.wallet(), Kind.INCOME);
    String transferId = id();
    LocalDate today = LocalDate.now(clock);
    sender =
        append(
            sender,
            new Transaction(
                id(),
                sender.category(Kind.EXPENSE, "Переводы").id(),
                amount,
                today,
                note,
                recipientLogin,
                transferId));
    receiver =
        append(
            receiver,
            new Transaction(
                id(),
                receiver.category(Kind.INCOME, "Переводы").id(),
                amount,
                today,
                note,
                currentLogin,
                transferId));
    Map<String, Account> accounts = new LinkedHashMap<>(state.accounts());
    accounts.put(currentLogin, accounts.get(currentLogin).withWallet(sender));
    accounts.put(recipientLogin, recipient.withWallet(receiver));
    state = new State(1, accounts);
  }

  /** Import replaces this wallet only. Historical transfers never execute again. */
  public synchronized void importWallet(Wallet imported) {
    requireLoggedIn();
    imported.transactions().forEach(t -> validateDate(t.date()));
    replaceWallet(imported);
  }

  private void validateDate(LocalDate date) {
    if (date == null || date.isAfter(LocalDate.now(clock)))
      throw new FinanceException("Дата операции не может быть в будущем.");
  }

  private static Wallet withTransferCategory(Wallet wallet, Kind kind) {
    if (wallet.categories().stream()
        .anyMatch(c -> c.kind() == kind && c.name().equalsIgnoreCase("Переводы"))) return wallet;
    List<Category> categories = new ArrayList<>(wallet.categories());
    categories.add(new Category(id(), "Переводы", kind, null));
    return new Wallet(categories, wallet.transactions());
  }

  private static Wallet append(Wallet wallet, Transaction transaction) {
    List<Transaction> transactions = new ArrayList<>(wallet.transactions());
    transactions.add(transaction);
    return new Wallet(wallet.categories(), transactions);
  }

  private void replaceCategory(Category category) {
    Wallet wallet = wallet();
    replaceWallet(
        new Wallet(
            wallet.categories().stream()
                .map(c -> c.id().equals(category.id()) ? category : c)
                .toList(),
            wallet.transactions()));
  }

  private void replaceWallet(Wallet wallet) {
    requireLoggedIn();
    Map<String, Account> accounts = new LinkedHashMap<>(state.accounts());
    accounts.put(currentLogin, accounts.get(currentLogin).withWallet(wallet));
    state = new State(1, accounts);
  }

  private void requireLoggedIn() {
    if (currentLogin == null) throw new FinanceException("Сначала выполните login.");
  }

  private void requireLoggedOut() {
    if (currentLogin != null) throw new FinanceException("Сначала выполните logout.");
  }

  private static String id() {
    return UUID.randomUUID().toString();
  }
}
