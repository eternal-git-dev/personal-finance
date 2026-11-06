package ru.finance.core;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import ru.finance.core.Model.Category;
import ru.finance.core.Model.Kind;
import ru.finance.core.Model.Transaction;
import ru.finance.core.Model.Wallet;

/** Pure calculations over a wallet, including category and inclusive date filters. */
public final class Statistics {
  private Statistics() {}

  public record Summary(
      BigDecimal income,
      BigDecimal expense,
      Map<String, BigDecimal> byCategory,
      List<Transaction> transactions) {
    public BigDecimal balance() {
      return income.subtract(expense);
    }
  }

  public static Summary calculate(
      Wallet wallet, Kind kind, List<String> names, LocalDate from, LocalDate to) {
    if (from != null && to != null && from.isAfter(to))
      throw new FinanceException("Начало периода позже окончания.");
    Set<String> selected = new HashSet<>();
    if (!names.isEmpty()) {
      if (kind == null)
        throw new FinanceException("Для выбора категорий укажите income или expense.");
      for (String name : names) selected.add(wallet.category(kind, name).id());
    }
    Map<String, BigDecimal> totals = new LinkedHashMap<>();
    for (Category c : wallet.categories()) {
      if ((kind == null || c.kind() == kind) && (selected.isEmpty() || selected.contains(c.id()))) {
        totals.put(c.id(), Money.ZERO);
      }
    }
    BigDecimal income = Money.ZERO;
    BigDecimal expense = Money.ZERO;
    List<Transaction> matches = new ArrayList<>();
    for (Transaction t : wallet.transactions()) {
      if (!totals.containsKey(t.categoryId())
          || (from != null && t.date().isBefore(from))
          || (to != null && t.date().isAfter(to))) continue;
      totals.put(t.categoryId(), totals.get(t.categoryId()).add(t.amount()));
      if (wallet.categoryById(t.categoryId()).kind() == Kind.INCOME)
        income = income.add(t.amount());
      else expense = expense.add(t.amount());
      matches.add(t);
    }
    return new Summary(
        income, expense, java.util.Collections.unmodifiableMap(totals), List.copyOf(matches));
  }

  public static Summary all(Wallet wallet) {
    return calculate(wallet, null, List.of(), null, null);
  }

  public static List<String> alerts(Wallet wallet) {
    Summary summary = all(wallet);
    List<String> alerts = new ArrayList<>();
    for (Category c : wallet.categories()) {
      if (c.budget() == null) continue;
      BigDecimal spent = summary.byCategory().get(c.id());
      if (spent.compareTo(c.budget()) > 0) {
        alerts.add(
            "Превышен бюджет категории " + c.name() + " на " + spent.subtract(c.budget()) + ".");
      } else if (spent.signum() > 0 && spent.compareTo(c.budget()) == 0) {
        alerts.add("Бюджет категории " + c.name() + " исчерпан.");
      } else if (spent.signum() > 0
          && spent.compareTo(c.budget().multiply(new BigDecimal("0.8"))) >= 0) {
        alerts.add("Использовано не менее 80% бюджета категории " + c.name() + ".");
      }
    }
    if (summary.balance().signum() < 0)
      alerts.add("Расходы превысили доходы на " + summary.balance().negate() + ".");
    if (summary.balance().signum() == 0) alerts.add("Баланс кошелька равен нулю.");
    return List.copyOf(alerts);
  }
}
