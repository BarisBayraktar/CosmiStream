package app.cosmistream;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Small, strict JSON parser (RFC 8259) with size and depth limits.
 * Objects become {@code Map<String,Object>} (insertion ordered), arrays {@code List<Object>},
 * numbers {@code Double} (or {@code Long} when integral and in range), plus String / Boolean / null.
 */
final class Json {
  static final int DEFAULT_MAX_CHARS = 4 * 1024 * 1024;
  static final int MAX_DEPTH = 64;

  static final class ParseException extends Exception {
    ParseException(String msg, int pos) { super(msg + " at offset " + pos); }
  }

  private final String s;
  private int pos;

  private Json(String s) { this.s = s; }

  static Object parse(String text) throws ParseException {
    return parse(text, DEFAULT_MAX_CHARS);
  }

  static Object parse(String text, int maxChars) throws ParseException {
    if (text == null) throw new ParseException("null input", 0);
    if (text.length() > maxChars) throw new ParseException("document too large (" + text.length() + " chars)", 0);
    Json p = new Json(text);
    p.skipWs();
    Object v = p.value(0);
    p.skipWs();
    if (p.pos != text.length()) throw new ParseException("trailing data", p.pos);
    return v;
  }

  private Object value(int depth) throws ParseException {
    if (depth > MAX_DEPTH) throw new ParseException("nesting too deep", pos);
    if (pos >= s.length()) throw new ParseException("unexpected end", pos);
    char c = s.charAt(pos);
    switch (c) {
      case '{': return object(depth);
      case '[': return array(depth);
      case '"': return string();
      case 't': literal("true"); return Boolean.TRUE;
      case 'f': literal("false"); return Boolean.FALSE;
      case 'n': literal("null"); return null;
      default:
        if (c == '-' || (c >= '0' && c <= '9')) return number();
        throw new ParseException("unexpected character '" + c + "'", pos);
    }
  }

  private Map<String, Object> object(int depth) throws ParseException {
    Map<String, Object> m = new LinkedHashMap<>();
    pos++;
    skipWs();
    if (peek() == '}') { pos++; return m; }
    while (true) {
      skipWs();
      if (peek() != '"') throw new ParseException("expected string key", pos);
      String k = string();
      skipWs();
      expect(':');
      skipWs();
      m.put(k, value(depth + 1));
      skipWs();
      char c = next();
      if (c == '}') return m;
      if (c != ',') throw new ParseException("expected ',' or '}'", pos - 1);
    }
  }

  private List<Object> array(int depth) throws ParseException {
    List<Object> l = new ArrayList<>();
    pos++;
    skipWs();
    if (peek() == ']') { pos++; return l; }
    while (true) {
      skipWs();
      l.add(value(depth + 1));
      skipWs();
      char c = next();
      if (c == ']') return l;
      if (c != ',') throw new ParseException("expected ',' or ']'", pos - 1);
    }
  }

  private String string() throws ParseException {
    expect('"');
    StringBuilder sb = new StringBuilder();
    while (true) {
      if (pos >= s.length()) throw new ParseException("unterminated string", pos);
      char c = s.charAt(pos++);
      if (c == '"') return sb.toString();
      if (c < 0x20) throw new ParseException("control character in string", pos - 1);
      if (c != '\\') { sb.append(c); continue; }
      char e = next();
      switch (e) {
        case '"': sb.append('"'); break;
        case '\\': sb.append('\\'); break;
        case '/': sb.append('/'); break;
        case 'b': sb.append('\b'); break;
        case 'f': sb.append('\f'); break;
        case 'n': sb.append('\n'); break;
        case 'r': sb.append('\r'); break;
        case 't': sb.append('\t'); break;
        case 'u':
          if (pos + 4 > s.length()) throw new ParseException("bad \\u escape", pos);
          int cp = 0;
          for (int i = 0; i < 4; i++) {
            int d = Character.digit(s.charAt(pos++), 16);
            if (d < 0) throw new ParseException("bad hex digit in \\u escape", pos - 1);
            cp = cp * 16 + d;
          }
          sb.append((char) cp);
          break;
        default: throw new ParseException("bad escape \\" + e, pos - 1);
      }
    }
  }

