package com.management.architecture;

import static com.tngtech.archunit.base.DescribedPredicate.not;
import static com.tngtech.archunit.core.domain.Dependency.Predicates.dependency;
import static com.tngtech.archunit.core.domain.Dependency.Predicates.dependencyTarget;
import static com.tngtech.archunit.core.domain.JavaCall.Predicates.target;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.RECORDS;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.assignableTo;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAPackage;
import static com.tngtech.archunit.core.domain.properties.CanBeAnnotated.Predicates.metaAnnotatedWith;
import static com.tngtech.archunit.core.domain.properties.HasName.AndFullName.Predicates.fullNameMatching;
import static com.tngtech.archunit.core.domain.properties.HasName.Predicates.name;
import static com.tngtech.archunit.core.domain.properties.HasOwner.Predicates.With.owner;
import static com.tngtech.archunit.lang.conditions.ArchConditions.onlyHaveDependenciesWhere;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.Architectures.layeredArchitecture;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;
import static org.assertj.core.api.Assertions.assertThat;

import com.management.kumitegame.web.KumiteGameController;
import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.Dependency;
import com.tngtech.archunit.core.domain.JavaAccess;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaModifier;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.CompositeArchRule;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.SimpleConditionEvent;
import com.tngtech.archunit.library.Architectures.LayeredArchitecture;
import com.tngtech.archunit.library.dependencies.SliceAssignment;
import com.tngtech.archunit.library.dependencies.SliceIdentifier;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.BeanFactory;
import org.springframework.beans.factory.ObjectFactory;
import org.springframework.beans.factory.annotation.Lookup;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;
import org.springframework.web.bind.annotation.RestController;

/**
 * The layer boundaries: gateways, business and data stay apart, inside every feature.
 *
 * <p>The two matrix rules are allowlists: each layer uses only what its README's {@code [may-call]}
 * names, and every class sits in a layer, so a new package is checked as soon as it exists. They
 * see only what the bytecode names: a compile-time constant is copied into the class that uses it,
 * so that edge is for review. See {@code [review-only-rules]} in {@code
 * context/workflow/tooling/static-analysis.md}.
 *
 * <p>Every rule is strict. A rule the code cannot yet pass may be frozen, its known violations
 * recorded in {@code config/archunit/frozen}: none is today. See {@code
 * src/main/java/com/management/README.md}.
 */
class ArchitectureTest {

  private static final String ROOT = "com.management";
  private static final Set<String> LAYER_NAMES =
      Set.of("web", "service", "rules", "domain", "data");

  private static final JavaClasses CLASSES =
      new ClassFileImporter()
          .withImportOption(new ImportOption.DoNotIncludeTests())
          .importPackages(ROOT);

  /** A feature is a top-level package split into layers, so a new one is checked unasked. */
  private static final Set<String> FEATURES =
      CLASSES.stream()
          .map(ArchitectureTest::packagePath)
          .filter(path -> path.size() > 3 && LAYER_NAMES.contains(path.get(3)))
          .map(path -> path.get(2))
          .collect(Collectors.toSet());

  // Rooted, because Spring has packages named web, data, domain and service too.
  private static final String WEB = ROOT + "..web..";
  private static final String SERVICE = ROOT + "..service..";
  private static final String RULES = ROOT + "..rules..";
  private static final String DOMAIN = ROOT + "..domain..";

  private static final String[] DOMAIN_AND_BUSINESS = {SERVICE, RULES, DOMAIN};

  /** The shared packages, one level deep, each a layer of its own. */
  private static final List<String> SHARED =
      List.of("web", "service", "domain", "data", "config", "filters", "security");

  /** The starter's own package, {@code com.management} itself, and nothing under it. */
  private static final String STARTER = "starter";

  /** The features a feature may use: only the game, which names athletes and referees. */
  private static final Map<String, Set<String>> MAY_USE =
      Map.of("kumitegame", Set.of("athlete", "referee"));

  /** A Spring bean: a class meta-annotated {@code @Component}, as {@code @Service} is. */
  private static final DescribedPredicate<JavaClass> BEAN =
      DescribedPredicate.describe("a bean", type -> type.isMetaAnnotatedWith(Component.class));

