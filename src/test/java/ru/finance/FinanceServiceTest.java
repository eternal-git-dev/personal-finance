package ru.finance;

import static org.junit.jupiter.api.Assertions.*;
import static ru.finance.TestSupport.*;
import static ru.finance.core.Model.Kind.*;

import java.io.IOException;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import ru.finance.core.FinanceException;
import ru.finance.core.FinanceService;
import ru.finance.core.Model;
import ru.finance.core.Money;
import ru.finance.core.Statistics;

class FinanceServiceTest {
  MemoryRepository repository;
  FinanceService app;

  @BeforeEach
  void setup() throws IOException {
    repository = new MemoryRepository();
    app = signedIn(repository);
  }

  private void income(String amount) {
    if (app.wallet().categories().stream().noneMatch(c -> c.name().equals("Зарплата")))
      app.addCategory(INCOME, "Зарплата");
    app.add(INCOME, "Зарплата", Money.parse(amount), TODAY, "");
  }

  @Test
  void assignmentExampleHasExactTotalsAndBudgets() {
    income("20000");
    income("40000");
    app.addCategory(INCOME, "Бонус");
    app.add(INCOME, "Бонус", Money.parse("3000"), TODAY, "");
    for (String category : List.of("Еда", "Развлечения", "Коммунальные услуги", "Такси"))
      app.addCategory(EXPENSE, category);
    app.add(EXPENSE, "Еда", Money.parse("300"), TODAY, "");
    app.add(EXPENSE, "Еда", Money.parse("500"), TODAY, "");
    app.add(EXPENSE, "Развлечения", Money.parse("3000"), TODAY, "");
    app.add(EXPENSE, "Коммунальные услуги", Money.parse("3000"), TODAY, "");
    app.add(EXPENSE, "Такси", Money.parse("1500"), TODAY, "");
    app.budget("Еда", Money.parse("4000"));
    app.budget("Развлечения", Money.parse("3000"));
    app.budget("Коммунальные услуги", Money.parse("2500"));
    var summary = Statistics.all(app.wallet());
    assertEquals(Money.parse("63000"), summary.income());
    assertEquals(Money.parse("8300"), summary.expense());
    assertEquals(Money.parse("54700"), summary.balance());
    assertEquals(
        Money.parse("60000"),
        Statistics.calculate(app.wallet(), INCOME, List.of("Зарплата"), null, null).income());
    var food = app.wallet().category(EXPENSE, "Еда");
    assertEquals(Money.parse("3200"), food.budget().subtract(summary.byCategory().get(food.id())));
    String report = ru.finance.cli.Reports.summary(app.wallet(), summary);
    assertTrue(report.contains("остаток -500.00"));
    assertTrue(report.contains("остаток 0.00"));
  }

  @Test
  void authenticationIsRequired() throws IOException {
    app.logout();
    assertThrows(FinanceException.class, app::wallet);
    assertThrows(FinanceException.class, () -> app.addCategory(EXPENSE, "Еда"));
  }

  @Test
  void wrongPasswordDoesNotOpenSession() throws IOException {
    app.logout();
    assertThrows(FinanceException.class, () -> app.login("alice", "incorrect".toCharArray()));
    assertNull(app.currentLogin());
    app.login("ALICE", PASSWORD);
    assertEquals("alice", app.currentLogin());
  }

  @Test
  void usersHaveIsolatedWallets() throws IOException {
    income("100");
    app.logout();
    app.register("bob", PASSWORD);
    app.login("bob", PASSWORD);
    assertTrue(app.wallet().transactions().isEmpty());
    app.logout();
    app.login("alice", PASSWORD);
    assertEquals(Money.parse("100"), Statistics.all(app.wallet()).balance());
  }

