package dev.demeng.pluginbase.redis;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.demeng.pluginbase.testing.PluginBaseTest;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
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
}
