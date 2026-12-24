package com.management.launcher;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;

/** Whether a loopback port is free for a server about to start. */
final class LocalPort {

  private static final int CONNECT_MILLIS = 500;

  private LocalPort() {
    throw new AssertionError("No instances");
  }

  /**
   * Both ways of asking, because Windows can let a bind to one address succeed beside a server
   * listening on every address.
   */
  static boolean isFree(int port) {
    InetSocketAddress address = new InetSocketAddress(InetAddress.ofLiteral("127.0.0.1"), port);
    try (Socket client = new Socket()) {
      client.connect(address, CONNECT_MILLIS);
      return false;
    } catch (IOException nobodyAnswers) {
      return canBind(address);
    }
  }

  private static boolean canBind(InetSocketAddress address) {
    try (ServerSocket server = new ServerSocket()) {
      server.bind(address);
      return true;
    } catch (IOException taken) {
      return false;
    }
  }
}
