package com.management.launcher;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.ComponentOrientation;
import java.awt.FlowLayout;
import java.awt.Image;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JPanel;
import javax.swing.JProgressBar;

/** The launcher's one small window: progress while it works, then the two things to do. */
final class StatusWindow extends JFrame {

  private static final long serialVersionUID = 1L;
  private static final int GAP = 12;
  private static final int BORDER = 16;

  StatusWindow(Image icon) {
    setTitle(Message.PROGRAM.label());
    setIconImage(icon);
    setResizable(false);
  }

  /** Nothing to press, and closing it does nothing: work is under way. */
  void showProgress(Message message) {
    setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
    JProgressBar bar = new JProgressBar();
    bar.setIndeterminate(true);
    present(message, bar);
  }

  /** The two actions. Closing it hides it, or minimises it where no tray icon can bring it back. */
  void showRunning(Runnable open, Runnable stop, boolean hasTray) {
    setDefaultCloseOperation(hasTray ? HIDE_ON_CLOSE : DO_NOTHING_ON_CLOSE);
    JButton openButton = new JButton(Message.OPEN_CONTROL.label());
    openButton.addActionListener(event -> open.run());
    JButton stopButton = new JButton(Message.STOP.label());
    stopButton.addActionListener(event -> stop.run());
    JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEADING, GAP, 0));
    buttons.setComponentOrientation(ComponentOrientation.RIGHT_TO_LEFT);
    buttons.add(openButton);
    buttons.add(stopButton);
    present(Message.RUNNING, buttons);
    if (!hasTray) {
      setExtendedState(ICONIFIED);
    }
  }

  private void present(Message message, Component below) {
    JPanel content = new JPanel(new BorderLayout(GAP, GAP));
    content.setBorder(BorderFactory.createEmptyBorder(BORDER, BORDER, BORDER, BORDER));
    content.add(new BilingualText(message, ""), BorderLayout.CENTER);
    content.add(below, BorderLayout.PAGE_END);
    setContentPane(content);
    setExtendedState(NORMAL);
    pack();
    setLocationRelativeTo(null);
    setVisible(true);
    toFront();
  }
}
