package com.jaycodesx.mortgage.infrastructure.config;

import com.jaycodesx.mortgage.auth.model.AuthUser;
import com.jaycodesx.mortgage.auth.repository.AuthUserRepository;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

/**
 * The seeded admin and user accounts. They exist for local development only, so they are
 * created only when seeding is switched on, and never with a password that is written in the
 * repository.
 */
class SeedAccountsTest {

    /** The password every seeded account used to get. It is in the public history of this repo. */
    private static final String PUBLISHED_PASSWORD = "StrongPass123!";

    /** Every seeder of demo data is opt-in, not only the accounts. */
    @Test
    void noDemoDataSeederRunsUnlessSeedingIsSwitchedOn() throws Exception {
        for (Class<?> seeder : List.of(AuthDataSeeder.class,
                com.jaycodesx.mortgage.directory.seeder.DirectoryAgentLenderSeeder.class)) {
            org.springframework.boot.autoconfigure.condition.ConditionalOnProperty condition =
                    seeder.getAnnotation(org.springframework.boot.autoconfigure.condition.ConditionalOnProperty.class);
            assertThat(condition.matchIfMissing()).as("%s must be off when the property is missing", seeder.getSimpleName()).isFalse();
        }
        for (String method : List.of("seedData", "seedBorrowers")) {
            java.lang.reflect.Method bean = java.util.Arrays.stream(DataSeeder.class.getDeclaredMethods())
                    .filter(candidate -> candidate.getName().equals(method)).findFirst().orElseThrow();
            assertThat(bean.getAnnotation(org.springframework.boot.autoconfigure.condition.ConditionalOnProperty.class).matchIfMissing())
                    .as("DataSeeder.%s must be off when the property is missing", method).isFalse();
        }
    }

    private final AuthUserRepository repository = mock(AuthUserRepository.class);
    private final ApplicationContextRunner context = new ApplicationContextRunner()
            .withBean(AuthUserRepository.class, () -> repository)
            .withUserConfiguration(AuthDataSeeder.class);

    @Test
    void noAccountsAreSeededUnlessSeedingIsSwitchedOn() {
        context.run(started -> assertThat(started).doesNotHaveBean(AuthDataSeeder.class));
        context.withPropertyValues("app.seed.enabled=false")
                .run(started -> assertThat(started).doesNotHaveBean(AuthDataSeeder.class));
    }

    @Test
    void seedingCanBeSwitchedOnExplicitly() {
        context.withPropertyValues("app.seed.enabled=true")
                .run(started -> assertThat(started).hasSingleBean(AuthDataSeeder.class));
    }

    @Test
    void seededAccountsNeverGetThePublishedPassword() {
        context.withPropertyValues("app.seed.enabled=true").run(started -> {
            started.getBean(AuthDataSeeder.class).run();

            List<AuthUser> saved = savedUsers();
            assertThat(saved).extracting(AuthUser::getRole).containsExactlyInAnyOrder("ADMIN", "USER");
            BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();
            assertThat(saved).allSatisfy(user ->
                    assertThat(encoder.matches(PUBLISHED_PASSWORD, user.getPasswordHash()))
                            .as("%s must not sign in with the published password", user.getEmail())
                            .isFalse());
        });
    }

    @Test
    void seededAccountsTakeTheirPasswordsFromConfiguration() {
        context.withPropertyValues(
                "app.seed.enabled=true",
                "app.seed.admin-password=local-admin-secret-1",
                "app.seed.user-password=local-user-secret-2"
        ).run(started -> {
            started.getBean(AuthDataSeeder.class).run();

            BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();
            AuthUser admin = savedUsers().stream().filter(user -> "ADMIN".equals(user.getRole())).findFirst().orElseThrow();
            AuthUser user = savedUsers().stream().filter(saved -> "USER".equals(saved.getRole())).findFirst().orElseThrow();
            assertThat(encoder.matches("local-admin-secret-1", admin.getPasswordHash())).isTrue();
            assertThat(encoder.matches("local-user-secret-2", user.getPasswordHash())).isTrue();
        });
    }

    private List<AuthUser> savedUsers() {
        ArgumentCaptor<AuthUser> saved = ArgumentCaptor.forClass(AuthUser.class);
        verify(repository, atLeastOnce()).save(saved.capture());
        return saved.getAllValues();
    }
}
