package app.cosmistream;

import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileAttribute;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.List;
import java.util.Set;

/**
 * Owner-only file helpers for files that hold secrets (API keys in add-on URLs, tokens, backups). On file systems
 * without POSIX permissions (e.g. some mounted drives) the permission step is skipped silently.
 */
final class SecureFiles {
  private static final Set<PosixFilePermission> FILE_600 = PosixFilePermissions.fromString("rw-------");
  private static final Set<PosixFilePermission> DIR_700 = PosixFilePermissions.fromString("rwx------");

  private SecureFiles() {}

  /** Creates {@code dir} (and parents) and restricts it to the owner (0700). */
  static Path ownerOnlyDir(Path dir) throws IOException {
    Files.createDirectories(dir);
    restrictDir(dir);
    return dir;
  }

  /** Best-effort chmod 0700. */
  static void restrictDir(Path dir) {
    try {
      Files.setPosixFilePermissions(dir, DIR_700);
    } catch (UnsupportedOperationException | IOException ignored) {}
  }

  /** Best-effort chmod 0600. */
  static void restrict(Path file) {
    try {
      Files.setPosixFilePermissions(file, FILE_600);
    } catch (UnsupportedOperationException | IOException ignored) {}
  }

  static void writeString(Path file, String content) throws IOException {
    write(file, content.getBytes(StandardCharsets.UTF_8));
  }

  static void writeLines(Path file, List<String> lines) throws IOException {
    writeLines(file, lines, StandardCharsets.UTF_8);
  }

  static void writeLines(Path file, Iterable<? extends CharSequence> lines, Charset cs) throws IOException {
    StringBuilder sb = new StringBuilder();
    for (CharSequence l : lines) sb.append(l).append(System.lineSeparator());
    write(file, sb.toString().getBytes(cs));
  }

  /**
   * Writes {@code bytes} to {@code file} with mode 0600: written to an owner-only temp file in the same directory
   * first and moved into place, so the content is never readable by others, not even briefly.
   */
  static void write(Path file, byte[] bytes) throws IOException {
    Path dir = file.toAbsolutePath().getParent();
    if (dir != null) Files.createDirectories(dir);
    Path tmp = createOwnerOnlyTemp(dir, "." + file.getFileName() + "-", ".tmp");
    try {
      Files.write(tmp, bytes);
      try {
        Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
      } catch (AtomicMoveNotSupportedException ex) {
        Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
      }
      restrict(file);
    } finally {
      try { Files.deleteIfExists(tmp); } catch (IOException ignored) {}
    }
  }

  static Path createOwnerOnlyTemp(Path dir, String prefix, String suffix) throws IOException {
    FileAttribute<Set<PosixFilePermission>> attr = PosixFilePermissions.asFileAttribute(FILE_600);
    try {
      return dir == null ? Files.createTempFile(prefix, suffix, attr) : Files.createTempFile(dir, prefix, suffix, attr);
    } catch (UnsupportedOperationException ex) {
      return dir == null ? Files.createTempFile(prefix, suffix) : Files.createTempFile(dir, prefix, suffix);
    }
  }
}
