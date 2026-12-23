package africa.paypetal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

/** Runs every shared fixture. */
class FixturesTest {
  static final Path DIR = Paths.get("src", "test", "resources", "fixtures");

  static List<Path> fixtures() throws Exception {
    try (Stream<Path> s = Files.walk(DIR)) {
      return s.filter(p -> p.toString().endsWith(".json")).sorted().collect(Collectors.toList());
    }
  }

  @Test
  void allFixturesArePresent() throws Exception {
    assertTrue(fixtures().size() >= 148, "expected the shared fixtures; run java scripts/SyncFixtures.java");
  }

  @TestFactory
  Stream<DynamicTest> sharedFixtures() throws Exception {
    return fixtures().stream()
        .map(
            p ->
                DynamicTest.dynamicTest(
                    DIR.relativize(p).toString(),
                    () -> {
                      Map<String, Object> fx = FixtureRunner.load(p);
                      List<String> failures =
                          "webhook".equals(fx.get("kind"))
                              ? FixtureRunner.runWebhookFixture(fx)
                              : FixtureRunner.runApiFixture(fx);
                      assertEquals(List.of(), failures, String.valueOf(fx.get("description")));
                    }));
  }
}
