package ru.finance.infra;

import java.io.IOException;
import java.nio.file.Path;
import ru.finance.core.FinanceException;
import ru.finance.core.Model.Category;
import ru.finance.core.Model.Transaction;
import ru.finance.core.Model.Wallet;

/** Portable wallet snapshots (without credentials) and CSV transaction reports. */
public final class WalletFiles {
  public record Snapshot(int version, Wallet wallet) {
    public Snapshot {
      if (version != 1 || wallet == null)
        throw new FinanceException("Некорректный снимок кошелька.");
    }
  }

  public void exportJson(Path path, Wallet wallet) throws IOException {
    JsonFiles.write(path, new Snapshot(1, wallet));
  }

  public Wallet importJson(Path path) throws IOException {
    return JsonFiles.read(path, Snapshot.class).wallet();
  }

  public void exportCsv(Path path, Wallet wallet) throws IOException {
    StringBuilder csv =
        new StringBuilder("date,type,category,amount,note,counterparty,transfer_id\r\n");
    for (Transaction t : wallet.transactions()) {
      Category c = wallet.categoryById(t.categoryId());
      csv.append(t.date())
          .append(',')
          .append(c.kind())
          .append(',')
          .append(cell(c.name()))
          .append(',')
          .append(t.amount().toPlainString())
          .append(',')
          .append(cell(t.note()))
          .append(',')
          .append(cell(t.counterparty()))
          .append(',')
          .append(cell(t.transferId()))
          .append("\r\n");
    }
    JsonFiles.atomicWrite(path, csv.toString());
  }

  private static String cell(String value) {
    if (value == null) return "\"\"";
    // Spreadsheet applications can interpret these prefixes as formulas.
    if (value.matches("^[=+@-].*")) value = "'" + value;
    return "\"" + value.replace("\"", "\"\"") + "\"";
  }
}
