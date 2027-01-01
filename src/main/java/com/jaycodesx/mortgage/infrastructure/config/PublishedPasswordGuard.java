package com.jaycodesx.mortgage.infrastructure.config;

import com.jaycodesx.mortgage.auth.model.AuthUser;
import com.jaycodesx.mortgage.auth.repository.AuthUserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.CommandLineRunner;
import org.springframework.core.annotation.Order;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Retires a password that was published.
 *
 * <p>Earlier versions of this service created two accounts at startup with one fixed password,
 * and that password is in the public history of the repository. Stopping the practice is not
 * enough: a database seeded by an older version still holds those accounts, and anyone who has
 * read the repository can sign in to them.
 *
 * <p>So this runs on every start, whether or not seeding is enabled. If either of the two
 * formerly seeded accounts still has the published password, the password is replaced with a
 * random one that nobody knows, and the account stays locked until a new password is set for it
 * (for a local stack, through {@code APP_SEED_ADMIN_PASSWORD} or {@code APP_SEED_USER_PASSWORD}).
 *
 * <p>The value below is not a secret. It is kept only so it can be recognised and refused.
 */
@Component
@Order(1)
public class PublishedPasswordGuard implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(PublishedPasswordGuard.class);
    private static final BCryptPasswordEncoder PASSWORD_ENCODER = new BCryptPasswordEncoder();

    static final String PUBLISHED_PASSWORD = "StrongPass123!";
    static final List<String> FORMERLY_SEEDED_ACCOUNTS = List.of("admin@jaycodesx.dev", "jay@jaycodesx.dev");

    private final AuthUserRepository authUserRepository;

    public PublishedPasswordGuard(AuthUserRepository authUserRepository) {
        this.authUserRepository = authUserRepository;
    }

    @Override
    public void run(String... args) {
        for (String email : FORMERLY_SEEDED_ACCOUNTS) {
            authUserRepository.findByEmail(email)
                    .filter(user -> PASSWORD_ENCODER.matches(PUBLISHED_PASSWORD, user.getPasswordHash()))
                    .ifPresent(this::lock);
        }
    }

    private void lock(AuthUser user) {
        user.setPasswordHash(PASSWORD_ENCODER.encode(AuthDataSeeder.generatePassword()));
        authUserRepository.save(user);
        log.warn("Account {} still had the password that was published in this repository. "
                + "That password no longer works. Set a new one before using the account.", user.getEmail());
    }
}
