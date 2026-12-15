package ru.finance;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import ru.finance.core.FinanceException;
import ru.finance.core.Money;

/** Stateless balance calculator for container deployments. */
public final class BalanceServer {
  private static final Pattern PATH = Pattern.compile("/balance/([^/]+)/([^/]+)");

  private BalanceServer() {}

  public static void main(String[] args) throws IOException {
    HttpServer server = HttpServer.create(new InetSocketAddress(8080), 32);
    server.createContext("/", BalanceServer::handle);
    server.start();
  }

  private static void handle(HttpExchange exchange) throws IOException {
    try (exchange) {
      Matcher path = PATH.matcher(exchange.getRequestURI().getPath());
      if (!exchange.getRequestMethod().equals("GET")) {
        exchange.getResponseHeaders().set("Allow", "GET");
        respond(exchange, 405, "Use GET");
      } else if (!path.matches()) {
        respond(exchange, 404, "GET /balance/{income}/{expense}");
      } else {
        try {
          var balance = Money.parse(path.group(1)).subtract(Money.parse(path.group(2)));
          respond(exchange, 200, balance.toPlainString());
        } catch (FinanceException e) {
          respond(exchange, 400, e.getMessage());
        }
      }
    }
  }

  private static void respond(HttpExchange exchange, int status, String message)
      throws IOException {
    byte[] body = message.getBytes(StandardCharsets.UTF_8);
    exchange.getResponseHeaders().set("Content-Type", "text/plain; charset=utf-8");
    exchange.sendResponseHeaders(status, body.length);
    exchange.getResponseBody().write(body);
  }
}
