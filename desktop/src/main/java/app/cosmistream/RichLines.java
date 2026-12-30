package app.cosmistream;

import javax.swing.JComponent;
import javax.swing.SwingUtilities;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Wrapping multi-line text for add-on stream descriptions. Java2D can't draw colour emoji, so the emoji
 * add-ons use as field markers (👤 seeders, 💾 size, ⚙️ source...) are drawn as the app's vector icons, flag
 * emoji (regional-indicator pairs) become small country-code tags, and any other glyph the font can't show
 * is dropped instead of rendering as a box. The preferred height follows the current width.
 */
final class RichLines extends JComponent {
  private static final Map<Integer, Theme.Icon> EMOJI_ICONS = Map.ofEntries(
      Map.entry(0x1F464, Theme.Icon.USER), Map.entry(0x1F465, Theme.Icon.USER),
      Map.entry(0x1F4BE, Theme.Icon.DISK), Map.entry(0x1F4BF, Theme.Icon.DISK), Map.entry(0x1F4C0, Theme.Icon.DISK),
      Map.entry(0x2699, Theme.Icon.GEAR), Map.entry(0x1F527, Theme.Icon.GEAR),
      Map.entry(0x1F517, Theme.Icon.LINK), Map.entry(0x1F310, Theme.Icon.GLOBE), Map.entry(0x1F30D, Theme.Icon.GLOBE),
      Map.entry(0x1F30E, Theme.Icon.GLOBE), Map.entry(0x1F30F, Theme.Icon.GLOBE),
      Map.entry(0x1F4FA, Theme.Icon.TV), Map.entry(0x2B50, Theme.Icon.STAR), Map.entry(0x1F31F, Theme.Icon.STAR),
      Map.entry(0x2705, Theme.Icon.CHECK), Map.entry(0x2714, Theme.Icon.CHECK), Map.entry(0x1F50D, Theme.Icon.SEARCH),
      Map.entry(0x1F4E5, Theme.Icon.DOWNLOAD), Map.entry(0x2B07, Theme.Icon.DOWNLOAD), Map.entry(0x25B6, Theme.Icon.PLAY),
      Map.entry(0x1F3AC, Theme.Icon.PLAY_CIRCLE), Map.entry(0x1F39E, Theme.Icon.PLAY_CIRCLE), Map.entry(0x1F4F9, Theme.Icon.PLAY_CIRCLE)
  );

  /** One drawable piece: text, an icon, a flag tag, or a forced line break. */
  private record Run(String text, Theme.Icon icon, String flag, boolean space) {}

  private final List<List<Run>> lines = new ArrayList<>();
  private final Font font;
  private final Color color;
  private final int lineGap;
  private int laidOutWidth = -1;

  RichLines(String text, Font font, Color color) {
    this.font = font;
    this.color = color;
    this.lineGap = 4;
    setOpaque(false);
    setAlignmentX(LEFT_ALIGNMENT);
    for (String raw : text.split("\\r?\\n")) {
      if (raw.isBlank()) continue;
      lines.add(tokenize(raw.strip(), font));
    }
  }

  boolean isEmpty() { return lines.isEmpty(); }

  private static List<Run> tokenize(String s, Font font) {
    List<Run> out = new ArrayList<>();
    StringBuilder word = new StringBuilder();
    int i = 0;
    while (i < s.length()) {
      int cp = s.codePointAt(i);
      int n = Character.charCount(cp);
      if (cp == ' ' || cp == '\t') {
        flush(out, word);
        out.add(new Run(null, null, null, true));
      } else if (cp == 0xFE0F || cp == 0xFE0E || cp == 0x200D) {
        // variation selectors / zero-width joiners: nothing to draw
      } else if (cp >= 0x1F1E6 && cp <= 0x1F1FF) {
        flush(out, word);
        int next = i + n < s.length() ? s.codePointAt(i + n) : -1;
        if (next >= 0x1F1E6 && next <= 0x1F1FF) {
          String code = "" + (char) ('A' + (cp - 0x1F1E6)) + (char) ('A' + (next - 0x1F1E6));
          out.add(new Run(null, null, code, false));
          n += Character.charCount(next);
        }
      } else if (EMOJI_ICONS.containsKey(cp)) {
        flush(out, word);
        out.add(new Run(null, EMOJI_ICONS.get(cp), null, false));
      } else if (cp >= 0x1F000 || (cp >= 0x2600 && cp <= 0x27BF) || !font.canDisplay(cp)) {
        // other emoji / unsupported glyphs are dropped rather than drawn as boxes
      } else {
        word.appendCodePoint(cp);
      }
      i += n;
    }
    flush(out, word);
    return out;
  }

  private static void flush(List<Run> out, StringBuilder word) {
    if (word.length() > 0) {
      out.add(new Run(word.toString(), null, null, false));
      word.setLength(0);
    }
  }

  private int runWidth(Run r, FontMetrics fm) {
    int ic = fm.getAscent();
    if (r.space) return fm.charWidth(' ');
    if (r.icon != null) return ic + 2;
    if (r.flag != null) return flagWidth(fm);
    return fm.stringWidth(r.text);
  }

