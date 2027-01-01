package app.cosmistream;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** An episode for the user's own calendar: an hour from its start, or the whole day when only the day is known. */
final class CalendarExport {
  private static final DateTimeFormatter UTC =
      DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'", Locale.ROOT).withZone(ZoneOffset.UTC);

  private CalendarExport() {}

  /** Sources give midnight UTC for a date without a time. */
  static boolean timeKnown(Instant at) {
    return !at.atZone(ZoneOffset.UTC).toLocalTime().equals(LocalTime.MIDNIGHT);
  }

  static boolean upcoming(Instant at, Instant now, ZoneId zone) {
    return timeKnown(at) ? at.isAfter(now) : !day(at).isBefore(now.atZone(zone).toLocalDate());
  }

  private static LocalDate day(Instant at) { return at.atZone(ZoneOffset.UTC).toLocalDate(); }

  /** The day it is out here; a date without a time stays that date (midnight UTC is the day before in the Americas). */
  static LocalDate day(Instant at, ZoneId zone) { return timeKnown(at) ? at.atZone(zone).toLocalDate() : day(at); }

  /** One episode: {@code uid} stays the same, so a calendar can tell it is the same one when it is added again. */
  record Event(String uid, String title, Instant at) {}

  private static String start(Instant at) {
    return timeKnown(at) ? UTC.format(at) : day(at).format(DateTimeFormatter.BASIC_ISO_DATE);
  }

  private static String end(Instant at) {
    return timeKnown(at) ? UTC.format(at.plusSeconds(3600)) : day(at).plusDays(1).format(DateTimeFormatter.BASIC_ISO_DATE);
  }

  /** Google Calendar's "new event" page, filled in. */
  static String googleUrl(String title, Instant at) {
    return "https://calendar.google.com/calendar/render?action=TEMPLATE&text="
        + URLEncoder.encode(title, StandardCharsets.UTF_8).replace("+", "%20") + "&dates=" + start(at) + "/" + end(at);
  }

  /** An episode as an event: "Show S1E2 · Name", without a name that says nothing. */
  static Event event(String showId, String show, int season, int episode, String name, Instant at) {
    boolean named = name != null && !name.isBlank() && !name.equalsIgnoreCase("TBA") && !name.matches("Episode \\d+");
    return new Event(showId + "-" + season + "-" + episode, show + " S" + season + "E" + episode + (named ? " \u00B7 " + name : ""), at);
  }

  /** An iCalendar file (RFC 5545). */
  static String ics(List<Event> events, Instant now) {
    List<String> out = new ArrayList<>(List.of("BEGIN:VCALENDAR", "VERSION:2.0", "PRODID:-//CosmiStream//Calendar//EN"));
    for (Event e : events) {
      String type = timeKnown(e.at()) ? ":" : ";VALUE=DATE:";
      out.addAll(List.of("BEGIN:VEVENT", "UID:" + e.uid() + "@cosmistream", "DTSTAMP:" + UTC.format(now),
          "DTSTART" + type + start(e.at()), "DTEND" + type + end(e.at()), fold("SUMMARY:" + escape(e.title())), "END:VEVENT"));
    }
    out.add("END:VCALENDAR");
    out.add("");
    return String.join("\r\n", out);
  }

  private static String escape(String s) {
    return s.replace("\\", "\\\\").replace(";", "\\;").replace(",", "\\,").replaceAll("\\R", "\\\\n");
  }

  /** Lines are at most 75 bytes; a longer one goes on after a line break and a space. */
  private static String fold(String line) {
    StringBuilder out = new StringBuilder();
    int bytes = 0;
    for (int i = 0; i < line.length(); ) {
      int cp = line.codePointAt(i);
      String c = Character.toString(cp);
      int n = c.getBytes(StandardCharsets.UTF_8).length;
      if (bytes + n > 75) { out.append("\r\n "); bytes = 1; }
      out.append(c);
      bytes += n;
      i += c.length();
    }
    return out.toString();
  }
}
