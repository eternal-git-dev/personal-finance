package ru.finance.cli;

import java.util.ArrayList;
import java.util.List;
import ru.finance.core.FinanceException;

/** Small tokenizer with quoted arguments and literal Windows backslashes. */
public final class CommandLine {
  private CommandLine() {}

  public static List<String> parse(String line) {
    List<String> result = new ArrayList<>();
    StringBuilder token = new StringBuilder();
    char quote = 0;
    boolean started = false;
    for (char c : line.toCharArray()) {
      if (quote != 0) {
        if (c == quote) quote = 0;
        else token.append(c);
      } else if (c == '"' || c == '\'') {
        quote = c;
        started = true;
      } else if (Character.isWhitespace(c)) {
        if (started) {
          result.add(token.toString());
          token.setLength(0);
          started = false;
        }
      } else {
        token.append(c);
        started = true;
      }
    }
    if (quote != 0) throw new FinanceException("Незакрытые кавычки.");
    if (started) result.add(token.toString());
    return List.copyOf(result);
  }
}