  private Font flagFont;

  private Font flagFont() {
    if (flagFont == null) flagFont = font.deriveFont(Font.BOLD, Math.max(9f, font.getSize2D() - 3.5f));
    return flagFont;
  }

  private int flagWidth(FontMetrics fm) {
    FontMetrics ff = getFontMetrics(flagFont());
    return ff.stringWidth("GB") + 10;
  }

  /** Placed run: x within its visual row, row index. */
  private record Placed(Run run, int x, int row, String text) {}

  /** The last layout: sizing and painting ask again and again for the same width and font rendering. */
  private List<Placed> layout(int width, FontMetrics fm) {
    if (lastLayout == null || width != lastWidth || !fm.getFontRenderContext().equals(lastContext)) {
      lastLayout = place(width, fm);
      lastWidth = width;
      lastContext = fm.getFontRenderContext();
    }
    return lastLayout;
  }

  private List<Placed> lastLayout;
  private int lastWidth;
  private java.awt.font.FontRenderContext lastContext;

  private List<Placed> place(int width, FontMetrics fm) {
    List<Placed> placed = new ArrayList<>();
    int row = 0;
    int maxW = Math.max(40, width);
    for (List<Run> line : lines) {
      int x = 0;
      for (Run r : line) {
        if (r.space) {
          if (x > 0) x += runWidth(r, fm);
          continue;
        }
        int w = runWidth(r, fm);
        if (x > 0 && x + w > maxW) {
          row++;
          x = 0;
        }
        if (r.text != null && w > maxW) {
          // very long token (file names with dots): break it by characters
          String rest = r.text;
          while (!rest.isEmpty()) {
            int cut = rest.length();
            while (cut > 1 && x + fm.stringWidth(rest.substring(0, cut)) > maxW) cut--;
            String part = rest.substring(0, cut);
            placed.add(new Placed(r, x, row, part));
            rest = rest.substring(cut);
            if (!rest.isEmpty()) {
              row++;
              x = 0;
            } else {
              x += fm.stringWidth(part);
            }
          }
          continue;
        }
        placed.add(new Placed(r, x, row, r.text));
        x += w;
      }
      row++;
    }
    return placed;
  }

  private int rowCount(int width) {
    FontMetrics fm = getFontMetrics(font);
    List<Placed> p = layout(width, fm);
    int rows = 0;
    for (Placed pl : p) rows = Math.max(rows, pl.row + 1);
    return Math.max(rows, lines.size());
  }

  private int rowHeight() {
    FontMetrics fm = getFontMetrics(font);
    return fm.getHeight() + lineGap;
  }

  @Override public Dimension getPreferredSize() {
    int w = getWidth() > 0 ? getWidth() : 320;
    return new Dimension(w, lines.isEmpty() ? 0 : rowCount(w) * rowHeight() - lineGap);
  }

  @Override public Dimension getMaximumSize() { return new Dimension(Integer.MAX_VALUE, getPreferredSize().height); }

  @Override public Dimension getMinimumSize() { return new Dimension(Theme.s(40), getPreferredSize().height); }

  @Override public void setBounds(int x, int y, int w, int h) {
    super.setBounds(x, y, w, h);
    if (w != laidOutWidth) {
      laidOutWidth = w;
      if (getPreferredSize().height != h) SwingUtilities.invokeLater(this::revalidateUp);
    }
  }

  private void revalidateUp() {
    invalidate();
    if (getParent() != null) getParent().revalidate();
  }

  @Override protected void paintComponent(Graphics g) {
    Graphics2D g2 = (Graphics2D) g.create();
    Theme.enableAA(g2);
    g2.setFont(font);
    FontMetrics fm = g2.getFontMetrics();
    int rh = rowHeight();
    int asc = fm.getAscent();
    Font ff = flagFont();
    FontMetrics ffm = g2.getFontMetrics(ff);
    for (Placed p : layout(getWidth(), fm)) {
      int base = p.row * rh + asc;
      Run r = p.run;
      if (r.icon != null) {
        int s = asc - 1;
        Theme.drawIcon(g2, r.icon, p.x, base - s + 1, s, color);
      } else if (r.flag != null) {
        int fw = flagWidth(fm);
        int fh = asc + 1;
        g2.setColor(Theme.alpha(color, 46));
        g2.fillRoundRect(p.x, base - asc + 1, fw - 2, fh, 6, 6);
        g2.setFont(ff);
        g2.setColor(color);
        String code = r.flag.toUpperCase(Locale.ROOT);
        g2.drawString(code, p.x + (fw - 2 - ffm.stringWidth(code)) / 2f, base - asc + 1 + (fh + ffm.getAscent() - ffm.getDescent()) / 2f);
        g2.setFont(font);
      } else if (p.text != null) {
        g2.setColor(color);
        g2.drawString(p.text, p.x, base);
      }
    }
    g2.dispose();
  }
}
