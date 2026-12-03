package com.management.config;

import java.io.IOException;
import java.nio.file.InvalidPathException;
import java.util.Arrays;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.web.WebProperties;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.io.Resource;
import org.springframework.core.io.ResourceLoader;
import org.springframework.stereotype.Component;

/**
 * Warns once the application is ready when the UI folder does not exist or holds no {@code
 * index.html}, naming the folder as resolved, so a broken install shows in the log and not only as
 * a 404 on every page.
 *
 * <p><strong>Startup never stops.</strong> The API works without a UI, and a hosted server may
 * serve none. See {@code [ui]} in {@code src/main/java/com/management/config/README.md}.
 *
 * <p>The folder is read from the framework's own binding and resolved by the context, as the
 * framework resolves it to serve the files, so a relative folder is named as the working directory
 * makes it. A setting that names several folders warns only when none holds {@code index.html},
 * once for each.
 */
@Component
class UiFolderCheck {

  private static final Logger log = LoggerFactory.getLogger(UiFolderCheck.class);

  private static final String INDEX = "index.html";

  private final WebProperties web;
  private final ResourceLoader resources;

  UiFolderCheck(WebProperties web, ResourceLoader resources) {
    this.web = web;
    this.resources = resources;
  }

  @EventListener(ApplicationReadyEvent.class)
  void warnWhenTheUiIsMissing() {
    List<Resource> folders =
        Arrays.stream(web.getResources().getStaticLocations()).map(resources::getResource).toList();
    if (folders.stream().anyMatch(UiFolderCheck::holdsIndex)) {
      return;
    }
    for (Resource folder : folders) {
      if (folder.exists()) {
        log.warn(
            "The UI folder {} holds no readable index.html, so every page answers 404. Copy the"
                + " UI build into it.",
            nameOf(folder));
      } else {
        log.warn(
            "The UI folder {} does not exist, so every page answers 404. Set UI_LOCATION"
                + " (spring.web.resources.static-locations) to the folder of the UI build.",
            nameOf(folder));
      }
    }
  }

  private static boolean holdsIndex(Resource folder) {
    try {
      return folder.createRelative(INDEX).isReadable();
    } catch (IOException unresolvable) {
      return false;
    }
  }

  /**
   * The absolute, normalised path of a folder on disk, or the framework's description of it, also
   * for a path the file system refuses, such as a quote in it on Windows: the check never stops
   * startup.
   */
  private static String nameOf(Resource folder) {
    if (folder.isFile()) {
      try {
        return folder.getFile().toPath().toAbsolutePath().normalize().toString();
      } catch (IOException | InvalidPathException notOnDisk) {
        return folder.getDescription();
      }
    }
    return folder.getDescription();
  }
}
