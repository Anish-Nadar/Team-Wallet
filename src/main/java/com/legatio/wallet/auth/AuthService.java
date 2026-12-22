package com.legatio.wallet.auth;

import com.legatio.wallet.business.Business;
import com.legatio.wallet.business.BusinessRepository;
import com.legatio.wallet.common.error.ApiException;
import com.legatio.wallet.common.error.ErrorCode;
import com.legatio.wallet.security.JwtService;
import com.legatio.wallet.user.User;
import com.legatio.wallet.user.UserRepository;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.util.Locale;
import java.util.UUID;

@Service
public class AuthService {

    private static final int BCRYPT_MAX_BYTES = 72;
    private static final String POSTGRES_UNIQUE_VIOLATION_SQL_STATE = "23505";

    private final BusinessRepository businessRepository;
    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final Clock clock;
    private final String dummyPasswordHash;

    public AuthService(
            BusinessRepository businessRepository,
            UserRepository userRepository,
            PasswordEncoder passwordEncoder,
            JwtService jwtService,
            Clock clock
    ) {
        this.businessRepository = businessRepository;
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.clock = clock;
        this.dummyPasswordHash = passwordEncoder.encode(UUID.randomUUID().toString());
    }

    @Transactional
    public SignupResponse signup(SignupRequest request) {
        String businessName = request.businessName().trim();
        String email = normalizeEmail(request.email());

        if (request.password().getBytes(StandardCharsets.UTF_8).length > BCRYPT_MAX_BYTES) {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST,
                    ErrorCode.VALIDATION,
                    "password: must be at most 72 UTF-8 bytes"
            );
        }

        if (userRepository.existsByEmail(email)) {
            throw emailTaken();
        }

        Instant now = clock.instant();
        Business business = new Business(Business.newId(), businessName, now);
        User user = new User(
                User.newId(),
                business,
                email,
                passwordEncoder.encode(request.password()),
                now
        );

        businessRepository.save(business);
        try {
            userRepository.saveAndFlush(user);
        } catch (DataIntegrityViolationException ex) {
            if (isEmailUniqueViolation(ex)) {
                throw emailTaken();
            }
            throw ex;
        }

        String token = jwtService.generateToken(user.getId(), business.getId(), user.getEmail());
        return new SignupResponse(token, business.getId(), user.getId());
    }

    @Transactional(readOnly = true)
    public LoginResponse login(LoginRequest request) {
        String rawEmail = request.email();
        String rawPassword = request.password();

        if (rawEmail == null || rawEmail.isBlank() || rawPassword == null || rawPassword.isBlank()) {
            passwordEncoder.matches("", dummyPasswordHash);
            throw invalidCredentials();
        }

        String email = normalizeEmail(rawEmail);
        User user = userRepository.findByEmail(email).orElse(null);

        if (user == null) {
            passwordEncoder.matches(rawPassword, dummyPasswordHash);
            throw invalidCredentials();
        }

        if (!passwordEncoder.matches(rawPassword, user.getPasswordHash())) {
            throw invalidCredentials();
        }

        String token = jwtService.generateToken(user.getId(), user.getBusinessId(), user.getEmail());
        return new LoginResponse(token);
    }

    private String normalizeEmail(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }

    private ApiException emailTaken() {
        return new ApiException(
                HttpStatus.CONFLICT,
                ErrorCode.EMAIL_TAKEN,
                "An account with this email already exists"
        );
    }

    private ApiException invalidCredentials() {
        return new ApiException(
                HttpStatus.UNAUTHORIZED,
                ErrorCode.INVALID_CREDENTIALS,
                "Invalid email or password"
        );
    }

    private boolean isEmailUniqueViolation(DataIntegrityViolationException ex) {
        Throwable current = ex;
        while (current != null) {
            if (current instanceof ConstraintViolationException cve) {
                String name = cve.getConstraintName();
                if (name != null && name.toLowerCase(Locale.ROOT).contains("uk_users_email")) {
                    return true;
                }
            }
            if (current instanceof SQLException sqlEx
                    && POSTGRES_UNIQUE_VIOLATION_SQL_STATE.equals(sqlEx.getSQLState())
                    && sqlEx.getMessage() != null
                    && sqlEx.getMessage().toLowerCase(Locale.ROOT).contains("uk_users_email")) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }
}
