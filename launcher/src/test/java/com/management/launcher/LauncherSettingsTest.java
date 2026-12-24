package com.management.launcher;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.util.Properties;
import org.junit.jupiter.api.Test;

class LauncherSettingsTest {

  /** The ports the application's local profile and its documentation name. */
  @Test
  void load_withNothingSet_usesTheInstalledPorts() {
    LauncherSettings settings = LauncherSettings.load(new Properties());

    assertThat(settings.appPort()).isEqualTo(8787);
    assertThat(settings.mongoPort()).isEqualTo(27027);
  }

  @Test
  void load_withSystemProperty_usesIt() {
    assertThat(LauncherSettings.load(with("launcher.mongo-port", "27127")).mongoPort())
        .isEqualTo(27127);
  }

  @Test
  void load_withValueThatCannotWork_namesTheSetting() {
    for (String value : new String[] {"", "many", "0", "-1", "65536"}) {
      assertThatIllegalArgumentException()
          .isThrownBy(() -> LauncherSettings.load(with("launcher.app-port", value)))
          .withMessageContaining("launcher.app-port");
    }
  }

  private static Properties with(String name, String value) {
    Properties overrides = new Properties();
    overrides.setProperty(name, value);
    return overrides;
  }
}
