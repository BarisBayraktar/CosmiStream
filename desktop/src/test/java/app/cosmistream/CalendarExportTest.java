package app.cosmistream;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;

/** An episode as a calendar event. No network. */
public final class CalendarExportTest {
  private static int failures;

  private static void check(String name, boolean ok) {
    System.out.println((ok ? "PASS " : "FAIL ") + name);
    if (!ok) failures++;
  }

  public static void main(String[] args) {
    Instant timed = Instant.parse("2027-01-14T23:30:00Z");
    Instant dayOnly = Instant.parse("2027-01-31T00:00:00Z");
    Instant now = Instant.parse("2027-01-01T12:00:00Z");
    check("an hour in Google Calendar", CalendarExport.googleUrl("A & B", timed)
        .endsWith("&text=A%20%26%20B&dates=20270114T233000Z/20270115T003000Z"));
    check("a whole day in Google Calendar", CalendarExport.googleUrl("A", dayOnly).endsWith("&dates=20270131/20270201"));
    String ics = CalendarExport.ics(List.of(new CalendarExport.Event("tt1-1-2", "A, B; C\\D", timed)), now);
    check("a timed event", ics.contains("\r\nDTSTART:20270114T233000Z\r\nDTEND:20270115T003000Z\r\n"));
    check("escaped", ics.contains("\r\nSUMMARY:A\\, B\\; C\\\\D\r\n"));
    check("a whole-day event", CalendarExport.ics(List.of(new CalendarExport.Event("x", "A", dayOnly)), now)
        .contains("\r\nDTSTART;VALUE=DATE:20270131\r\nDTEND;VALUE=DATE:20270201\r\n"));
    String title = "進撃の巨人 😀 ".repeat(20);
    String folded = CalendarExport.ics(List.of(new CalendarExport.Event("x", title, timed)), now);
    boolean shortLines = true;
    for (String l : folded.split("\r\n")) shortLines &= l.getBytes(StandardCharsets.UTF_8).length <= 75;
    check("lines of at most 75 bytes", shortLines);
    check("nothing lost by folding", folded.replace("\r\n ", "").contains("SUMMARY:" + title));
    String two = CalendarExport.ics(List.of(new CalendarExport.Event("a", "A", timed), new CalendarExport.Event("b", "B", dayOnly)), now);
    check("every episode in one file", two.split("BEGIN:VEVENT").length == 3 && two.split("BEGIN:VCALENDAR").length == 2);
    ZoneId ny = ZoneId.of("America/New_York");
    Instant late = Instant.parse("2027-01-15T02:00:00Z"); // still the 14th there
    check("today still counts", CalendarExport.upcoming(Instant.parse("2027-01-14T00:00:00Z"), late, ny));
    check("yesterday doesn't", !CalendarExport.upcoming(Instant.parse("2027-01-13T00:00:00Z"), late, ny));
    check("already on air", !CalendarExport.upcoming(Instant.parse("2027-01-15T01:00:00Z"), late, ny));
    check("a date stays that date", CalendarExport.day(dayOnly, ny).toString().equals("2027-01-31"));
    if (failures > 0) System.exit(1);
  }
}