  /**
   * What a bean implements or extends: an interface that is not sealed, such as {@code
   * AthleteReferences}, or an abstract class, such as {@code IdentityService}. An enum or a record
   * is never one, though the compiler marks an enum with an abstract method abstract. An abstract
   * exception would be a port and a carrier both, so it fails the classification: none exists.
   */
  private static final DescribedPredicate<JavaClass> PORT =
      DescribedPredicate.describe(
          "a port",
          type ->
              type.isInterface()
                  ? !type.reflect().isSealed()
                  : !type.isEnum()
                      && !type.isRecord()
                      && type.getModifiers().contains(JavaModifier.ABSTRACT));

  /**
   * What a service hands out: a top-level record, enum, exception, or sealed interface whose every
   * permitted type is a carrier. A nested type is one only when it is a record, an enum or an
   * exception nested in a sealed carrier interface it implements, so a record nested in a bean is
   * not.
   */
  private static final DescribedPredicate<JavaClass> CARRIER =
      DescribedPredicate.describe("a carrier", ArchitectureTest::isCarrier);

  /**
   * A {@code service} class a gateway other than a controller may not use. An array by its kind.
   */
  private static final DescribedPredicate<JavaClass> IN_A_SERVICE_BUT_NOT_A_CARRIER =
      resideInAPackage(SERVICE)
          .and(not(CARRIER))
          .onResultOf(JavaClass::getBaseComponentType)
          .as("reside in a service package and are not a carrier");

  /**
   * Where the API description's types may appear: what describes the API, and what builds it. A
   * nested class is judged by the top-level class it sits in, so a helper nested in a bean passes
   * and a record nested in a mapper does not.
   */
  private static final DescribedPredicate<JavaClass> DESCRIBES_THE_API =
      resideInAPackage(WEB)
          .and(BEAN.or(RECORDS).or(metaAnnotatedWith(RestController.class)))
          .onResultOf(ArchitectureTest::topLevel)
          .as("reside in a web package and are, or sit in, a controller, a bean or a record");

  /**
   * What hands out a bean on demand, after the constructor ran, so a cycle through it starts:
   * {@code ObjectProvider} is an {@code ObjectFactory}, {@code ApplicationContext} a {@code
   * BeanFactory}, and {@code @Lookup} has Spring override a method to fetch one. The {@code
   * Provider} types are named, as neither is on the classpath.
   */
  private static final DescribedPredicate<JavaClass> LOOKS_UP_A_BEAN_LATER =
      assignableTo(ObjectFactory.class)
          .or(assignableTo(BeanFactory.class))
          .or(assignableTo(Lookup.class))
          .or(assignableTo("jakarta.inject.Provider"))
          .or(assignableTo("javax.inject.Provider"))
          .as("look up a bean later");

  /**
   * The one use of a lookup type outside {@code config}: the game controller takes the context to
   * read when the application started, which goes into its tags. The context type only, from that
   * controller only, and {@link #beanLookups_stayInConfig()} lets it call nothing else on it.
   */
  private static final DescribedPredicate<Dependency> READS_WHEN_THE_APPLICATION_STARTED =
      dependency(KumiteGameController.class, ApplicationContext.class);

  /**
   * Where the clock is declared: a configuration class in the settings package with a bean method
   * that returns a {@code Clock}. Keyed on the package, the stereotype and the bean, never a name.
   */
  private static final DescribedPredicate<JavaClass> CLOCK_CONFIGURATION =
      resideInAPackage(ROOT + ".config..")
          .and(metaAnnotatedWith(Configuration.class))
          .and(
              DescribedPredicate.describe(
                  "declares a clock bean",
                  type ->
                      type.getMethods().stream()
                          .anyMatch(method ->
                              method.isAnnotatedWith(Bean.class)
                                  && method.getRawReturnType().isEquivalentTo(Clock.class))))
          .as("the configuration class in config that declares the clock bean");

