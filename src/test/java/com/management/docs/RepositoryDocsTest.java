package com.management.docs;

import static java.util.stream.Collectors.toSet;
import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import javax.xml.xpath.XPathExpressionException;
import javax.xml.xpath.XPathFactory;
import org.junit.jupiter.api.Test;
import org.xml.sax.InputSource;

/**
 * Keeps the project's docs honest: every rule a README cites real, and the Java version in step.
 * The context checks own the indexes, the scaffold and the generic workflow.
 *
 * <p>A backticked lowerCamel name with an underscore and a capital letter in a project README, such
 * as {@code `layers_areFreeOfCycles`}, is a citation of an {@code ArchitectureTest} rule. Cite any
 * other test method some other way, or this test takes it for an unknown rule.
 */
class RepositoryDocsTest {

  private static final Path ROOT = Path.of("").toAbsolutePath();
  private static final String ARCHITECTURE_TEST = "com.management.architecture.ArchitectureTest";
  private static final Pattern RULE_CITATION =
      Pattern.compile("`([a-z][A-Za-z0-9]*(?:_[a-z][A-Za-z0-9]*)+)`");

  @Test
  void javaVersionFile_matchesThePom() throws IOException, XPathExpressionException {
    String pomVersion =
        XPathFactory.newInstance()
            .newXPath()
            .evaluate(
                "/*[local-name()='project']/*[local-name()='properties']"
                    + "/*[local-name()='java.version']",
                new InputSource(ROOT.resolve("pom.xml").toUri().toString()));

    assertThat(Files.readString(ROOT.resolve(".java-version")).strip())
        .as(".java-version feeds CI, the pom property feeds the build: they must agree")
        .isEqualTo(pomVersion);
  }

  /** A README that names a rule names one that exists: a renamed rule fails here. */
  @Test
  void citedRules_existInArchitectureTest() throws IOException, ClassNotFoundException {
    Set<String> rules = rules();
    assertThat(rules).contains("layers_areFreeOfCycles");
    List<String> unknown = new ArrayList<>();
    for (Path doc : projectDocs()) {
      for (String name : unknownRules(read(doc), rules)) {
        unknown.add(ROOT.relativize(doc) + ": " + name);
      }
    }

    assertThat(unknown).isEmpty();
  }

  @Test
  void unknownRules_findsEveryCitedNameNoRuleHas() {
    Set<String> rules = Set.of("layers_areFreeOfCycles");

    assertThat(unknownRules("a strict rule, `layers_areFreeOfCycles`", rules)).isEmpty();
    assertThat(unknownRules("a strict rule, `layers_areFreeOfLoops`", rules))
        .containsExactly("layers_areFreeOfLoops");
    assertThat(unknownRules("a strict rule, `layers_areFree_ofCycles`", rules))
        .containsExactly("layers_areFree_ofCycles");
    assertThat(unknownRules("on `pull_request`, `snake_case` and `spring.main`", rules)).isEmpty();
  }

  /** The names cited as rules in {@code text} that are not in {@code rules}. */
  static List<String> unknownRules(String text, Set<String> rules) {
    return RULE_CITATION
        .matcher(text)
        .results()
        .map(match -> match.group(1))
        .filter(name -> name.chars().anyMatch(Character::isUpperCase))
        .filter(name -> !rules.contains(name))
        .distinct()
        .toList();
  }

  /**
   * The names of {@code ArchitectureTest}'s rules, its {@code @Test} methods. The class is loaded,
   * not initialised, so its classes are not imported.
   */
  private static Set<String> rules() throws ClassNotFoundException {
    return Arrays.stream(
            Class.forName(ARCHITECTURE_TEST, false, RepositoryDocsTest.class.getClassLoader())
                .getDeclaredMethods())
        .filter(method -> method.isAnnotationPresent(Test.class))
        .map(Method::getName)
        .collect(toSet());
  }

  /** Every README under the sources and the configuration, and the root docs. */
  private static List<Path> projectDocs() throws IOException {
    List<Path> docs = new ArrayList<>();
    for (String folder : List.of("src", "config")) {
      try (Stream<Path> paths = Files.walk(ROOT.resolve(folder))) {
        paths
            .filter(path -> path.getFileName().toString().equals("README.md"))
            .sorted()
            .forEach(docs::add);
      }
    }
    for (String name : List.of("README.md", "CONTRIBUTING.md")) {
      if (Files.exists(ROOT.resolve(name))) {
        docs.add(ROOT.resolve(name));
      }
    }
    return docs;
  }

  private static String read(Path path) throws IOException {
    return Files.readString(path).replace("\r\n", "\n");
  }
}
