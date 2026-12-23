import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Copies the shared fixtures (../spec/fixtures) into src/test/resources/fixtures.
 *
 * <p>Run from the java directory: {@code java scripts/SyncFixtures.java [--check]}. With {@code --check}
 * it only reports whether the copy is up to date (exit code 1 if not).
 */
public class SyncFixtures {
  public static void main(String[] args) throws IOException {
    boolean check = Arrays.asList(args).contains("--check");
    Path src = Paths.get("..", "spec", "fixtures");
    Path dst = Paths.get("src", "test", "resources", "fixtures");
    if (!Files.isDirectory(src)) {
      if (check && Files.isDirectory(dst)) {
        System.out.println("spec/fixtures not found; skipping the check (standalone checkout)");
        return;
      }
      System.err.println("spec/fixtures not found");
      System.exit(1);
    }
    TreeSet<String> want = list(src);
    TreeSet<String> have = Files.isDirectory(dst) ? list(dst) : new TreeSet<>();
    List<String> diffs = new ArrayList<>();
    for (String f : want) {
      if (!have.contains(f) || !Arrays.equals(Files.readAllBytes(src.resolve(f)), Files.readAllBytes(dst.resolve(f)))) {
        diffs.add(f);
      }
    }
    for (String f : have) {
      if (!want.contains(f)) {
        diffs.add(f + " (extra)");
      }
    }
    if (check) {
      if (!diffs.isEmpty()) {
        System.err.println("fixtures out of sync: " + diffs);
        System.exit(1);
      }
      System.out.println("fixtures in sync (" + want.size() + " files)");
      return;
    }
    for (String f : have) {
      if (!want.contains(f)) {
        Files.delete(dst.resolve(f));
      }
    }
    for (String f : want) {
      Path target = dst.resolve(f);
      Files.createDirectories(target.getParent());
      Files.copy(src.resolve(f), target, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
    }
    System.out.println("synced " + want.size() + " fixture files");
  }

  private static TreeSet<String> list(Path root) throws IOException {
    try (Stream<Path> s = Files.walk(root)) {
      return s.filter(Files::isRegularFile)
          .map(p -> root.relativize(p).toString().replace('\\', '/'))
          .collect(Collectors.toCollection(TreeSet::new));
    }
  }
}
