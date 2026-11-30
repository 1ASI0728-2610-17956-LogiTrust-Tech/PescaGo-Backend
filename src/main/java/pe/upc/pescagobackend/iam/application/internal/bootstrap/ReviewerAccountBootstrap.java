package pe.upc.pescagobackend.iam.application.internal.bootstrap;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import pe.upc.pescagobackend.iam.domain.model.aggregates.User;
import pe.upc.pescagobackend.iam.infrastructure.persistence.jpa.repositories.UserRepository;

/**
 * Ensures the HU-08 reviewer account exists, from REVIEWER_EMAIL / REVIEWER_PASSWORD.
 * <ul>
 *   <li>Variables not set → does nothing (local dev and tests keep working).</li>
 *   <li>User does not exist → creates it with role "reviewer" and a BCrypt password.</li>
 *   <li>User exists as reviewer → re-encodes the password only if it changed (allows rotation).</li>
 *   <li>Email belongs to another role → leaves it untouched and logs a warning.</li>
 * </ul>
 * Never logs the password.
 */
@Component
public class ReviewerAccountBootstrap implements ApplicationRunner {

    static final String REVIEWER_ROLE = "reviewer";
    static final int MIN_PASSWORD_LENGTH = 8;

    private static final Logger log = LoggerFactory.getLogger(ReviewerAccountBootstrap.class);

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final String email;
    private final String password;
    private final String username;

    public ReviewerAccountBootstrap(
            UserRepository userRepository,
            PasswordEncoder passwordEncoder,
            @Value("${pescago.reviewer.email:}") String email,
            @Value("${pescago.reviewer.password:}") String password,
            @Value("${pescago.reviewer.username:Revisor PescaGo}") String username
    ) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.email = email == null ? "" : email.trim();
        this.password = password == null ? "" : password;
        this.username = username == null || username.isBlank() ? "Revisor PescaGo" : username.trim();
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (email.isEmpty() || password.isEmpty()) {
            log.info("Reviewer bootstrap skipped: REVIEWER_EMAIL / REVIEWER_PASSWORD not set.");
            return;
        }
        if (password.length() < MIN_PASSWORD_LENGTH) {
            log.warn("Reviewer bootstrap skipped: REVIEWER_PASSWORD must have at least {} characters.", MIN_PASSWORD_LENGTH);
            return;
        }

        userRepository.findByEmail(email).ifPresentOrElse(this::reconcileExisting, this::createReviewer);
    }

    private void createReviewer() {
        var user = new User();
        user.setUsername(username);
        user.setEmail(email);
        user.setPassword(passwordEncoder.encode(password));
        user.setRole(REVIEWER_ROLE);
        userRepository.save(user);
        log.info("Reviewer account created.");
    }

    private void reconcileExisting(User user) {
        if (!REVIEWER_ROLE.equalsIgnoreCase(user.getRole())) {
            log.warn("Reviewer bootstrap skipped: the configured email already belongs to a user with another role.");
            return;
        }
        if (!passwordEncoder.matches(password, user.getPassword())) {
            user.setPassword(passwordEncoder.encode(password));
            userRepository.save(user);
            log.info("Reviewer account password updated.");
        }
    }
}
