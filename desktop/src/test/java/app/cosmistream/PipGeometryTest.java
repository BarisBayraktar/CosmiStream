package app.cosmistream;

import java.awt.Insets;
import java.awt.Rectangle;
import java.util.Map;

/** Unit tests for {@link PipGeometry}. Run with {@code java -ea}. */
public final class PipGeometryTest {
  public static void main(String[] args) {
    testAspectOf();
    testBoundsForCorners();
    testClampAndSnap();
    testNearestCorner();
    testSizePresets();
    System.out.println("PipGeometryTest OK");
  }

  private static void testAspectOf() {
    assertClose(16.0 / 9.0, PipGeometry.aspectOf(null));
    assertClose(16.0 / 9.0, PipGeometry.aspectOf(Map.of()));
    assertClose(16.0 / 9.0, PipGeometry.aspectOf(Map.of("dw", 1920, "dh", 1080)));
    assertClose(2.39, PipGeometry.aspectOf(Map.of("dw", 3840, "dh", 1000))); // clamped ultrawide
    assertClose(4.0 / 3.0, PipGeometry.aspectOf(Map.of("w", 1080, "h", 1920))); // clamped portrait
    assertClose(1.85, PipGeometry.aspectOf(Map.of("w", 1850, "h", 1000)));
  }

  private static void testBoundsForCorners() {
    Rectangle screen = new Rectangle(0, 0, 1920, 1080);
    Insets ins = new Insets(0, 0, 48, 0); // bottom taskbar
    Rectangle br = PipGeometry.boundsFor(screen, ins, 480, 16.0 / 9.0, PipGeometry.Corner.BOTTOM_RIGHT, 20);
    assertEq(480, br.width, "BR width");
    assertEq(270, br.height, "BR height");
    assertEq(1920 - 20 - 480, br.x, "BR x");
    assertEq(1080 - 48 - 20 - 270, br.y, "BR y");

    Rectangle tl = PipGeometry.boundsFor(screen, ins, 360, 16.0 / 9.0, PipGeometry.Corner.TOP_LEFT, 20);
    assertEq(20, tl.x, "TL x");
    assertEq(20, tl.y, "TL y");

    // Small screen clamps width below 55% of screen width while respecting MIN_WIDTH.
    Rectangle tiny = new Rectangle(0, 0, 800, 600);
    Rectangle b = PipGeometry.boundsFor(tiny, new Insets(0, 0, 0, 0), 620, 16.0 / 9.0, PipGeometry.Corner.TOP_RIGHT, 16);
    assert b.width <= 440 && b.width >= PipGeometry.MIN_WIDTH : "clamped width: " + b;
    assert b.x + b.width <= 800 && b.y >= 0 : "inside tiny screen: " + b;
  }

  private static void testClampAndSnap() {
    Rectangle screen = new Rectangle(0, 0, 1920, 1080);
    Insets ins = new Insets(0, 0, 40, 0);
    // Released near top-left edge -> snaps to (20, 20)
    Rectangle nearTl = new Rectangle(35, 10, 480, 270);
    Rectangle snapped = PipGeometry.clampAndSnap(nearTl, screen, ins, 20, 36);
    assertEq(20, snapped.x, "snapped TL x");
    assertEq(20, snapped.y, "snapped TL y");

    // Dragged past right/bottom screen edge -> clamped & snapped to bottom-right margin
    Rectangle offscreen = new Rectangle(1700, 950, 480, 270);
    Rectangle clamped = PipGeometry.clampAndSnap(offscreen, screen, ins, 20, 36);
    assertEq(1920 - 20 - 480, clamped.x, "clamped BR x");
    assertEq(1080 - 40 - 20 - 270, clamped.y, "clamped BR y");

    // Released in middle of screen -> stays where placed
    Rectangle mid = new Rectangle(700, 400, 480, 270);
    Rectangle kept = PipGeometry.clampAndSnap(mid, screen, ins, 20, 36);
    assertEq(700, kept.x, "middle x unchanged");
    assertEq(400, kept.y, "middle y unchanged");
  }

  private static void testNearestCorner() {
    Rectangle screen = new Rectangle(0, 0, 1920, 1080);
    Insets ins = new Insets(0, 0, 0, 0);
    assert PipGeometry.nearestCorner(new Rectangle(1400, 750, 480, 270), screen, ins) == PipGeometry.Corner.BOTTOM_RIGHT;
    assert PipGeometry.nearestCorner(new Rectangle(30, 750, 480, 270), screen, ins) == PipGeometry.Corner.BOTTOM_LEFT;
    assert PipGeometry.nearestCorner(new Rectangle(30, 30, 480, 270), screen, ins) == PipGeometry.Corner.TOP_LEFT;
    assert PipGeometry.nearestCorner(new Rectangle(1400, 30, 480, 270), screen, ins) == PipGeometry.Corner.TOP_RIGHT;
    assert PipGeometry.Corner.fromCode("tl") == PipGeometry.Corner.TOP_LEFT;
    assert PipGeometry.Corner.fromCode("unknown") == PipGeometry.Corner.BOTTOM_RIGHT;
    assert PipGeometry.Corner.BOTTOM_RIGHT.next() == PipGeometry.Corner.BOTTOM_LEFT;
    assert PipGeometry.Corner.TOP_RIGHT.next() == PipGeometry.Corner.BOTTOM_RIGHT;
  }

  private static void testSizePresets() {
    assertEq(PipGeometry.SIZE_MEDIUM, PipGeometry.nextSizePreset(PipGeometry.SIZE_SMALL, 1920), "S -> M");
    assertEq(PipGeometry.SIZE_LARGE, PipGeometry.nextSizePreset(PipGeometry.SIZE_MEDIUM, 1920), "M -> L");
    assertEq(PipGeometry.SIZE_SMALL, PipGeometry.nextSizePreset(PipGeometry.SIZE_LARGE, 1920), "L -> S");
    assert "S".equals(PipGeometry.sizeLabel(360));
    assert "M".equals(PipGeometry.sizeLabel(480));
    assert "L".equals(PipGeometry.sizeLabel(620));
    assertEq(480, PipGeometry.parseWidth("bad", 480), "fallback width");
    assertEq(PipGeometry.MIN_WIDTH, PipGeometry.parseWidth("50", 480), "min clamp width");
  }

  private static void assertClose(double expected, double actual) {
    assert Math.abs(expected - actual) < 0.01 : "expected " + expected + " got " + actual;
  }

  private static void assertEq(int expected, int actual, String msg) {
    assert expected == actual : msg + ": expected " + expected + " got " + actual;
  }
}
