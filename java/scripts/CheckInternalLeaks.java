import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Fails if anything that would be published mentions an internal name, path or note. Scans the source
 * tree and every entry of the jars in target/ (main, sources, javadoc).
 *
 * <p>Run from the java directory after {@code ./mvnw package}: {@code java scripts/CheckInternalLeaks.java}
 *
 * <p>The patterns are deliberately not in this repository. They are read from the PAYPETAL_LEAK_PATTERNS
 * environment variable (a CI secret), or from ../internal/leak-patterns.txt in the SDK workspace: one
 * regular expression per line (a leading (?i) means case-insensitive), # for comments.
 */
public class CheckInternalLeaks {
  static final String[] TARGETS = {
    "src/main", "examples", "README.md", "CHANGELOG.md", "SECURITY.md", "pom.xml"
  };
  /**
   * Files that must never be inside a published artifact. Internal note names are covered by the
   * patterns, which are also matched against every path.
   */
  static final Pattern FORBIDDEN_NAMES = Pattern.compile("(^|/)(\\.env[^/]*|fixtures/.*)$");

  static List<Pattern> patterns;
  static int files;

  public static void main(String[] args) throws IOException {
    patterns = loadPatterns();
    List<String> hits = new ArrayList<>();
    for (String t : TARGETS) {
      Path p = Paths.get(t);
      if (!Files.exists(p)) {
        continue;
      }
      List<Path> found;
      try (Stream<Path> s = Files.walk(p)) {
        found = s.filter(Files::isRegularFile).collect(Collectors.toList());
      }
      for (Path f : found) {
        scan(f.toString().replace('\\', '/'), new String(Files.readAllBytes(f), StandardCharsets.UTF_8), hits);
      }
    }
    int jars = 0;
    Path target = Paths.get("target");
    if (Files.isDirectory(target)) {
      try (DirectoryStream<Path> ds = Files.newDirectoryStream(target, "*.jar")) {
        for (Path jar : ds) {
          jars++;
          try (InputStream in = Files.newInputStream(jar);
              ZipInputStream z = new ZipInputStream(in)) {
            ZipEntry e;
            while ((e = z.getNextEntry()) != null) {
              if (e.isDirectory()) {
                continue;
              }
              if (FORBIDDEN_NAMES.matcher(e.getName()).find()) {
                hits.add(jar.getFileName() + ": forbidden file " + e.getName());
              }
              scan(jar.getFileName() + ":" + e.getName(),
                  new String(z.readAllBytes(), StandardCharsets.ISO_8859_1), hits);
            }
          }
        }
      }
    }
    if (!hits.isEmpty()) {
      System.err.println("Internal references found in publishable files:\n  " + String.join("\n  ", hits));
      System.exit(1);
    }
    System.out.println(
        "no internal references in " + files + " publishable files (" + jars + " jars scanned)");
  }

  static List<Pattern> loadPatterns() throws IOException {
    String text = System.getenv("PAYPETAL_LEAK_PATTERNS");
    if (text == null || text.isBlank()) {
      Path file = Paths.get("..", "internal", "leak-patterns.txt");
      if (!Files.isRegularFile(file)) {
        System.err.println("no patterns: set PAYPETAL_LEAK_PATTERNS or provide ../internal/leak-patterns.txt");
        System.exit(2);
      }
      text = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
    }
    List<Pattern> out = new ArrayList<>();
    for (String raw : text.split("\\R")) {
      String line = raw.strip();
      if (!line.isEmpty() && !line.startsWith("#")) {
        out.add(Pattern.compile(line));
      }
    }
    if (out.isEmpty()) {
      System.err.println("no patterns found");
      System.exit(2);
    }
    return out;
  }

  static void scan(String name, String text, List<String> hits) {
    files++;
    // Report the pattern number, not the pattern, so CI logs don't reveal it either.
    for (int i = 0; i < patterns.size(); i++) {
      Pattern p = patterns.get(i);
      if (p.matcher(text).find() || p.matcher(name).find()) {
        hits.add(name + ": matches internal pattern #" + (i + 1));
      }
    }
  }
}
