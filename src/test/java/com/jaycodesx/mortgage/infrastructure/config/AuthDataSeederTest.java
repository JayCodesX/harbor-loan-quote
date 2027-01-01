package com.jaycodesx.mortgage.infrastructure.config;

import com.jaycodesx.mortgage.auth.model.AuthUser;
import com.jaycodesx.mortgage.auth.repository.AuthUserRepository;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AuthDataSeederTest {

    private static final BCryptPasswordEncoder ENCODER = new BCryptPasswordEncoder();
    private final AuthUserRepository repository = mock(AuthUserRepository.class);

    @Test
    void seedsAdminAndDemoUserWhenMissing() {
        seeder("admin-secret-1", "user-secret-2").run();

        ArgumentCaptor<AuthUser> saved = ArgumentCaptor.forClass(AuthUser.class);
        verify(repository, times(2)).save(saved.capture());
        assertThat(saved.getAllValues()).extracting(AuthUser::getEmail)
                .containsExactly("admin@jaycodesx.dev", "jay@jaycodesx.dev");
        assertThat(saved.getAllValues()).extracting(AuthUser::getRole).containsExactly("ADMIN", "USER");
        assertThat(ENCODER.matches("admin-secret-1", saved.getAllValues().get(0).getPasswordHash())).isTrue();
        assertThat(ENCODER.matches("user-secret-2", saved.getAllValues().get(1).getPasswordHash())).isTrue();
    }

    @Test
    void withNoPasswordConfiguredEachAccountGetsItsOwnRandomOne() {
        seeder("", "").run();

        ArgumentCaptor<AuthUser> saved = ArgumentCaptor.forClass(AuthUser.class);
        verify(repository, times(2)).save(saved.capture());
        String adminHash = saved.getAllValues().get(0).getPasswordHash();
        String userHash = saved.getAllValues().get(1).getPasswordHash();
        assertThat(ENCODER.matches(PublishedPasswordGuard.PUBLISHED_PASSWORD, adminHash)).isFalse();
        assertThat(ENCODER.matches(PublishedPasswordGuard.PUBLISHED_PASSWORD, userHash)).isFalse();
        assertThat(ENCODER.matches("", adminHash)).isFalse();
        assertThat(AuthDataSeeder.generatePassword()).hasSizeGreaterThanOrEqualTo(24)
                .isNotEqualTo(AuthDataSeeder.generatePassword());
    }

    @Test
    void leavesExistingAccountsAloneWhenNoPasswordIsConfigured() {
        when(repository.findByEmail("admin@jaycodesx.dev")).thenReturn(Optional.of(account("admin@jaycodesx.dev", "kept-1")));
        when(repository.findByEmail("jay@jaycodesx.dev")).thenReturn(Optional.of(account("jay@jaycodesx.dev", "kept-2")));

        seeder("", "").run();

        verify(repository, never()).save(any(AuthUser.class));
    }

    @Test
    void anExistingAccountIsBroughtInLineWithTheConfiguredPassword() {
        AuthUser admin = account("admin@jaycodesx.dev", "old-password");
        AuthUser user = account("jay@jaycodesx.dev", "user-secret-2");
        when(repository.findByEmail("admin@jaycodesx.dev")).thenReturn(Optional.of(admin));
        when(repository.findByEmail("jay@jaycodesx.dev")).thenReturn(Optional.of(user));

        seeder("admin-secret-1", "user-secret-2").run();

        assertThat(ENCODER.matches("admin-secret-1", admin.getPasswordHash())).isTrue();
        verify(repository).save(admin);
        // Already matches: not rewritten.
        verify(repository, never()).save(user);
    }

    private AuthDataSeeder seeder(String adminPassword, String userPassword) {
        return new AuthDataSeeder(repository, "admin@jaycodesx.dev", adminPassword, "jay@jaycodesx.dev", userPassword);
    }

    private static AuthUser account(String email, String password) {
        AuthUser user = new AuthUser();
        user.setEmail(email);
        user.setPasswordHash(ENCODER.encode(password));
        user.setRole("USER");
        return user;
    }
}
