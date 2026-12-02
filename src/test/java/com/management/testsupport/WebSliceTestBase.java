package com.management.testsupport;

import com.management.account.service.AccountService;
import com.management.athlete.service.AthleteService;
import com.management.config.AthleteProperties;
import com.management.config.KumiteGameProperties;
import com.management.kumitegame.service.KumiteGameService;
import com.management.kumitegame.web.SubscriberRegistry;
import com.management.referee.service.RefereeService;
import com.management.security.SecurityConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/**
 * The one web-slice configuration, stated once so every controller slice shares a cached context.
 *
 * <p><strong>Why a base class.</strong> The framework caches a context per distinct configuration,
 * and the key includes the annotation set and the set of mocked bean types. Two slice classes that
 * each declared their own configuration would be two context builds — the thing that comes to
 * dominate suite time as the number of slice classes grows. Subclasses declare identical mocked
 * beans for the same reason.
 *
 * <p><strong>No configuration anchor of our own.</strong> {@code @WebMvcTest} walks up the package
 * tree and finds {@code com.management.KumiteGameStarter} — since #46 put it at the root, the
 * search finds the real application class, and the slice's own filters keep the context to the web
 * layer: controllers and advice start, services and repositories do not. The empty {@code
 * SliceTestConfiguration} that used to stand in for it is gone.
 *
 * <p>Only the web layer starts: no database, no service logic. That is what makes these tests cost
 * milliseconds rather than seconds, and it is why they are the right place for routing, status
 * codes and serialisation and the wrong place for anything else.
 *
 * <p><strong>Active profile: test.</strong> Stated here rather than per subclass, so the slice
 * still resolves to one cached context. It matches {@code IntegrationTestBase}: every test in the
 * suite runs under {@code test}, and none under the {@code dev} profile meant for a developer's
 * machine.
 *
 * <p><strong>The real security rules.</strong> Left alone, the slice applies the framework's
 * default security instead, because a configuration class is not part of it. Importing the real one
 * means every slice test goes through the real chain, and a test that writes names who is asking.
 *
 * <p><strong>The settings, bound as in the application.</strong> A slice binds no settings record
 * of its own: the game controller and the exception handler read the side colours, and an athlete's
 * weight is checked against its limit.
 */
@WebMvcTest
@Import(SecurityConfiguration.class)
@EnableConfigurationProperties({KumiteGameProperties.class, AthleteProperties.class})
@ActiveProfiles("test")
public abstract class WebSliceTestBase {

  /** The chain reads accounts through this, so a slice decides who exists. */
  @MockitoBean private AccountService accountService;

  /** The feature services, here rather than in each slice, so every slice shares one context. */
  @MockitoBean private RefereeService refereeService;

  @MockitoBean private AthleteService athleteService;

  @MockitoBean private KumiteGameService kumiteGameService;

  /** The game controller opens its streams here, which a slice does not start. */
  @MockitoBean private SubscriberRegistry subscriberRegistry;

  protected AccountService accountService() {
    return accountService;
  }

  protected RefereeService refereeService() {
    return refereeService;
  }

  protected AthleteService athleteService() {
    return athleteService;
  }

  protected KumiteGameService kumiteGameService() {
    return kumiteGameService;
  }

  protected SubscriberRegistry subscriberRegistry() {
    return subscriberRegistry;
  }
}
