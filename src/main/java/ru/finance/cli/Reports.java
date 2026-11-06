package ru.finance.cli;

import java.util.Locale;
import ru.finance.core.Model.Category;
import ru.finance.core.Model.Transaction;
import ru.finance.core.Model.Wallet;
import ru.finance.core.Statistics;
import ru.finance.core.Statistics.Summary;

/** Human-readable report formatting, independent of interactive input. */
public final class Reports {
  private Reports() {}

  public static String summary(Wallet wallet, Summary selected) {
    StringBuilder out = new StringBuilder();
    out.append("Доходы выборки: ").append(selected.income()).append('\n');
    out.append("Расходы выборки: ").append(selected.expense()).append('\n');
    out.append("Разница по выборке: ").append(selected.balance()).append('\n');
    out.append("Текущий баланс кошелька: ").append(Statistics.all(wallet).balance()).append('\n');
    if (selected.transactions().isEmpty())
      out.append("В выбранных категориях и периоде нет операций.\n");
    out.append(
        String.format(Locale.ROOT, "%-8s | %-24s | %16s%n", "Тип", "Категория", "Сумма выборки"));
    selected
        .byCategory()
        .forEach(
            (id, amount) -> {
              Category c = wallet.categoryById(id);
              out.append(
                  String.format(Locale.ROOT, "%-8s | %-24s | %16s%n", c.kind(), c.name(), amount));
            });
    out.append("Бюджеты за всю историю (не зависят от фильтра отчета):\n");
    Summary all = Statistics.all(wallet);
    boolean any = false;
    for (Category c : wallet.categories()) {
      if (c.budget() == null) continue;
      any = true;
      out.append(c.name())
          .append(": лимит ")
          .append(c.budget())
          .append(", потрачено ")
          .append(all.byCategory().get(c.id()))
          .append(", остаток ")
          .append(c.budget().subtract(all.byCategory().get(c.id())))
          .append('\n');
    }
    if (!any) out.append("Бюджеты не установлены.\n");
    Statistics.alerts(wallet).forEach(alert -> out.append("Внимание: ").append(alert).append('\n'));
    return out.toString();
  }

  public static String history(Wallet wallet, Summary selected) {
    if (selected.transactions().isEmpty())
      return "В выбранных категориях и периоде нет операций.\n";
    StringBuilder out =
        new StringBuilder(
            "Дата | Тип | Категория | Сумма | Комментарий | Контрагент | ID перевода\n");
    for (Transaction t : selected.transactions()) {
      Category c = wallet.categoryById(t.categoryId());
      out.append(t.date())
          .append(" | ")
          .append(c.kind())
          .append(" | ")
          .append(c.name())
          .append(" | ")
          .append(t.amount())
          .append(" | ")
          .append(t.note())
          .append(" | ")
          .append(t.counterparty() == null ? "" : t.counterparty())
          .append(" | ")
          .append(t.transferId() == null ? "" : t.transferId())
          .append('\n');
    }
    return out.toString();
  }
}