  private static final String READS_THE_CURRENT_TIME =
      "java\\.time\\..+\\.now\\(\\)"
          + "|java\\.time\\.Clock\\.(system|tick).*"
          + "|java\\.time\\.ZoneId\\.systemDefault\\(\\)"
          + "|java\\.lang\\.System\\.currentTimeMillis\\(\\)";

  /**
   * One slice per layer of each feature, such as {@code kumitegame.domain}, and one per shared
   * package. A layer's sub-packages share its slice. Coarser than the old layer packages: a
   * feature's web holds what controllers, dto and mappers were, and its domain what models, enums
   * and the exception types were, so a cycle inside one of those is no longer seen.
   */
  private static final SliceAssignment LAYERS =
      new SliceAssignment() {
        @Override
        public SliceIdentifier getIdentifierOf(JavaClass javaClass) {
          List<String> path = packagePath(javaClass);
          if (path.size() < 3) {
            return SliceIdentifier.ignore();
          }
          return FEATURES.contains(path.get(2)) && path.size() > 3
              ? SliceIdentifier.of(path.get(2) + "." + path.get(3))
              : SliceIdentifier.of(path.get(2));
        }

        @Override
        public String getDescription() {
          return "layers";
        }
      };

  /** One slice per top-level class in a service package, holding its nested classes. */
  private static final SliceAssignment SERVICE_CLASSES =
      new SliceAssignment() {
        @Override
        public SliceIdentifier getIdentifierOf(JavaClass javaClass) {
          return resideInAPackage(SERVICE).test(javaClass)
              ? SliceIdentifier.of(topLevel(javaClass).getName())
              : SliceIdentifier.ignore();
        }

        @Override
        public String getDescription() {
          return "service classes";
        }
      };

  @Test
  void business_neverSeesWebTypes() {
    noClasses()
        .that()
        .resideInAnyPackage(DOMAIN_AND_BUSINESS)
        .should()
        .dependOnClassesThat()
        .resideInAnyPackage("org.springframework.web..", "org.springframework.http..")
        .check(CLASSES);
  }

  /**
   * Each layer of each feature uses only what its {@code [may-call]} names. A feature's web calls
   * its own service and reads its own domain, the domain of each feature it may use, the shared
   * domain, the shared web and the settings. Its service uses its own data, rules and domain, the
   * service and domain of each feature it may use, the shared service, domain and data, and the
   * settings. Its rules read its own domain, its domain only the shared one, and its data its own
   * domain and the shared data.
   */
  @Test
  void featureLayers_useOnlyWhatTheirMayCallAllows() {
    assertThat(FEATURES).contains("kumitegame", "athlete", "referee", "account");
    CompositeArchRule.of(FEATURES.stream().map(ArchitectureTest::featureMatrix).toList())
        .check(CLASSES);
  }

  /**
   * Each shared package uses only what its {@code [may-call]} names. The shared web never uses a
   * feature's web, a service or a repository; the settings only domain types; the security only the
   * account feature, the settings, the role table and the UI's paths; the starter only the
   * settings.
   */
  @Test
  void sharedPackages_useOnlyWhatTheirMayCallAllows() {
    String[] featureDomains = layersOf(FEATURES, "domain");
    everyLayer()
        .whereLayer("web")
        .mayOnlyAccessLayers(with(featureDomains, "domain", "config", "filters"))
        .whereLayer("service")
        .mayOnlyAccessLayers("data", "domain")
        .whereLayer("domain")
        .mayNotAccessAnyLayer()
        .whereLayer("data")
        .mayNotAccessAnyLayer()
        .whereLayer("config")
        .mayOnlyAccessLayers(with(featureDomains, "domain"))
        .whereLayer("filters")
        .mayNotAccessAnyLayer()
        .whereLayer("security")
        .mayOnlyAccessLayers(
            layer("account", "service"), layer("account", "domain"), "config", "web")
        .whereLayer(STARTER)
        .mayOnlyAccessLayers("config")
        .check(CLASSES);
  }

  /** Every feature's domain and the shared one: see {@code [pattern]} in the referee README. */
  @Test
  void domain_usesNoSpringType() {
    noClasses()
        .that()
        .resideInAPackage(DOMAIN)
        .should()
        .dependOnClassesThat()
        .resideInAPackage("org.springframework..")
        .check(CLASSES);
  }

