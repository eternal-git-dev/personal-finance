package ru.finance.core;

/** Credential hashing port, implemented with PBKDF2 in the infrastructure layer. */
public interface PasswordHasher {
  String hash(char[] password);

  boolean matches(char[] password, String encoded);
}
