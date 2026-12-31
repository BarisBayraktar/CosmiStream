package app.cosmistream;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;

/** A guide that lists a programme twice: what is on now must not also be what is next. */
public final class XmltvEpgTest {
  private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyyMMddHHmmss").withZone(ZoneOffset.UTC);

  private static String programme(long from, long to, String title) {
    return "<programme channel=\"one.tv\" start=\"" + TIME.format(Instant.ofEpochMilli(from)) + " +0000\" stop=\""
        + TIME.format(Instant.ofEpochMilli(to)) + " +0000\"><title>" + title + "</title></programme>";
  }

  private static void check(String what, Object got, Object expected) {
    if (!expected.equals(got)) throw new AssertionError(what + ": " + got + ", not " + expected);
  }

  public static void main(String[] args) throws Exception {
    long now = System.currentTimeMillis(), hour = 3_600_000L;
    String film = programme(now - hour, now + hour, "Film"), news = programme(now + hour, now + 2 * hour, "News");
    String xml = "<?xml version=\"1.0\"?><tv><channel id=\"one.tv\"><display-name>One HD</display-name></channel>"
        + film + film + news + news + "</tv>";
    XmltvEpg.Guide guide = XmltvEpg.parseBytes(xml.getBytes(StandardCharsets.UTF_8));
    for (int i = 0; i < 2; i++) { // the second time from what it remembered
      XmltvEpg.NowNext on = guide.nowNext(null, null, "One HD", now);
      check("now", on.now().title(), "Film");
      check("next", on.next().title(), "News");
      check("unknown channel", String.valueOf(guide.nowNext(null, null, "Two", now)), "null");
    }
    check("programmes", guide.programmeCount(), 2);
    System.out.println("XmltvEpgTest passed");
  }
}
