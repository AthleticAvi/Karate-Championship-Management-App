package com.management.launcher;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import javax.xml.xpath.XPath;
import javax.xml.xpath.XPathExpressionException;
import javax.xml.xpath.XPathFactory;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.xml.sax.InputSource;

/** The two poms are built apart, so this keeps them on the same driver, JDK and checks. */
class LauncherPomTest {

  private static final Path LAUNCHER = Path.of("").toAbsolutePath();

  @ParameterizedTest
  @ValueSource(
      strings = {
        "parent/version",
        "version",
        "properties/java.version",
        "properties/spotless.version",
        "properties/google-java-format.version",
        "properties/maven-checkstyle-plugin.version",
        "properties/checkstyle.version",
        "properties/error-prone.version",
        "properties/nullaway.version"
      })
  void version_isTheRootPoms(String element) throws XPathExpressionException {
    assertThat(read(LAUNCHER.resolve("pom.xml"), element))
        .isNotEmpty()
        .isEqualTo(read(LAUNCHER.resolveSibling("pom.xml"), element));
  }

  private static String read(Path pom, String element) throws XPathExpressionException {
    StringBuilder path = new StringBuilder("/*[local-name()='project']");
    for (String step : element.split("/", -1)) {
      path.append("/*[local-name()='").append(step).append("']");
    }
    XPath xpath = XPathFactory.newInstance().newXPath();
    return xpath.evaluate(path.toString(), new InputSource(pom.toUri().toString())).strip();
  }
}
