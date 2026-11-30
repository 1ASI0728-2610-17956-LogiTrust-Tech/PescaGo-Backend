package pe.upc.pescagobackend.iam;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import pe.upc.pescagobackend.iam.application.internal.bootstrap.ReviewerAccountBootstrap;
import pe.upc.pescagobackend.iam.domain.model.aggregates.User;
import pe.upc.pescagobackend.iam.infrastructure.persistence.jpa.repositories.UserRepository;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ReviewerAccountBootstrapTest {

    private static final String EMAIL = "revisor@pescago.test";
    private static final String PASSWORD = "Revisor-2026!";

    @Mock
    private UserRepository userRepository;

    private final PasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    @Test
    void doesNothingWhenVariablesAreMissing() {
        bootstrap("", "").run(new DefaultApplicationArguments());

        verifyNoInteractions(userRepository);
    }

    @Test
    void skipsShortPasswords() {
        bootstrap(EMAIL, "short").run(new DefaultApplicationArguments());

        verifyNoInteractions(userRepository);
    }

    @Test
    void createsReviewerWithHashedPassword() {
        when(userRepository.findByEmail(EMAIL)).thenReturn(Optional.empty());

        bootstrap(EMAIL, PASSWORD).run(new DefaultApplicationArguments());

        var captor = ArgumentCaptor.forClass(User.class);
        verify(userRepository).save(captor.capture());
        var saved = captor.getValue();
        assertThat(saved.getEmail()).isEqualTo(EMAIL);
        assertThat(saved.getRole()).isEqualTo("reviewer");
        assertThat(saved.getPassword()).isNotEqualTo(PASSWORD);
        assertThat(passwordEncoder.matches(PASSWORD, saved.getPassword())).isTrue();
    }

    @Test
    void neverTakesOverAnAccountWithAnotherRole() {
        var carrier = user("carrier", passwordEncoder.encode("other-password"));
        when(userRepository.findByEmail(EMAIL)).thenReturn(Optional.of(carrier));

        bootstrap(EMAIL, PASSWORD).run(new DefaultApplicationArguments());

        verify(userRepository, never()).save(any());
        assertThat(carrier.getRole()).isEqualTo("carrier");
    }

    @Test
    void rotatesPasswordOfExistingReviewer() {
        var reviewer = user("reviewer", passwordEncoder.encode("old-password-123"));
        when(userRepository.findByEmail(EMAIL)).thenReturn(Optional.of(reviewer));

        bootstrap(EMAIL, PASSWORD).run(new DefaultApplicationArguments());

        verify(userRepository).save(reviewer);
        assertThat(passwordEncoder.matches(PASSWORD, reviewer.getPassword())).isTrue();
    }

    @Test
    void leavesExistingReviewerUntouchedWhenPasswordIsTheSame() {
        var reviewer = user("reviewer", passwordEncoder.encode(PASSWORD));
        when(userRepository.findByEmail(EMAIL)).thenReturn(Optional.of(reviewer));

        bootstrap(EMAIL, PASSWORD).run(new DefaultApplicationArguments());

        verify(userRepository, never()).save(any());
    }

    private ReviewerAccountBootstrap bootstrap(String email, String password) {
        return new ReviewerAccountBootstrap(userRepository, passwordEncoder, email, password, "Revisor PescaGo");
    }

    private static User user(String role, String encodedPassword) {
        var user = new User();
        user.setEmail(EMAIL);
        user.setUsername("existing");
        user.setRole(role);
        user.setPassword(encodedPassword);
        return user;
    }
}
