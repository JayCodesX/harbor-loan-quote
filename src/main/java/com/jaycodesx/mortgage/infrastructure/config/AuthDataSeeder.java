package com.jaycodesx.mortgage.infrastructure.config;

import com.jaycodesx.mortgage.auth.model.AuthUser;
import com.jaycodesx.mortgage.auth.repository.AuthUserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.annotation.Order;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Component;

import java.security.SecureRandom;
import java.util.Base64;

/**
 * Creates one admin and one ordinary user for local development.
 *
 * <p>Two rules keep these accounts from becoming a way in:
 * <ul>
 *   <li>They are created only when {@code app.seed.enabled=true} is set. With the property
 *       missing, nothing is seeded, so a deployment that forgets to say anything gets no
 *       well-known accounts.</li>
 *   <li>There is no built-in password. Each account takes its password from configuration
 *       ({@code app.seed.admin-password}, {@code app.seed.user-password}). If none is given, a
 *       random one is generated and written to the log once, when the account is created.</li>
 * </ul>
 *
 * <p>When a password is configured and the account already exists, the account is brought in
 * line with the configured password, so changing the setting and restarting is enough.
 */
@Component
@Order(2)
@ConditionalOnProperty(name = "app.seed.enabled", havingValue = "true")
public class AuthDataSeeder implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(AuthDataSeeder.class);
    private static final BCryptPasswordEncoder PASSWORD_ENCODER = new BCryptPasswordEncoder();
    private static final SecureRandom RANDOM = new SecureRandom();

    private final AuthUserRepository authUserRepository;
    private final String adminEmail;
    private final String adminPassword;
    private final String userEmail;
    private final String userPassword;

    public AuthDataSeeder(
            AuthUserRepository authUserRepository,
            @Value("${app.seed.admin-email:admin@jaycodesx.dev}") String adminEmail,
            @Value("${app.seed.admin-password:}") String adminPassword,
            @Value("${app.seed.user-email:jay@jaycodesx.dev}") String userEmail,
            @Value("${app.seed.user-password:}") String userPassword
    ) {
        this.authUserRepository = authUserRepository;
        this.adminEmail = adminEmail;
        this.adminPassword = adminPassword;
        this.userEmail = userEmail;
        this.userPassword = userPassword;
    }

    @Override
    public void run(String... args) {
        seedUser(adminEmail, "ADMIN", adminPassword, "APP_SEED_ADMIN_PASSWORD");
        seedUser(userEmail, "USER", userPassword, "APP_SEED_USER_PASSWORD");
    }

    private void seedUser(String email, String role, String configuredPassword, String setting) {
        boolean configured = configuredPassword != null && !configuredPassword.isBlank();
        AuthUser existing = authUserRepository.findByEmail(email).orElse(null);
        if (existing != null) {
            if (configured && !PASSWORD_ENCODER.matches(configuredPassword, existing.getPasswordHash())) {
                existing.setPasswordHash(PASSWORD_ENCODER.encode(configuredPassword));
                authUserRepository.save(existing);
                log.info("Seeded account {} now uses the password from {}.", email, setting);
            }
            return;
        }

        String password = configured ? configuredPassword : generatePassword();
        AuthUser user = new AuthUser();
        user.setEmail(email);
        user.setPasswordHash(PASSWORD_ENCODER.encode(password));
        user.setRole(role);
        authUserRepository.save(user);
        if (configured) {
            log.info("Seeded local {} account {} with the password from {}.", role, email, setting);
        } else {
            // Shown once, here, and stored only as a hash. Set the property to choose your own.
            log.warn("Seeded local {} account {} with a generated password: {}  "
                    + "It is not shown again. Set {} to choose one.", role, email, password, setting);
        }
    }

    static String generatePassword() {
        byte[] bytes = new byte[18];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