  /**
   * No cycle among the classes of the service packages, each top-level class a slice with the
   * classes it holds. The matrix and the layer cycle rule see one feature's service whole, so this
   * keeps services one way inside it too, such as {@code KumiteGameService} over its writer.
   */
  @Test
  void serviceClasses_areFreeOfCycles() {
    slices().assignedFrom(SERVICE_CLASSES).should().beFreeOfCycles().check(CLASSES);
  }

  /**
   * Every class in a {@code service} package is exactly one kind. A nested class is not classified,
   * and is a carrier only as a value nested in a sealed carrier it implements.
   */
  @Test
  void serviceClasses_areEachOneOfBeanPortOrCarrier() {
    assertThat(kindOf(BEAN))
        .contains(
            "KumiteGameService",
            "KumiteGameWriter",
            "GameReferences",
            "AthleteService",
            "RefereeService",
            "AccountService",
            "AccountRemoval");
    assertThat(kindOf(PORT)).contains("AthleteReferences", "RefereeReferences", "IdentityService");
    assertThat(kindOf(CARRIER))
        .contains(
            "GameRead", "Recording", "VersionedGameRead", "GameChangedException", "Versioned");
    classes()
        .that()
        .resideInAPackage(SERVICE)
        .and()
        .areTopLevelClasses()
        .should(beExactlyOneOf(List.of(BEAN, PORT, CARRIER)))
        .check(CLASSES);
  }

  /**
   * In a web package only a controller calls a service: every other class, a mapper among them,
   * uses a service package only for its carriers. See {@code [mappers]} in the web README.
   */
  @Test
  void nonControllerWebClasses_useOnlyServiceCarriers() {
    noClasses()
        .that()
        .resideInAPackage(WEB)
        .and()
        .areNotMetaAnnotatedWith(RestController.class)
        .should()
        .dependOnClassesThat(IN_A_SERVICE_BUT_NOT_A_CARRIER)
        .check(CLASSES);
  }

  /**
   * Only a controller, a bean or a record in a web package, or a class nested in one: the
   * controllers, the request and response records, and the beans that complete the description. Any
   * other class, such as today's mappers and validators, may not.
   */
  @Test
  void documentationTypes_stayInTheGateways() {
    noClasses()
        .that(not(DESCRIBES_THE_API))
        .should()
        .dependOnClassesThat()
        .resideInAnyPackage("io.swagger..", "org.springdoc..")
        .check(CLASSES);
  }

  /**
   * The security package, the controllers, and the shared web package, where the exception handler
   * turns a security failure into an answer. A controller is any class meta-annotated {@code
   * RestController}, as in the other rules. Not the request and response records or the mappers.
   */
  @Test
  void securityTypes_stayInTheGateways() {
    noClasses()
        .that()
        .resideOutsideOfPackages("..security..", ROOT + ".web")
        .and()
        .areNotMetaAnnotatedWith(RestController.class)
        .should()
        .dependOnClassesThat()
        .resideInAPackage("org.springframework.security..")
        .check(CLASSES);
  }

  @Test
  void localDateTime_isNeverUsed() {
    noClasses()
        .should()
        .dependOnClassesThat()
        .belongToAnyOf(LocalDateTime.class)
        .because("a local time depends on the zone of the instance that read it")
        .check(CLASSES);
  }

  /**
   * Spring refuses a cycle between beans when the context starts, which the integration tests do:
   * circular references are off by default, and {@code CircularReferencesTest} holds every profile
   * to that. {@code @Lazy} gets past that refusal, as it injects a proxy, so the cycle would start.
   * Keyed on the annotation, so a lazy bean is refused too. An annotation is a dependency, on a
   * class, a field, a method or a parameter alike.
   */
  @Test
  void lazyAnnotation_isNeverUsed() {
    noClasses()
        .should()
        .dependOnClassesThat()
        .belongToAnyOf(Lazy.class)
        .because("@Lazy lets a cycle between beans start that Spring would refuse")
        .check(CLASSES);
  }

