package app.cosmistream;

import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Locale;
import java.util.Map;

/** "Download subtitles" in the player: saves a subtitle from the web as a file of its own. */
final class SubtitleFiles {
  private static final int MAX_BYTES = 10 * 1024 * 1024;

  private SubtitleFiles() {}

  /** Saves {@code url} in {@code dir} as {@code name} plus its type; a file already there is never replaced. Blocking. */
  static Path save(String url, Map<String, String> headers, Path dir, String name) throws IOException {
    byte[] data = fetch(url, headers);
    String ext = extensionOf(data, url);
    Files.createDirectories(dir);
    String safe = Downloads.sanitizeFileName(name);
    for (int n = 1; n < 1000; n++) {
      Path file = dir.resolve(safe + (n == 1 ? "" : " (" + n + ")") + ext);
      if (Files.isRegularFile(file) && Arrays.equals(Files.readAllBytes(file), data)) return file; // saved before
      try {
        return Files.write(file, data, java.nio.file.StandardOpenOption.CREATE_NEW, java.nio.file.StandardOpenOption.WRITE);
      } catch (FileAlreadyExistsException ignored) {
        // another subtitle of the same name: number this one
      }
    }
    throw new IOException("Too many files named " + safe);
  }

  private static byte[] fetch(String url, Map<String, String> headers) throws IOException {
    HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
    try {
      c.setConnectTimeout(15_000);
      c.setReadTimeout(30_000);
      c.setRequestProperty("User-Agent", "CosmiStream/" + AutoUpdateClient.CURRENT_VERSION);
      // A sign-in must not follow a redirect to another server.
      if (!headers.isEmpty()) c.setInstanceFollowRedirects(false);
      headers.forEach(c::setRequestProperty);
      int code = c.getResponseCode();
      if (code != 200) throw new IOException("HTTP " + code);
      try (InputStream in = c.getInputStream()) {
        byte[] data = in.readNBytes(MAX_BYTES + 1);
        if (data.length == 0) throw new IOException("Empty subtitle file");
        if (data.length > MAX_BYTES) throw new IOException("Too big for a subtitle file");
        return data;
      }
    } finally {
      c.disconnect();
    }
  }

  /** The file type by what is in it, else by the link; a web page (an error in disguise) is refused. */
  static String extensionOf(byte[] data, String url) throws IOException {
    String head = new String(data, 0, Math.min(data.length, 256), StandardCharsets.UTF_8).replace("\uFEFF", "").stripLeading();
    String low = head.toLowerCase(Locale.ROOT);
    if (low.startsWith("<!doctype") || low.startsWith("<html")) throw new IOException("The server sent a web page");
    if (head.startsWith("WEBVTT")) return ".vtt";
    if (low.startsWith("[script info]")) return ".ass";
    String path = url.split("[?#]", 2)[0].toLowerCase(Locale.ROOT);
    for (String e : new String[]{".srt", ".vtt", ".ass", ".ssa", ".sub", ".ttml", ".zip", ".gz"}) if (path.endsWith(e)) return e;
    return ".srt";
  }
}
