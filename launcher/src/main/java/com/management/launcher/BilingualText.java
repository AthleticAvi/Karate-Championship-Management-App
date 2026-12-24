package com.management.launcher;

import java.awt.ComponentOrientation;
import java.awt.Font;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JPanel;
import javax.swing.JTextArea;
import javax.swing.UIManager;

/** A message on screen: Arabic from the right, English under it, then what it is about. */
final class BilingualText extends JPanel {

  private static final long serialVersionUID = 1L;
  private static final int COLUMNS = 36;
  private static final int GAP = 10;
  private static final float ARABIC_SIZE = 18f;
  private static final float ENGLISH_SIZE = 14f;

  BilingualText(Message message, String detail) {
    setLayout(new BoxLayout(this, BoxLayout.PAGE_AXIS));
    add(line(message.arabic(), ARABIC_SIZE, ComponentOrientation.RIGHT_TO_LEFT));
    add(Box.createVerticalStrut(GAP));
    add(line(message.english(), ENGLISH_SIZE, ComponentOrientation.LEFT_TO_RIGHT));
    if (!detail.isEmpty()) {
      add(Box.createVerticalStrut(GAP));
      add(line(detail, ENGLISH_SIZE, ComponentOrientation.LEFT_TO_RIGHT));
    }
  }

  /** Text that wraps. It takes no focus, so the first field or button does. */
  private static JTextArea line(String text, float size, ComponentOrientation orientation) {
    JTextArea area = new JTextArea(text);
    Font font = UIManager.getFont("Label.font").deriveFont(size);
    area.setFont(font);
    area.setComponentOrientation(orientation);
    area.setColumns(COLUMNS);
    area.setLineWrap(true);
    area.setWrapStyleWord(true);
    area.setEditable(false);
    area.setFocusable(false);
    area.setOpaque(false);
    area.setBorder(BorderFactory.createEmptyBorder());
    // A wrapped area knows its height only once it has a width.
    area.setSize(area.getPreferredSize().width, Short.MAX_VALUE);
    return area;
  }
}