  /**
   * The other way past Spring's refusal: a provider, a factory, the context or a {@code @Lookup}
   * method hands out the bean only when asked, after every constructor ran, so a cycle through it
   * starts. Every class but those in {@code config} is checked, the starter included. A subtype
   * counts, so {@code ObjectProvider} and every context are refused.
   *
   * <p>One exception, {@link #READS_WHEN_THE_APPLICATION_STARTED}, and only for {@code
   * getStartupDate}: the controller may reach nothing else on the context, by a call or a method
   * reference, so it never looks up a bean.
   */
  @Test
  void beanLookups_stayInConfig() {
    CompositeArchRule.of(
            classes()
                .that()
                .resideOutsideOfPackage(ROOT + ".config..")
                .should(
                    onlyHaveDependenciesWhere(
                        not(dependencyTarget(LOOKS_UP_A_BEAN_LATER))
                            .or(READS_WHEN_THE_APPLICATION_STARTED))))
        .and(
            noClasses()
                .that()
                .belongToAnyOf(KumiteGameController.class)
                .should()
                .accessTargetWhere(
                    JavaAccess.Predicates.target(owner(assignableTo(BeanFactory.class)))
                        .and(JavaAccess.Predicates.target(not(name("getStartupDate")))))
                .as("the game controller reaches only getStartupDate on the context"))
        .because("a bean looked up later lets a cycle between beans start that Spring would refuse")
        .check(CLASSES);
  }

  /**
   * The refusal turned off in code, on {@code SpringApplication}, its builder or the bean factory,
   * where no property test sees it. Keyed on the methods' names, on any owner, called or
   * referenced. The property set from code, as a default property, a builder property or a system
   * property, is a string this rule cannot read, so it is for review: see {@code [dependencies]} in
   * {@code src/main/java/com/management/kumitegame/service/README.md}.
   */
  @Test
  void circularReferences_areNeverAllowedInCode() {
    noClasses()
        .should()
        .accessTargetWhere(
            JavaAccess.Predicates.target(
                name("setAllowCircularReferences").or(name("allowCircularReferences"))))
        .because(
            "it turns off Spring's refusal of a cycle between beans, which these rules rest on")
        .check(CLASSES);
  }

  /**
   * Only the {@code @Configuration} class in {@code config} that declares the clock bean reads the
   * system clock: a renamed one needs no edit here, and nothing else may, another configuration
   * class included. {@code System.nanoTime} stays allowed: it measures a duration and never names a
   * time.
   */
  @Test
  void currentTime_comesOnlyFromTheClockBean() {
    noClasses()
        .that(not(CLOCK_CONFIGURATION))
        .should()
        .callMethodWhere(target(fullNameMatching(READS_THE_CURRENT_TIME)))
        .orShould()
        .callConstructor(Date.class)
        .because("one injected clock is what keeps game time the same on every instance")
        .check(CLASSES);
  }

  @Test
  void layers_areFreeOfCycles() {
    slices().assignedFrom(LAYERS).should().beFreeOfCycles().check(CLASSES);
  }

  @Test
  void noUtilityPackage() {
    noClasses().should().resideInAPackage("..util..").check(CLASSES);
  }

  /**
   * Every package as a layer: each layer of each feature, such as {@code kumitegame.web}, each
   * shared package, and the starter's. A class in none fails, so a new layer, feature or package is
   * checked as soon as it exists. A layer a feature lacks, such as its rules, stays empty. Only
   * this application's types count: the framework and the JDK are not layers.
   */
  private static LayeredArchitecture everyLayer() {
    LayeredArchitecture layers =
        layeredArchitecture()
            .consideringOnlyDependenciesInAnyPackage(ROOT + "..")
            .withOptionalLayers(true);
    for (String feature : FEATURES) {
      for (String layer : LAYER_NAMES) {
        layers =
            layers
                .layer(layer(feature, layer))
                .definedBy(ROOT + "." + feature + "." + layer + "..");
      }
    }
    for (String shared : SHARED) {
      layers = layers.layer(shared).definedBy(ROOT + "." + shared + "..");
    }
    return layers.layer(STARTER).definedBy(ROOT).ensureAllClassesAreContainedInArchitecture();
  }

