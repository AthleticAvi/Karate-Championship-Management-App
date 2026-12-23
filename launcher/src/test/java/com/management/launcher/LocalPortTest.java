package com.management.launcher;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import org.junit.jupiter.api.Test;

class LocalPortTest {

  @Test
  void isFree_whileSomethingListensOnLoopback_isFalse() throws IOException {
    int port;
    try (ServerSocket other = new ServerSocket(0, 1, InetAddress.ofLiteral("127.0.0.1"))) {
      port = other.getLocalPort();
      assertThat(LocalPort.isFree(port)).isFalse();
    }
    assertThat(LocalPort.isFree(port)).isTrue();
  }

  @Test
  void isFree_whileSomethingListensOnEveryAddress_isFalse() throws IOException {
    try (ServerSocket other = new ServerSocket(0)) {
      assertThat(LocalPort.isFree(other.getLocalPort())).isFalse();
    }
  }
}
