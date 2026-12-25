// Java smoke test for a freshly built libtorrent4j.so. Run with the source launcher:
//   java -Dlibtorrent4j.jni.path=/abs/path/libtorrent4j.so -cp libtorrent4j-2.1.0-35.jar SmokeTest.java
// Prints the os.name/os.arch the desktop loader sees, loads the native library through the
// real Java API and starts/stops a SessionManager. Prints "SMOKE OK" on success.
import org.libtorrent4j.LibTorrent;
import org.libtorrent4j.SessionManager;

public class SmokeTest {
    public static void main(String[] args) throws Exception {
        for (String p : new String[] {"os.name", "os.arch", "os.version", "java.version", "java.vm.name"}) {
            System.out.println(p + "=" + System.getProperty(p));
        }
        System.out.println("libtorrent4j.jni.path=" + System.getProperty("libtorrent4j.jni.path"));
        System.out.println("libtorrent " + LibTorrent.version() + ", boost " + LibTorrent.boostVersion()
                + ", " + LibTorrent.opensslVersion());

        SessionManager sm = new SessionManager(false);
        sm.start();
        long deadline = System.currentTimeMillis() + 30_000;
        while (!sm.isRunning() && System.currentTimeMillis() < deadline) Thread.sleep(200);
        boolean running = sm.isRunning();
        Thread.sleep(3_000); // let the session open its listen sockets / DHT
        sm.stop();
        if (!running) {
            System.out.println("SMOKE FAILED: SessionManager did not start");
            System.exit(1);
        }
        System.out.println("SMOKE OK (java)");
        System.exit(0);
    }
}
