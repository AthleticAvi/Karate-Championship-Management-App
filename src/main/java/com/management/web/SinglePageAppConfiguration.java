package com.management.web;

import java.util.List;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.ViewControllerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * The UI's static build, served at the same address as the API, so the UI needs no CORS.
 *
 * <p>The framework serves the files, from the folder {@code spring.web.resources.static-locations}
 * names. This adds the pages: each answers {@code index.html}, and the UI reads its own path. See
 * {@code [ui]} in {@code src/main/java/com/management/web/README.md}.
 *
 * <p><strong>{@code /} is a page too, and not the framework's welcome page.</strong> That looks for
 * {@code index.html} once, at startup, and answers only a request that accepts HTML, so a folder
 * filled after startup would serve every page but {@code /} until a restart.
 *
 * <p><strong>Each page and file is listed, as each endpoint is.</strong> The security chain permits
 * exactly these to anyone, for {@code GET} only, and denies the rest. So a page the UI adds needs a
 * row here, and the API and the actuator never answer {@code index.html}.
 */
@Configuration(proxyBeanMethods = false)
public class SinglePageAppConfiguration implements WebMvcConfigurer {

  /** The address itself and the pages the UI routes. Each answers {@code index.html}. */
  public static final List<String> PAGES = List.of("/", "/control", "/display");

  /**
   * The files of a Vite build: the page, the hashed build output, and what it copies to the root
   * from its {@code public} folder, an icon and fonts.
   */
  public static final List<String> FILES =
      List.of("/index.html", "/assets/**", "/favicon.ico", "/favicon.svg", "/fonts/**");

  private static final String INDEX = "forward:/index.html";

  @Override
  public void addViewControllers(ViewControllerRegistry registry) {
    PAGES.forEach(page -> registry.addViewController(page).setViewName(INDEX));
  }
}
