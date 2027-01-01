package com.jaycodesx.mortgage.infrastructure.config;

import com.jaycodesx.mortgage.auth.model.AuthUser;
import com.jaycodesx.mortgage.auth.repository.AuthUserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * A database seeded by an older version still holds accounts with the password that was
 * published in this repository. Starting the service must close that door.
 */
class PublishedPasswordGuardTest {

    private static final BCryptPasswordEncoder ENCODER = new BCryptPasswordEncoder();
    private final AuthUserRepository repository = mock(AuthUserRepository.class);

    @Test
    void anAccountStillOnThePublishedPasswordIsLocked() {
        AuthUser admin = account("admin@jaycodesx.dev", PublishedPasswordGuard.PUBLISHED_PASSWORD);
        when(repository.findByEmail("admin@jaycodesx.dev")).thenReturn(Optional.of(admin));
        when(repository.findByEmail("jay@jaycodesx.dev")).thenReturn(Optional.empty());

        new PublishedPasswordGuard(repository).run();

        assertThat(ENCODER.matches(PublishedPasswordGuard.PUBLISHED_PASSWORD, admin.getPasswordHash())).isFalse();
        verify(repository).save(admin);
    }

    @Test
    void anAccountWithItsOwnPasswordIsLeftAlone() {
        AuthUser admin = account("admin@jaycodesx.dev", "a-password-someone-chose");
        String hashBefore = admin.getPasswordHash();
        when(repository.findByEmail("admin@jaycodesx.dev")).thenReturn(Optional.of(admin));
        when(repository.findByEmail("jay@jaycodesx.dev")).thenReturn(Optional.empty());

        new PublishedPasswordGuard(repository).run();

        assertThat(admin.getPasswordHash()).isEqualTo(hashBefore);
        verify(repository, never()).save(any(AuthUser.class));
    }

    @Test
    void theGuardRunsWhetherOrNotSeedingIsEnabled() {
        new ApplicationContextRunner()
                .withBean(AuthUserRepository.class, () -> repository)
                .withUserConfiguration(PublishedPasswordGuard.class, AuthDataSeeder.class)
                .run(started -> {
                    assertThat(started).hasSingleBean(PublishedPasswordGuard.class);
                    assertThat(started).doesNotHaveBean(AuthDataSeeder.class);
                });
    }

    private static AuthUser account(String email, String password) {
        AuthUser user = new AuthUser();
        user.setEmail(email);
        user.setPasswordHash(ENCODER.encode(password));
        user.setRole("ADMIN");
        return user;
    }
}
