package app.cosmistream;

import java.awt.Dimension;
import java.awt.Rectangle;
import java.util.List;
import java.util.Objects;
import java.util.Properties;

/** The main window's remembered size and place. Run: java -cp … app.cosmistream.WindowMemoryTest */
public final class WindowMemoryTest {
  private static final Dimension MIN = new Dimension(1120, 720);
  private static final Rectangle MAIN = new Rectangle(0, 0, 1920, 1040);
  private static final Rectangle SECOND = new Rectangle(1920, 0, 2560, 1400);

  public static void main(String[] args) {
    Properties p = new Properties();
    check(true, WindowMemory.update(p, new Rectangle(10, 20, 1300, 800), false), "a first size is new");
    check(false, WindowMemory.update(p, new Rectangle(10, 20, 1300, 800), false), "the same size is not");
    check(true, WindowMemory.update(p, new Rectangle(0, 0, 1920, 1040), true), "maximizing is a change");
    check(new Rectangle(10, 20, 1300, 800), WindowMemory.parse(p.getProperty(WindowMemory.BOUNDS)), "the size before maximizing stays");
    check("true", p.getProperty(WindowMemory.MAXIMIZED), "maximized is kept");
    check(true, WindowMemory.update(p, new Rectangle(10, 20, 1300, 800), false), "restoring is a change");

    for (String bad : new String[]{null, "", "1,2,3", "a,b,c,d", "1,2,0,5", "1,2,3,-4", "1,2,3,99999999999"}) {
      check(null, WindowMemory.parse(bad), "unreadable: " + bad);
    }
    List<Rectangle> both = List.of(MAIN, SECOND);
    check(null, WindowMemory.fit(null, both, MIN), "nothing kept");
    check(new Rectangle(100, 90, 1500, 900), WindowMemory.fit(new Rectangle(100, 90, 1500, 900), both, MIN), "as it was");
    check(new Rectangle(2000, 90, 2200, 1200), WindowMemory.fit(new Rectangle(2000, 90, 2200, 1200), both, MIN), "on the second screen");
    check(new Rectangle(0, 0, 1920, 1040), WindowMemory.fit(new Rectangle(2000, 90, 2200, 1200), List.of(MAIN), MIN), "its screen is gone");
    check(new Rectangle(420, 140, 1500, 900), WindowMemory.fit(new Rectangle(900, 700, 1500, 900), List.of(MAIN), MIN), "partly outside");
    check(new Rectangle(5, 5, 1120, 720), WindowMemory.fit(new Rectangle(5, 5, 300, 200), both, MIN), "too small");
    System.out.println("OK");
  }

  private static void check(Object want, Object got, String what) {
    if (!Objects.equals(want, got)) throw new AssertionError(what + ": wanted " + want + ", got " + got);
  }
}