  @Test
  void duplicateLoginAndWeakPasswordAreRejected() throws IOException {
    app.logout();
    assertThrows(FinanceException.class, () -> app.register("ALICE", PASSWORD));
    assertThrows(FinanceException.class, () -> app.register("bob", "short".toCharArray()));
    assertThrows(FinanceException.class, () -> app.register("../bob", PASSWORD));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {"", "-1", "1.001", "NaN", "Infinity", "1e3", "1000000000000", " 1", "1,000.0"})
  void invalidMoneyIsRejected(String text) {
    assertThrows(FinanceException.class, () -> Money.parse(text));
  }

  @Test
  void decimalAmountsAreExact() {
    income("0,10");
    income("0.20");
    assertEquals(new BigDecimal("0.30"), Statistics.all(app.wallet()).income());
  }

  @Test
  void zeroOperationsAndFutureDatesAreRejectedWithoutMutation() {
    app.addCategory(EXPENSE, "Еда");
    assertThrows(FinanceException.class, () -> app.add(EXPENSE, "Еда", Money.ZERO, TODAY, ""));
    assertThrows(
        FinanceException.class,
        () -> app.add(EXPENSE, "Еда", Money.parse("1"), TODAY.plusDays(1), ""));
    assertTrue(app.wallet().transactions().isEmpty());
  }

  @Test
  void unknownCategoryIsNotCreatedImplicitly() {
    assertThrows(
        FinanceException.class, () -> app.add(EXPENSE, "Нет", Money.parse("1"), TODAY, ""));
    assertThrows(
        FinanceException.class,
        () -> Statistics.calculate(app.wallet(), EXPENSE, List.of("Нет"), null, null));
  }

  @Test
  void multipleCategoriesDatesAndDuplicatesAreHandled() {
    for (String name : List.of("Еда", "Такси", "Кино")) app.addCategory(EXPENSE, name);
    app.add(EXPENSE, "Еда", Money.parse("10"), TODAY.minusDays(1), "");
    app.add(EXPENSE, "Еда", Money.parse("20"), TODAY, "");
    app.add(EXPENSE, "Такси", Money.parse("30"), TODAY, "");
    app.add(EXPENSE, "Кино", Money.parse("99"), TODAY, "");
    var result =
        Statistics.calculate(app.wallet(), EXPENSE, List.of("Еда", "Такси", "Еда"), TODAY, TODAY);
    assertEquals(Money.parse("50"), result.expense());
    assertEquals(2, result.transactions().size());
    assertThrows(
        FinanceException.class,
        () -> Statistics.calculate(app.wallet(), null, List.of(), TODAY, TODAY.minusDays(1)));
  }

  @Test
  void categoryRenamePreservesHistoryAndBudget() {
    app.addCategory(EXPENSE, "Еда");
    app.budget("Еда", Money.parse("100"));
    app.add(EXPENSE, "Еда", Money.parse("10"), TODAY, "");
    app.renameCategory(EXPENSE, "Еда", "Продукты");
    assertEquals(Money.parse("100"), app.wallet().category(EXPENSE, "Продукты").budget());
    assertEquals(
        Money.parse("10"),
        Statistics.calculate(app.wallet(), EXPENSE, List.of("Продукты"), null, null).expense());
    assertThrows(FinanceException.class, () -> app.deleteCategory(EXPENSE, "Продукты"));
  }

  @Test
  void duplicateNamesAreRejectedAndUnusedCategoriesCanBeRemoved() {
    app.addCategory(EXPENSE, "Еда");
    assertThrows(FinanceException.class, () -> app.addCategory(EXPENSE, "еда"));
    assertThrows(FinanceException.class, () -> app.addCategory(EXPENSE, " "));
    app.addCategory(EXPENSE, "Такси");
    assertThrows(FinanceException.class, () -> app.renameCategory(EXPENSE, "Такси", "Еда"));
    app.deleteCategory(EXPENSE, "Такси");
    assertEquals(1, app.wallet().categories().size());
  }

