package dev.demeng.pluginbase.redis;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.demeng.pluginbase.plugin.BasePlugin;
import dev.demeng.pluginbase.testing.PluginBaseTest;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import org.junit.jupiter.api.Test;

@PluginBaseTest
class RedisConnectionTest {

  @Test
  void connection_opensLazilyAndAuthenticatesWithoutHello() throws IOException {
    try (ServerSocket server = new ServerSocket(0, 50, InetAddress.getLoopbackAddress());
        Redis redis =
            new Redis(
                "server",
                RedisCredentials.of(
                    server.getInetAddress().getHostAddress(),
                    server.getLocalPort(),
                    "user",
                    "pass",
                    false))) {
      server.setSoTimeout(100);
      assertThatThrownBy(server::accept).isInstanceOf(SocketTimeoutException.class);

      redis.publishString("channel", "message");

      server.setSoTimeout(10_000);
      try (Socket socket = server.accept()) {
        socket.setSoTimeout(10_000);
        final BufferedReader reader =
            new BufferedReader(
                new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
        final String[] command = new String[7];
        for (int i = 0; i < command.length; i++) {
          command[i] = reader.readLine();
        }

        assertThat(command).containsExactly("*3", "$4", "AUTH", "$4", "user", "$4", "pass");
      }
    }
  }

  @Test
  void close_justBeforeSubscribing_doesNotReconnect(final BasePlugin plugin) throws IOException {
    try (ServerSocket server = new ServerSocket(0, 50, InetAddress.getLoopbackAddress())) {
      final CompletableFuture<Redis> redis = new CompletableFuture<>();
      // The worker logs this message once it is connected, right before it subscribes.
      final Handler handler =
          new Handler() {
            @Override
            public void publish(final LogRecord logRecord) {
              if (logRecord.getMessage().contains("connection established")) {
                redis.join().close();
              }
            }

            @Override
            public void flush() {}

            @Override
            public void close() {}
          };
      plugin.getLogger().addHandler(handler);

      try {
        redis.complete(
            new Redis(
                "server",
                RedisCredentials.of(
                    server.getInetAddress().getHostAddress(),
                    server.getLocalPort(),
                    null,
                    null,
                    false),
                "channel"));

        server.setSoTimeout(10_000);
        try (Socket socket = server.accept()) {
          socket.setSoTimeout(10_000);
          final BufferedReader reader =
              new BufferedReader(
                  new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
          final List<String> received = new ArrayList<>();
          try {
            for (String line = reader.readLine(); line != null; line = reader.readLine()) {
              received.add(line);
              if (line.startsWith("*")) {
                socket.getOutputStream().write("+OK\r\n".getBytes(StandardCharsets.UTF_8));
              }
            }
          } catch (final SocketException ex) {
            // Jedis resets a connection that it closes by force.
          }
          assertThat(received).isNotEmpty().doesNotContain("SUBSCRIBE");
        }

        server.setSoTimeout(500);
        assertThatThrownBy(server::accept).isInstanceOf(SocketTimeoutException.class);
      } finally {
        plugin.getLogger().removeHandler(handler);
      }
    }
  }
}