  private static ArchRule featureMatrix(String feature) {
    Set<String> uses = MAY_USE.getOrDefault(feature, Set.of());
    return everyLayer()
        .whereLayer(layer(feature, "web"))
        .mayOnlyAccessLayers(
            with(
                layersOf(uses, "domain"),
                layer(feature, "service"),
                layer(feature, "domain"),
                "domain",
                "web",
                "config"))
        .whereLayer(layer(feature, "service"))
        .mayOnlyAccessLayers(
            with(
                with(layersOf(uses, "service"), layersOf(uses, "domain")),
                layer(feature, "data"),
                layer(feature, "rules"),
                layer(feature, "domain"),
                "service",
                "domain",
                "data",
                "config"))
        .whereLayer(layer(feature, "rules"))
        .mayOnlyAccessLayers(layer(feature, "domain"))
        .whereLayer(layer(feature, "domain"))
        .mayOnlyAccessLayers("domain")
        .whereLayer(layer(feature, "data"))
        .mayOnlyAccessLayers(layer(feature, "domain"), "data");
  }

  private static String layer(String feature, String layer) {
    return feature + "." + layer;
  }

  private static String[] layersOf(Set<String> features, String layer) {
    return features.stream().map(feature -> layer(feature, layer)).toArray(String[]::new);
  }

  private static String[] with(String[] first, String... more) {
    return Stream.concat(Arrays.stream(first), Arrays.stream(more)).toArray(String[]::new);
  }

  private static boolean isCarrier(JavaClass type) {
    if (type.isTopLevelClass()) {
      return holdsValues(type) || isSealedCarrier(type);
    }
    return type.getEnclosingClass()
        .filter(enclosing -> isNestedValueOf(type, enclosing) && isCarrier(enclosing))
        .isPresent();
  }

  /** A sealed interface whose every permitted type is a carrier, or a value nested in it. */
  private static boolean isSealedCarrier(JavaClass type) {
    Class<?> reflected = type.reflect();
    return type.isInterface()
        && reflected.isSealed()
        && Arrays.stream(reflected.getPermittedSubclasses())
            .map(CLASSES::get)
            .allMatch(permitted -> isNestedValueOf(permitted, type) || isCarrier(permitted));
  }

  /** A record, an enum or an exception nested directly in an interface it implements. */
  private static boolean isNestedValueOf(JavaClass type, JavaClass enclosing) {
    return enclosing.isInterface()
        && holdsValues(type)
        && type.getEnclosingClass().filter(enclosing::equals).isPresent()
        && type.isAssignableTo(enclosing.getName());
  }

  private static boolean holdsValues(JavaClass type) {
    return type.isRecord() || type.isEnum() || type.isAssignableTo(Throwable.class);
  }

  private static List<String> kindOf(DescribedPredicate<JavaClass> kind) {
    return CLASSES.stream()
        .filter(resideInAPackage(SERVICE).and(kind))
        .map(JavaClass::getSimpleName)
        .toList();
  }

  private static ArchCondition<JavaClass> beExactlyOneOf(
      List<DescribedPredicate<JavaClass>> kinds) {
    return new ArchCondition<>("be exactly one of a bean, a port or a carrier") {
      @Override
      public void check(JavaClass type, ConditionEvents events) {
        List<String> found =
            kinds.stream()
                .filter(kind -> kind.test(type))
                .map(DescribedPredicate::getDescription)
                .toList();
        events.add(
            new SimpleConditionEvent(
                type,
                found.size() == 1,
                type.getName()
                    + " is "
                    + (found.isEmpty() ? "none of them" : String.join(" and ", found))));
      }
    };
  }

  /** The class a nested class sits in, through every level, or the class itself. */
  private static JavaClass topLevel(JavaClass type) {
    JavaClass top = type;
    while (top.getEnclosingClass().isPresent()) {
      top = top.getEnclosingClass().get();
    }
    return top;
  }

  private static List<String> packagePath(JavaClass type) {
    return List.of(type.getPackageName().split("\\."));
  }
}