  private Object number() throws ParseException {
    int start = pos;
    if (peek() == '-') pos++;
    if (peek() == '0') {
      pos++;
    } else if (peek() >= '1' && peek() <= '9') {
      while (pos < s.length() && isAsciiDigit(s.charAt(pos))) pos++;
    } else {
      throw new ParseException("bad number", pos);
    }
    boolean integral = true;
    if (peek() == '.') {
      integral = false;
      pos++;
      if (!isAsciiDigit(peek())) throw new ParseException("bad fraction", pos);
      while (pos < s.length() && isAsciiDigit(s.charAt(pos))) pos++;
    }
    if (peek() == 'e' || peek() == 'E') {
      integral = false;
      pos++;
      if (peek() == '+' || peek() == '-') pos++;
      if (!isAsciiDigit(peek())) throw new ParseException("bad exponent", pos);
      while (pos < s.length() && isAsciiDigit(s.charAt(pos))) pos++;
    }
    String num = s.substring(start, pos);
    try {
      if (integral && num.length() <= 18) return Long.parseLong(num);
      return Double.parseDouble(num);
    } catch (NumberFormatException ex) {
      throw new ParseException("bad number", start);
    }
  }

  private static boolean isAsciiDigit(char c) { return c >= '0' && c <= '9'; }

  private void literal(String word) throws ParseException {
    if (!s.startsWith(word, pos)) throw new ParseException("expected " + word, pos);
    pos += word.length();
  }

  private void skipWs() {
    while (pos < s.length()) {
      char c = s.charAt(pos);
      if (c == ' ' || c == '\t' || c == '\n' || c == '\r') pos++; else break;
    }
  }

  private char peek() { return pos < s.length() ? s.charAt(pos) : '\0'; }

  private char next() throws ParseException {
    if (pos >= s.length()) throw new ParseException("unexpected end", pos);
    return s.charAt(pos++);
  }

  private void expect(char c) throws ParseException {
    if (next() != c) throw new ParseException("expected '" + c + "'", pos - 1);
  }

  // ---- convenience accessors -------------------------------------------------

  @SuppressWarnings("unchecked")
  static Map<String, Object> obj(Object o) { return o instanceof Map ? (Map<String, Object>) o : null; }

  @SuppressWarnings("unchecked")
  static List<Object> arr(Object o) { return o instanceof List ? (List<Object>) o : null; }

  static String str(Map<String, Object> m, String k) {
    Object v = m == null ? null : m.get(k);
    return v instanceof String ? (String) v : null;
  }

  static Long num(Map<String, Object> m, String k) {
    Object v = m == null ? null : m.get(k);
    if (v instanceof Long) return (Long) v;
    if (v instanceof Double d && d == Math.rint(d)) return d.longValue();
    return null;
  }

  /** Serializes maps/lists/strings/numbers/booleans/null back to compact JSON. */
  static String write(Object v) {
    StringBuilder sb = new StringBuilder();
    write(sb, v);
    return sb.toString();
  }

  private static void write(StringBuilder sb, Object v) {
    if (v == null) sb.append("null");
    else if (v instanceof String str) quote(sb, str);
    else if (v instanceof Number || v instanceof Boolean) sb.append(v);
    else if (v instanceof Map<?, ?> m) {
      sb.append('{');
      boolean first = true;
      for (Map.Entry<?, ?> e : m.entrySet()) {
        if (!first) sb.append(',');
        first = false;
        quote(sb, String.valueOf(e.getKey()));
        sb.append(':');
        write(sb, e.getValue());
      }
      sb.append('}');
    } else if (v instanceof List<?> l) {
      sb.append('[');
      for (int i = 0; i < l.size(); i++) {
        if (i > 0) sb.append(',');
        write(sb, l.get(i));
      }
      sb.append(']');
    } else quote(sb, String.valueOf(v));
  }

  private static void quote(StringBuilder sb, String s) {
    sb.append('"');
    for (int i = 0; i < s.length(); i++) {
      char c = s.charAt(i);
      switch (c) {
        case '"' -> sb.append("\\\"");
        case '\\' -> sb.append("\\\\");
        case '\n' -> sb.append("\\n");
        case '\r' -> sb.append("\\r");
        case '\t' -> sb.append("\\t");
        default -> {
          if (c < 0x20) sb.append(String.format("\\u%04x", (int) c));
          else sb.append(c);
        }
      }
    }
    sb.append('"');
  }

}
