package org.folio.copycat;

import java.io.File;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.TimeUnit;
import org.apache.commons.lang3.StringUtils;
import org.awaitility.Awaitility;
import org.awaitility.core.ConditionTimeoutException;
import org.awaitility.core.TerminalFailureException;

/**
 * Runs YAZ's test server, yaz-ztest, on a free local port for the tests.
 *
 * The server is started on first use and stopped when the JVM exits. It
 * serves dummy records from the "Default" database. A search for a numeric
 * term returns that many hits, e.g. "@attr 1=4 9" finds 9 records.
 * yaz-ztest must be on the PATH; it is part of YAZ.
 */
public final class TestServer {

  private static final long START_TIMEOUT_MS = 10000;

  private static String hostPort;
  private static int rejectedPort;

  private TestServer() {
  }

  /**
   * @return host:port/Default of the running test server
   */
  public static String zurl() {
    return hostPort() + "/Default";
  }

  /**
   * @return host:port of the running test server
   */
  public static synchronized String hostPort() {
    if (hostPort == null) {
      try {
        hostPort = start();
      } catch (IOException e) {
        throw new IllegalStateException("Unable to start yaz-ztest: "
          + e.getMessage(), e);
      }
    }
    return hostPort;
  }

  /**
   * @return a local listener with no backend, which rejects Z39.50 init
   */
  public static String rejectedUrl() {
    hostPort();
    return "127.0.0.1:" + rejectedPort + "/Default";
  }

  /**
   * @return a local port that nothing listens on, for connection failures
   */
  public static int closedPort() {
    try {
      return freePort();
    } catch (IOException e) {
      throw new IllegalStateException(e);
    }
  }

  private static String start() throws IOException {
    String ztest = findZtest();
    final Path dir = Files.createTempDirectory("copycat-ztest");
    int port = freePort();
    do {
      rejectedPort = freePort();
    } while (rejectedPort == port);
    // The second listener has no matching backend, so it rejects init.
    Path config = dir.resolve("server.xml");
    Files.writeString(config, """
        <yazgfs>
          <listen id="normal">tcp:127.0.0.1:%d</listen>
          <listen id="rejected">tcp:127.0.0.1:%d</listen>
          <server listenref="normal"/>
        </yazgfs>
        """.formatted(port, rejectedPort));
    // -S: serve all connections in one process, so destroy() stops them all
    ProcessBuilder pb = new ProcessBuilder(ztest, "-S", "-w", dir.toString(),
        "-f", config.toString(), "-l", dir.resolve("ztest.log").toString());
    pb.redirectErrorStream(true);
    pb.redirectOutput(dir.resolve("ztest.out").toFile());
    final Process process = pb.start();
    try {
      Awaitility.await().pollInSameThread()
          .pollDelay(Duration.ZERO)
          .pollInterval(Duration.ofMillis(100))
          .atMost(Duration.ofMillis(START_TIMEOUT_MS))
          .failFast("yaz-ztest exited", () -> !process.isAlive())
          .until(() -> {
            try (Socket socket = new Socket()) {
              socket.connect(new InetSocketAddress("127.0.0.1", port), 200);
              return true;
            } catch (IOException _) {
              return false;
            }
          });
    } catch (ConditionTimeoutException | TerminalFailureException e) {
      stop(process);
      // keep the directory, so its log shows what went wrong
      throw new IOException("yaz-ztest did not start on port " + port
        + ", see " + dir, e);
    }
    Runtime.getRuntime().addShutdownHook(new Thread(() -> {
      stop(process);
      delete(dir);
    }));
    return "127.0.0.1:" + port;
  }

  private static void stop(Process process) {
    process.destroy();
    try {
      if (!process.waitFor(5, TimeUnit.SECONDS)) {
        process.destroyForcibly();
      }
    } catch (InterruptedException _) {
      process.destroyForcibly();
      Thread.currentThread().interrupt();
    }
  }

  private static void delete(Path dir) {
    File[] files = dir.toFile().listFiles();
    if (files != null) {
      for (File file : files) {
        file.delete();
      }
    }
    dir.toFile().delete();
  }

  private static String findZtest() throws IOException {
    boolean windows = System.getProperty("os.name").startsWith("Windows");
    String name = windows ? "yaz-ztest.exe" : "yaz-ztest";
    String path = StringUtils.defaultString(System.getenv("PATH"));
    for (String dir : path.split(File.pathSeparator)) {
      // Windows allows quoted PATH entries
      if (dir.length() >= 2 && dir.startsWith("\"") && dir.endsWith("\"")) {
        dir = dir.substring(1, dir.length() - 1);
      }
      if (dir.isEmpty()) {
        continue;
      }
      File file = new File(dir, name);
      if (file.isFile() && file.canExecute()) {
        return file.getAbsolutePath();
      }
    }
    throw new IOException(name + " not found on PATH; install YAZ");
  }

  private static int freePort() throws IOException {
    try (ServerSocket socket = new ServerSocket(0)) {
      return socket.getLocalPort();
    }
  }
}
