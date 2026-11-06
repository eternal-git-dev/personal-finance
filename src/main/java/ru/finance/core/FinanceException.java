package ru.finance.core;

/** An expected validation or business-rule error safe to show in the CLI. */
public final class FinanceException extends RuntimeException {
  public FinanceException(String message) {
    super(message);
  }
}
