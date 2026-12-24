package com.management.launcher;

import java.awt.AWTException;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.EventQueue;
import java.awt.Graphics2D;
import java.awt.Image;
import java.awt.MenuItem;
import java.awt.PopupMenu;
import java.awt.RenderingHints;
import java.awt.SystemTray;
import java.awt.TrayIcon;
import java.awt.Window;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.net.URI;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import java.util.logging.Level;
import java.util.logging.Logger;
import javax.swing.JDialog;
import javax.swing.JOptionPane;
import javax.swing.UIManager;
import org.jspecify.annotations.Nullable;

/** The operator's screen: a small window, a tray icon and Microsoft Edge. */
final class SwingScreen implements OperatorScreen {

  private static final Logger log = Logger.getLogger(SwingScreen.class.getName());
  private static final Color RED = new Color(0xC62828);
  private static final Color BLUE = new Color(0x1565C0);

  private final InstallFolder install;
  private final Commands commands;
  private volatile boolean dismissed;

  // Used on the event thread only.
  private @Nullable StatusWindow window;
  private @Nullable TrayIcon trayIcon;

  SwingScreen(InstallFolder install, Commands commands) {
    this.install = install;
    this.commands = commands;
    try {
      UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
    } catch (Exception e) {
      log.log(Level.WARNING, "The system look is not available", e);
    }
  }

  @Override
  public void showProgress(Message message) {
    onEventThread(() -> window().showProgress(message));
  }

  @Override
  public Optional<FirstAdmin> askFirstAdmin(@Nullable Message refusal) {
    AtomicReference<@Nullable FirstAdmin> answer = new AtomicReference<>();
    onEventThread(() -> {
      if (!dismissed) {
        window().setVisible(false);
        answer.set(new FirstAdminDialog(refusal).ask().orElse(null));
      }
    });
    return Optional.ofNullable(answer.get());
  }

  @Override
  public void showRunning() {
    onEventThread(() -> {
      boolean hasTray = addTrayIcon();
      window().showRunning(commands::requestOpen, this::confirmStop, hasTray);
      if (hasTray) {
        window().setVisible(false);
      }
    });
  }

  /** The icon is a convenience: without it, the window stays in the task bar and does the same. */
  private boolean addTrayIcon() {
    if (!SystemTray.isSupported()) {
      return false;
    }
    PopupMenu menu = new PopupMenu();
    menu.add(item(Message.OPEN_CONTROL, commands::requestOpen));
    menu.add(item(Message.STOP, this::confirmStop));
    TrayIcon icon = new TrayIcon(picture(), Message.PROGRAM.label(), menu);
    icon.setImageAutoSize(true);
    icon.addMouseListener(
        new MouseAdapter() {
          @Override
          public void mouseClicked(MouseEvent event) {
            if (event.getButton() == MouseEvent.BUTTON1) {
              window().setVisible(true);
              window().toFront();
            }
          }
        });
    try {
      SystemTray.getSystemTray().add(icon);
    } catch (AWTException e) {
      log.log(Level.WARNING, "The tray icon could not be added", e);
      return false;
    }
    trayIcon = icon;
    icon.displayMessage(
        Message.RUNNING.arabic(),
        Message.RUNNING_HINT.arabic() + "\n" + Message.RUNNING_HINT.english(),
        TrayIcon.MessageType.INFO);
    return true;
  }

  private static MenuItem item(Message message, Runnable action) {
    MenuItem item = new MenuItem(message.label());
    item.addActionListener(event -> action.run());
    return item;
  }

  private void confirmStop() {
    Object[] choices = {Message.STOP.label(), Message.CANCEL.label()};
    if (ask(new BilingualText(Message.CONFIRM_STOP, ""), JOptionPane.WARNING_MESSAGE, choices)
        == JOptionPane.YES_OPTION) {
      commands.requestStop();
    }
  }

  /**
   * Does not wait for the failure message to be read, and leaves the window alone: the program
   * still runs, and must still be watched and stopped.
   */
  @Override
  public void openControl(URI address) {
    try {
      EdgeWindow.open(address, install.browserProfile());
    } catch (IOException e) {
      log.log(Level.WARNING, "Edge could not be opened", e);
      EventQueue.invokeLater(() ->
          ask(
              new BilingualText(Message.BROWSER_FAILED, address.toString()),
              JOptionPane.INFORMATION_MESSAGE,
              Message.CLOSE.label()));
    }
  }

  @Override
  public void tell(Message message, String detail) {
    onEventThread(() -> {
      if (dismissed) {
        return;
      }
      if (window != null) {
        window.setVisible(false);
      }
      ask(
          new BilingualText(message, detail),
          JOptionPane.INFORMATION_MESSAGE,
          Message.CLOSE.label());
    });
  }

  /**
   * On top of everything, because it has no window of its own to be found by. The last choice is
   * the one the Enter key takes, so it must be the harmless one.
   */
  private static int ask(BilingualText text, int kind, Object... choices) {
    JOptionPane pane =
        new JOptionPane(
            text, kind, JOptionPane.DEFAULT_OPTION, null, choices, choices[choices.length - 1]);
    JDialog dialog = pane.createDialog(null, Message.PROGRAM.label());
    dialog.setAlwaysOnTop(true);
    dialog.setVisible(true);
    dialog.dispose();
    for (int choice = 0; choice < choices.length; choice++) {
      if (choices[choice].equals(pane.getValue())) {
        return choice;
      }
    }
    return JOptionPane.CLOSED_OPTION;
  }

  @Override
  public void dismiss() {
    dismissed = true;
    EventQueue.invokeLater(() -> {
      for (Window open : Window.getWindows()) {
        if (open instanceof JDialog) {
          open.dispose();
        }
      }
    });
  }

  @Override
  public void close() {
    onEventThread(() -> {
      if (trayIcon != null) {
        SystemTray.getSystemTray().remove(trayIcon);
      }
      if (window != null) {
        window.dispose();
      }
    });
  }

  private StatusWindow window() {
    if (window == null) {
      window = new StatusWindow(picture());
    }
    return window;
  }

  /** Two halves in the two sides' colours. */
  private static Image picture() {
    int size = 32;
    BufferedImage image = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
    Graphics2D graphics = image.createGraphics();
    graphics.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
    graphics.setColor(RED);
    graphics.fillArc(2, 2, size - 4, size - 4, 90, 180);
    graphics.setColor(BLUE);
    graphics.fillArc(2, 2, size - 4, size - 4, 270, 180);
    graphics.setColor(Color.WHITE);
    graphics.setStroke(new BasicStroke(2));
    graphics.drawOval(2, 2, size - 4, size - 4);
    graphics.dispose();
    return image;
  }

  private static void onEventThread(Runnable work) {
    if (EventQueue.isDispatchThread()) {
      work.run();
      return;
    }
    try {
      EventQueue.invokeAndWait(work);
    } catch (InvocationTargetException e) {
      throw new IllegalStateException("The launcher's window failed", e.getCause());
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException("Interrupted while showing a window", e);
    }
  }
}
