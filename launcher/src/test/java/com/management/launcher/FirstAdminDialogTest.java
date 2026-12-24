package com.management.launcher;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import java.awt.Component;
import java.awt.Container;
import java.awt.EventQueue;
import java.awt.GraphicsEnvironment;
import java.lang.reflect.InvocationTargetException;
import java.util.ArrayList;
import java.util.List;
import javax.swing.JButton;
import javax.swing.text.JTextComponent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Fills the dialog in without showing it, so nothing appears on the screen of whoever builds. */
class FirstAdminDialogTest {

  @BeforeEach
  void requireDisplay() {
    assumeFalse(GraphicsEnvironment.isHeadless(), "SKIPPED: a dialog needs a display");
  }

  @Test
  void save_withGoodValues_answersThem() throws Exception {
    onEventThread(dialog -> {
      fill(dialog, " admin ", "secret 1", "secret 1");
      click(dialog, "save");

      assertThat(dialog.answer()).contains(new FirstAdmin("admin", "secret 1"));
    });
  }

  @Test
  void save_withProblem_saysItInBothLanguages() throws Exception {
    onEventThread(dialog -> {
      fill(dialog, "admin", "secret 1", "secret 2");
      click(dialog, "save");

      assertThat(dialog.answer()).isEmpty();
      assertThat(texts(dialog))
          .contains(Message.PASSWORDS_DIFFER.arabic(), Message.PASSWORDS_DIFFER.english());
    });
  }

  @Test
  void cancel_answersNothing() throws Exception {
    onEventThread(dialog -> {
      fill(dialog, "admin", "secret 1", "secret 1");
      click(dialog, "cancel");

      assertThat(dialog.answer()).isEmpty();
    });
  }

  @Test
  void refusal_isShownWhenAskingAgain() throws Exception {
    onEventThread(dialog -> assertThat(texts(dialog)).contains(Message.ADMIN_REFUSED.arabic()));
  }

  private interface DialogCheck {
    void on(FirstAdminDialog dialog);
  }

  private static void onEventThread(DialogCheck check) throws Exception {
    try {
      EventQueue.invokeAndWait(() -> {
        FirstAdminDialog dialog = new FirstAdminDialog(Message.ADMIN_REFUSED);
        try {
          check.on(dialog);
        } finally {
          dialog.dispose();
        }
      });
    } catch (InvocationTargetException e) {
      if (e.getCause() instanceof AssertionError failure) {
        throw failure;
      }
      throw e;
    }
  }

  private static void fill(FirstAdminDialog dialog, String username, String one, String two) {
    named(dialog, "username", JTextComponent.class).setText(username);
    named(dialog, "password", JTextComponent.class).setText(one);
    named(dialog, "repeated", JTextComponent.class).setText(two);
  }

  private static void click(FirstAdminDialog dialog, String name) {
    named(dialog, name, JButton.class).doClick();
  }

  private static List<String> texts(Container dialog) {
    return inside(dialog).stream()
        .filter(JTextComponent.class::isInstance)
        .map(component -> ((JTextComponent) component).getText())
        .toList();
  }

  private static <T> T named(Container dialog, String name, Class<T> type) {
    return inside(dialog).stream()
        .filter(component -> name.equals(component.getName()))
        .map(type::cast)
        .findFirst()
        .orElseThrow();
  }

  private static List<Component> inside(Container container) {
    List<Component> found = new ArrayList<>();
    for (Component child : container.getComponents()) {
      found.add(child);
      if (child instanceof Container nested) {
        found.addAll(inside(nested));
      }
    }
    return found;
  }
}
