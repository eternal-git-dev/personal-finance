package ru.finance.core;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** Exact monetary values: at most two fractional digits, no floating-point arithmetic. */
public final class Money {
  public static final BigDecimal ZERO = new BigDecimal("0.00");
  public static final BigDecimal MAX = new BigDecimal("999999999999.99");

  private Money() {}

  public static BigDecimal parse(String value) {
    if (value == null || !value.matches("[0-9]{1,12}([.,][0-9]{1,2})?")) {
      throw new FinanceException(
          "Введите сумму от 0 до " + MAX + ", не более двух знаков после запятой.");
    }
    return nonNegative(new BigDecimal(value.replace(',', '.')));
  }

  public static BigDecimal nonNegative(BigDecimal value) {
    if (value == null || value.signum() < 0 || value.compareTo(MAX) > 0) {
      throw new FinanceException("Сумма вне допустимого диапазона: 0.." + MAX + ".");
    }
    try {
      return value.setScale(2, RoundingMode.UNNECESSARY);
    } catch (ArithmeticException e) {
      throw new FinanceException("Сумма содержит больше двух значащих знаков после запятой.");
    }
  }

  public static BigDecimal positive(BigDecimal value) {
    BigDecimal amount = nonNegative(value);
    if (amount.signum() == 0) {
      throw new FinanceException("Сумма операции больше нуля.");
    }
    return amount;
  }
}
