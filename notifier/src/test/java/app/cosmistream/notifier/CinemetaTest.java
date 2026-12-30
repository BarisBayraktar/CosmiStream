package app.cosmistream.notifier;

import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import org.junit.Test;

public class CinemetaTest {
    @Test(timeout = 30_000)
    public void stalledBodyIsGivenUp() throws Exception {
        try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            Thread t = new Thread(() -> {
                try (Socket c = server.accept()) {
                    c.getInputStream().read(new byte[4096]);
                    c.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Length: 100\r\n\r\n{".getBytes(StandardCharsets.US_ASCII));
                    while (c.getInputStream().read() >= 0) {
                        // until the client hangs up
                    }
                } catch (IOException ignored) {
                    // the test is over
                }
            });
            t.start();
            Cinemeta cinemeta = new Cinemeta("http://127.0.0.1:" + server.getLocalPort(), 0);
            cinemeta.deadline = Duration.ofSeconds(1);
            try {
                cinemeta.fetch("movie", "tt1");
                fail("a stalled body must time out");
            } catch (HttpTimeoutException expected) {
                // given up
            }
            t.join(10_000);
            assertTrue("the connection is closed", !t.isAlive());
        }
    }
}