  @Test
  void budgetsCanBeChangedRemovedAndSetToZero() {
    app.addCategory(EXPENSE, "Еда");
    app.budget("Еда", Money.parse("100"));
    app.budget("Еда", Money.ZERO);
    app.add(EXPENSE, "Еда", Money.parse("1"), TODAY, "");
    assertTrue(
        Statistics.alerts(app.wallet()).stream().anyMatch(s -> s.contains("Превышен бюджет")));
    app.budget("Еда", null);
    assertNull(app.wallet().category(EXPENSE, "Еда").budget());
    assertThrows(FinanceException.class, () -> app.budget("Еда", new BigDecimal("-1")));
  }

  @Test
  void alertsCoverEightyPercentExhaustionOverspendAndZeroBalance() {
    assertTrue(Statistics.alerts(app.wallet()).get(0).contains("нулю"));
    income("100");
    app.addCategory(EXPENSE, "Еда");
    app.budget("Еда", Money.parse("100"));
    app.add(EXPENSE, "Еда", Money.parse("80"), TODAY, "");
    assertTrue(Statistics.alerts(app.wallet()).stream().anyMatch(s -> s.contains("80%")));
    app.add(EXPENSE, "Еда", Money.parse("20"), TODAY, "");
    assertTrue(Statistics.alerts(app.wallet()).stream().anyMatch(s -> s.contains("исчерпан")));
    app.add(EXPENSE, "Еда", Money.parse("1"), TODAY, "");
    assertTrue(
        Statistics.alerts(app.wallet()).stream()
            .anyMatch(s -> s.contains("Расходы превысили доходы")));
  }

  @Test
  void transferCreatesLinkedEntriesAndSurvivesRelogin() throws IOException {
    app.logout();
    app.register("bob", PASSWORD);
    app.login("alice", PASSWORD);
    income("100");
    app.transfer("BOB", Money.parse("40"), "Подарок");
    assertEquals(Money.parse("60"), Statistics.all(app.wallet()).balance());
    var sent = app.wallet().transactions().get(1);
    app.logout();
    app.login("bob", PASSWORD);
    var received = app.wallet().transactions().get(0);
    assertEquals(Money.parse("40"), Statistics.all(app.wallet()).income());
    assertEquals(sent.transferId(), received.transferId());
    assertEquals("alice", received.counterparty());
    assertEquals("bob", sent.counterparty());
  }

  @Test
  void invalidTransfersDoNotMutateEitherWallet() throws IOException {
    app.logout();
    app.register("bob", PASSWORD);
    app.login("alice", PASSWORD);
    income("10");
    var before = app.wallet();
    assertThrows(FinanceException.class, () -> app.transfer("alice", Money.parse("1"), ""));
    assertThrows(FinanceException.class, () -> app.transfer("absent", Money.parse("1"), ""));
    assertThrows(FinanceException.class, () -> app.transfer("bob", Money.parse("11"), ""));
    assertThrows(
        FinanceException.class, () -> app.transfer("bob", Money.parse("1"), "x".repeat(301)));
    assertEquals(before, app.wallet());
    app.logout();
    app.login("bob", PASSWORD);
    assertTrue(app.wallet().transactions().isEmpty());
  }

  @Test
  void failedSaveKeepsSessionAndUnsavedWallet() {
    income("12");
    repository.failSave = true;
    assertThrows(IOException.class, app::logout);
    assertEquals("alice", app.currentLogin());
    assertEquals(Money.parse("12"), Statistics.all(app.wallet()).income());
  }

  @Test
  void modelRejectsDanglingCategoryAndDuplicateTransactions() {
    var transaction =
        new Model.Transaction("id", "missing", Money.parse("1"), TODAY, "", null, null);
    assertThrows(FinanceException.class, () -> new Model.Wallet(List.of(), List.of(transaction)));
    var category = new Model.Category("missing", "Еда", EXPENSE, null);
    assertThrows(
        FinanceException.class,
        () -> new Model.Wallet(List.of(category), List.of(transaction, transaction)));
  }
}
