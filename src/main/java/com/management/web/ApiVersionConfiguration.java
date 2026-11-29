package com.management.web;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.HandlerTypePredicate;
import org.springframework.web.servlet.config.annotation.PathMatchConfigurer;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * The one place the API version is named: every {@code @RestController} of this application answers
 * under it, a new feature's included, with no list to keep.
 *
 * <p>Scoped to this application's packages and to that annotation, so the actuator, the error path
 * and any library controller stay where they are. A constant and not a setting, because a client
 * depends on the path: it is a contract, not something a deployment tunes.
 */
@Configuration(proxyBeanMethods = false)
public class ApiVersionConfiguration implements WebMvcConfigurer {

  public static final String PREFIX = "/api/v1";

  @Override
  public void configurePathMatch(PathMatchConfigurer configurer) {
    configurer.addPathPrefix(
        PREFIX,
        HandlerTypePredicate.forBasePackage("com.management")
            .and(HandlerTypePredicate.forAnnotation(RestController.class)));
  }
}
