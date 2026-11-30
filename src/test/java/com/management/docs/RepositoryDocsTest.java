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
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import javax.xml.xpath.XPathExpressionException;
import javax.xml.xpath.XPathFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.xml.sax.InputSource;

/**
 * Keeps the docs in this repository honest: indexes current, scaffold intact, workflow generic, and
 * every rule a README cites real.
 *
 * <p>A word list only catches known terms. It reduces the risk of a leak and proves nothing more.
 *
 * <p>A backticked lowerCamel name with an underscore and a capital letter in a project README, such
 * as {@code `layers_areFreeOfCycles`}, is a citation of an {@code ArchitectureTest} rule. Cite any
 * other test method some other way, or this test takes it for an unknown rule.
 */
class RepositoryDocsTest {

  private static final Path ROOT = Path.of("").toAbsolutePath();
  private static final Path WORKFLOW = ROOT.resolve(IndexGenerator.WORKFLOW);
  private static final String ARCHITECTURE_TEST = "com.management.architecture.ArchitectureTest";
  private static final Pattern RULE_CITATION =
      Pattern.compile("`([a-z][A-Za-z0-9]*(?:_[a-z][A-Za-z0-9]*)+)`");
  private static final List<String> PROJECT_TERMS =
      List.of(
          "kumite",
          "karate",
          "championship",
          "ippon",
          "waza-ari",
          "wazari",
          "yuko",
          "hansoku",
          "senshu",
          "kiken",
          "com.management",
          "com/management");
  private static final List<String> STACK_TERMS =
      List.of(
          "java",
          "spring",
          "spring boot",
          "maven",
          "mongodb",
          "junit",
          "mockito",
          "testcontainers",
          "archunit",
          "checkstyle",
          "spotless",
          "python",
          "ffmpeg");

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

  @Test
  void indexes_areCurrent() throws IOException {
    for (Map.Entry<Path, String> entry : IndexGenerator.expected(ROOT).entrySet()) {
      assertThat(IndexGenerator.read(entry.getKey()))
          .as("stale index in %s, run the index generator", ROOT.relativize(entry.getKey()))
          .isEqualTo(entry.getValue());
    }
  }

  @Test
  void scaffold_hasNoStructureProblems() throws IOException {
    assertThat(IndexGenerator.structureProblems(ROOT)).isEmpty();
  }

  @ParameterizedTest
  @MethodSource("workflowFiles")
  void workflowFile_namesNoProjectTerm(Path file) throws IOException {
    assertThat(found(PROJECT_TERMS, generic(file))).isEmpty();
  }

  @ParameterizedTest
  @MethodSource("genericFiles")
  void fileOutsideTechnologyFolders_namesNoStack(Path file) throws IOException {
    assertThat(found(STACK_TERMS, generic(file))).isEmpty();
  }

  @Test
  void found_matchesWholeTermsOnly() {
    assertThat(found(List.of("java"), "written in java here")).containsExactly("java");
    assertThat(found(List.of("java"), "javascript and javadoc")).isEmpty();
    assertThat(found(List.of("spring"), "a spring-boot service")).containsExactly("spring");
  }

  /** A README that names a rule names one that exists: a renamed rule fails here. */
  @Test
  void citedRules_existInArchitectureTest() throws IOException, ClassNotFoundException {
    Set<String> rules = rules();
    assertThat(rules).contains("layers_areFreeOfCycles");
    List<String> unknown = new ArrayList<>();
    for (Path doc : projectDocs()) {
      for (String name : unknownRules(IndexGenerator.read(doc), rules)) {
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

  static Stream<Path> workflowFiles() throws IOException {
    return IndexGenerator.markdownUnder(WORKFLOW).stream();
  }

  static Stream<Path> genericFiles() throws IOException {
    return workflowFiles()
        .filter(path ->
            !IndexGenerator.isTechnologyFile(
                WORKFLOW.relativize(path).toString().replace('\\', '/')));
  }

  private static List<String> found(List<String> terms, String text) {
    return terms.stream()
        .filter(term ->
            Pattern.compile("(?<!\\w)" + Pattern.quote(term) + "(?!\\w)").matcher(text).find())
        .toList();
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
      IndexGenerator.markdownUnder(ROOT.resolve(folder)).stream()
          .filter(path -> path.getFileName().toString().equals("README.md"))
          .forEach(docs::add);
    }
    for (String name : List.of("README.md", "CONTRIBUTING.md")) {
      if (Files.exists(ROOT.resolve(name))) {
        docs.add(ROOT.resolve(name));
      }
    }
    return docs;
  }

  /** Lower-cased text, without the README's generated catalogue of technology paths. */
  private static String generic(Path file) throws IOException {
    String text = IndexGenerator.read(file).toLowerCase(Locale.ROOT);
    if (file.equals(WORKFLOW.resolve("README.md"))) {
      int start = text.indexOf("## catalogue");
      int end = text.indexOf("## [", start);
      return text.substring(0, start) + text.substring(end);
    }
    return text;
  }
}
