package com.management.launcher;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.ComponentOrientation;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridLayout;
import java.util.Optional;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JTextField;
import javax.swing.SwingConstants;
import org.jspecify.annotations.Nullable;

/** Asks for the first Admin, and stays open until the answer is one the application takes. */
final class FirstAdminDialog extends JDialog {

  private static final long serialVersionUID = 1L;
  private static final int COLUMNS = 24;
  private static final int GAP = 10;
  private static final int BORDER = 16;
  private static final float FIELD_SIZE = 16f;
  private static final float LABEL_SIZE = 14f;
  private static final Color PROBLEM = new Color(0xB00020);

  private final JTextField username = field(new JTextField(COLUMNS), "username");
  private final JPasswordField password = field(new JPasswordField(COLUMNS), "password");
  private final JPasswordField repeated = field(new JPasswordField(COLUMNS), "repeated");
  private final JPanel problem = new JPanel(new BorderLayout());
  private transient @Nullable FirstAdmin answer;

  FirstAdminDialog(@Nullable Message refusal) {
    setTitle(Message.PROGRAM.label());
    setModalityType(ModalityType.APPLICATION_MODAL);
    setDefaultCloseOperation(DISPOSE_ON_CLOSE);
    setAlwaysOnTop(true);

    JPanel content = new JPanel(new BorderLayout(GAP, GAP));
    content.setBorder(BorderFactory.createEmptyBorder(BORDER, BORDER, BORDER, BORDER));
    content.add(new BilingualText(Message.FIRST_ADMIN, ""), BorderLayout.PAGE_START);
    content.add(fields(), BorderLayout.CENTER);
    content.add(buttons(), BorderLayout.PAGE_END);
    setContentPane(content);
    if (refusal != null) {
      show(refusal);
    }
    fit();
  }

  /** What was entered, or empty when the dialog was closed. Shows the dialog and waits for it. */
  Optional<FirstAdmin> ask() {
    setVisible(true);
    return answer();
  }

  /** What was saved so far. */
  Optional<FirstAdmin> answer() {
    return Optional.ofNullable(answer);
  }

  private JPanel fields() {
    JCheckBox show = new JCheckBox(Message.SHOW_PASSWORD.label());
    show.setComponentOrientation(ComponentOrientation.RIGHT_TO_LEFT);
    show.setHorizontalAlignment(SwingConstants.LEADING);
    char hidden = password.getEchoChar();
    show.addActionListener(event -> {
      char echo = show.isSelected() ? (char) 0 : hidden;
      password.setEchoChar(echo);
      repeated.setEchoChar(echo);
    });

    JPanel fields = new JPanel(new GridLayout(0, 1, 0, GAP / 2));
    addField(fields, Message.USERNAME, username);
    addField(fields, Message.PASSWORD, password);
    addField(fields, Message.REPEAT_PASSWORD, repeated);
    fields.add(show);

    JPanel centre = new JPanel(new BorderLayout(GAP, GAP));
    centre.add(fields, BorderLayout.CENTER);
    centre.add(problem, BorderLayout.PAGE_END);
    return centre;
  }

  private static void addField(JPanel fields, Message name, JTextField field) {
    JLabel label = new JLabel(name.label());
    label.setComponentOrientation(ComponentOrientation.RIGHT_TO_LEFT);
    label.setHorizontalAlignment(SwingConstants.LEADING);
    label.setFont(label.getFont().deriveFont(LABEL_SIZE));
    label.setLabelFor(field);
    fields.add(label);
    fields.add(field);
  }

  private JPanel buttons() {
    JButton save = new JButton(Message.SAVE.label());
    save.setName("save");
    save.addActionListener(event -> save());
    JButton cancel = new JButton(Message.CANCEL.label());
    cancel.setName("cancel");
    cancel.addActionListener(event -> dispose());
    getRootPane().setDefaultButton(save);

    JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEADING, GAP, 0));
    buttons.setComponentOrientation(ComponentOrientation.RIGHT_TO_LEFT);
    buttons.add(save);
    buttons.add(cancel);
    return buttons;
  }

  private void save() {
    String name = username.getText().strip();
    String secret = new String(password.getPassword());
    Optional<Message> wrong =
        FirstAdmin.problemWith(name, secret, new String(repeated.getPassword()));
    if (wrong.isPresent()) {
      show(wrong.get());
      fit();
      return;
    }
    answer = new FirstAdmin(name, secret);
    dispose();
  }

  private void show(Message wrong) {
    problem.removeAll();
    BilingualText text = new BilingualText(wrong, "");
    for (Component line : text.getComponents()) {
      line.setForeground(PROBLEM);
    }
    problem.add(text);
  }

  private void fit() {
    pack();
    setLocationRelativeTo(null);
  }

  private static <T extends JComponent> T field(T field, String name) {
    field.setName(name);
    field.setFont(field.getFont().deriveFont(Font.PLAIN, FIELD_SIZE));
    return field;
  }
}
