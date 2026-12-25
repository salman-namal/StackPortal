package com.stackportal.service.auth;

import com.stackportal.common.response.ApiResponse;
import com.stackportal.common.exception.ApiException;
import com.stackportal.dto.request.auth.*;
import com.stackportal.dto.response.auth.AuthResponse;
import com.stackportal.dto.response.auth.AuthenticatedUserResponse;
import com.stackportal.dto.response.auth.LoginResponse;
import com.stackportal.entity.tenant.*;
import com.stackportal.repository.tenant.*;
import com.stackportal.security.jwt.JwtService;
import com.stackportal.tenant.context.TenantContext;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class AuthService {

    private final UserRepository userRepository;
    private final RoleRepository roleRepository;
    private final EmailVerificationTokenRepository emailVerificationTokenRepository;
    private final PasswordResetTokenRepository passwordResetTokenRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final AuthenticationManager authenticationManager;
    private final EmailService emailService;
    private final GoogleOAuth2Service googleOAuth2Service;

    @Value("${app.frontend-url}")
    private String frontendUrl;

    @Transactional(transactionManager = "tenantTransactionManager")
    public ApiResponse<Void> register(RegisterRequest request, String appBaseUrl) {
        requireTenantId();
        if (userRepository.existsByUsername(request.getUsername())) {
            throw new ApiException("Username is already taken.", HttpStatus.BAD_REQUEST);
        }

        if (userRepository.existsByEmail(request.getEmail())) {
            throw new ApiException("Email is already registered.", HttpStatus.BAD_REQUEST);
        }

        Role userRole = roleRepository.findByRoleName(RoleName.USER)
                .orElseThrow(() -> new ApiException("Default USER role not configured", HttpStatus.INTERNAL_SERVER_ERROR));

        User user = User.builder()
                .name(request.getName())
                .username(request.getUsername())
                .email(request.getEmail())
                .password(passwordEncoder.encode(request.getPassword()))
                .provider(AuthProvider.LOCAL)
                .active(false)
                .emailVerified(false)
                .roles(new HashSet<>(Collections.singletonList(userRole)))
                .build();
        userRepository.save(user);

        String otpCode = generateOtp();
        EmailVerificationToken token = EmailVerificationToken.builder()
                .token(otpCode)
                .user(user)
                .expiresAt(Instant.now().plus(15, ChronoUnit.MINUTES))
                .used(false)
                .build();
        emailVerificationTokenRepository.save(token);

        emailService.sendEmailVerification(request.getEmail(), otpCode);

        return ApiResponse.ok("Registration successful. Please check your email for the verification code.", null);
    }

    public ApiResponse<LoginResponse> login(LoginRequest request) {
            Long tenantId = requireTenantId();
            org.slf4j.LoggerFactory.getLogger(AuthService.class)
                    .debug("AuthService.login: tenantId={}, email={}", tenantId, request.getEmail());

            User user = userRepository.findByEmailOrUsername(request.getEmail(), request.getEmail())
                    .orElseThrow(() -> new ApiException("Invalid credentials", HttpStatus.UNAUTHORIZED));

            if (!user.isActive()) {
                throw new ApiException("Your account has been deactivated. Please contact your administrator.", HttpStatus.FORBIDDEN);
            }

            authenticationManager.authenticate(
                    new UsernamePasswordAuthenticationToken(request.getEmail(), request.getPassword())
            );

            if (!user.isEnabled()) {
                throw new ApiException("Account is not active or email not verified", HttpStatus.FORBIDDEN);
            }

            return buildLoginResponse(user);
        }

    public ApiResponse<AuthResponse> refreshToken(String refreshToken) {
        RefreshToken token = refreshTokenRepository.findByToken(refreshToken)
                .orElseThrow(() -> new ApiException("Invalid refresh token", HttpStatus.UNAUTHORIZED));

        if (token.isRevoked() || token.getExpiresAt().isBefore(Instant.now())) {
            throw new ApiException("Refresh token expired or revoked", HttpStatus.UNAUTHORIZED);
        }

        User user = token.getUser();
        ensureUserIsActive(user);
        return buildAuthResponse(user);
    }

    @Transactional(transactionManager = "tenantTransactionManager")
    public ApiResponse<Void> logout(String refreshToken) {
        refreshTokenRepository.findByToken(refreshToken).ifPresent(token -> {
            token.setRevoked(true);
            refreshTokenRepository.save(token);
        });
        return ApiResponse.ok("Logged out successfully", null);
    }

    @Transactional(transactionManager = "tenantTransactionManager")
    public ApiResponse<Void> verifyEmail(String tokenValue) {
        EmailVerificationToken token = emailVerificationTokenRepository.findByToken(tokenValue)
                .orElseThrow(() -> new ApiException("Invalid verification code", HttpStatus.BAD_REQUEST));

        if (token.isUsed() || token.getExpiresAt().isBefore(Instant.now())) {
            throw new ApiException("Verification code expired or already used", HttpStatus.BAD_REQUEST);
        }

        User user = token.getUser();
        user.setEmailVerified(true);
        user.setActive(true);
        userRepository.save(user);

        emailVerificationTokenRepository.delete(token);

        return ApiResponse.ok("Email verified successfully", null);
    }

    @Transactional(transactionManager = "tenantTransactionManager")
    public ApiResponse<Void> resendVerification(ResendVerificationRequest request) {
        User user = userRepository.findByEmail(request.getEmail())
                .orElseThrow(() -> new ApiException("User not found", HttpStatus.NOT_FOUND));

        if (user.isEmailVerified()) {
            throw new ApiException("Email is already verified", HttpStatus.BAD_REQUEST);
        }

        emailVerificationTokenRepository.deleteByUser(user);

        String otpCode = generateOtp();
        EmailVerificationToken token = EmailVerificationToken.builder()
                .token(otpCode)
                .user(user)
                .expiresAt(Instant.now().plus(15, ChronoUnit.MINUTES))
                .used(false)
                .build();
        emailVerificationTokenRepository.save(token);

        emailService.sendEmailVerification(user.getEmail(), otpCode);

        return ApiResponse.ok("A new verification code has been sent to your email.", null);
    }

    @Transactional(transactionManager = "tenantTransactionManager")
    public ApiResponse<Void> forgotPassword(ForgotPasswordRequest request) {
        User user = userRepository.findByEmail(request.getEmail())
                .orElseThrow(() -> new ApiException("User not found", HttpStatus.NOT_FOUND));

        passwordResetTokenRepository.deleteByUser(user);

        String tokenValue = UUID.randomUUID().toString();
        PasswordResetToken token = PasswordResetToken.builder()
                .token(tokenValue)
                .user(user)
                .expiresAt(Instant.now().plus(15, ChronoUnit.MINUTES))
                .used(false)
                .build();
        passwordResetTokenRepository.save(token);

        String resetLink = frontendUrl.replaceAll("/+$", "") + "/auth/reset-password?token=" + tokenValue;
        emailService.sendPasswordReset(user.getEmail(), resetLink);

        return ApiResponse.ok("A password reset link has been sent to your email.", null);
    }

    @Transactional(transactionManager = "tenantTransactionManager")
    public ApiResponse<Void> resetPassword(ResetPasswordRequest request) {
        PasswordResetToken token = passwordResetTokenRepository.findByToken(request.getToken())
                .orElseThrow(() -> new ApiException("Invalid password reset token", HttpStatus.BAD_REQUEST));

        if (token.isUsed()) {
            throw new ApiException("Password reset token has already been used", HttpStatus.BAD_REQUEST);
        }

        if (token.getExpiresAt().isBefore(Instant.now())) {
            passwordResetTokenRepository.delete(token);
            throw new ApiException("Password reset token has expired", HttpStatus.BAD_REQUEST);
        }

        if (!request.getNewPassword().equals(request.getConfirmPassword())) {
            throw new ApiException("Passwords do not match", HttpStatus.BAD_REQUEST);
        }

        User user = token.getUser();
        user.setPassword(passwordEncoder.encode(request.getNewPassword()));
        user.setCredentialVersion(user.getCredentialVersion() + 1);
        refreshTokenRepository.deleteByUser(user);
        userRepository.save(user);

        passwordResetTokenRepository.delete(token);

        return ApiResponse.ok("Password reset successfully", null);
    }

    @Transactional(transactionManager = "tenantTransactionManager")
    public ApiResponse<LoginResponse> loginWithGoogle(GoogleLoginRequest request) {
        requireTenantId();
        GoogleUserInfo googleUser = googleOAuth2Service.verifyIdToken(request.getIdToken());
        if (googleUser == null || googleUser.getEmail() == null) {
            throw new ApiException("Invalid Google token", HttpStatus.UNAUTHORIZED);
        }

        User user = userRepository.findByEmail(googleUser.getEmail())
                .orElseGet(() -> createUserFromGoogle(googleUser));

        ensureUserIsActive(user);

        return buildLoginResponse(user);
    }

    private User createUserFromGoogle(GoogleUserInfo googleUser) {
        Role userRole = roleRepository.findByRoleName(RoleName.USER)
                .orElseThrow(() -> new ApiException("Default USER role not configured", HttpStatus.INTERNAL_SERVER_ERROR));

        User user = User.builder()
                .name(googleUser.getName() == null || googleUser.getName().isBlank() ? googleUser.getEmail() : googleUser.getName())
                .email(googleUser.getEmail())
                .username(generateGoogleUsername(googleUser.getEmail()))
                .provider(AuthProvider.GOOGLE)
                .providerId(googleUser.getSubject())
                .password(null)
                .active(true)
                .emailVerified(true)
                .roles(new HashSet<>(Collections.singletonList(userRole)))
                .build();

        return userRepository.save(user);
    }

    private ApiResponse<AuthResponse> buildAuthResponse(User user) {
        Long tenantId = requireTenantId();

        Map<String, Object> claims = new HashMap<>();
        Set<String> roles = user.getRoles()
                .stream()
                .map(r -> r.getRoleName().name())
                .collect(Collectors.toSet());
        claims.put("roles", roles);
        claims.put("tenantId", tenantId);
        claims.put("userId", user.getId());
        claims.put("credentialVersion", user.getCredentialVersion());
        claims.put("role", roles.stream().findFirst().orElse("USER"));

        String accessToken = jwtService.generateAccessToken(user.getEmail(), claims);
        String refreshToken = jwtService.generateRefreshToken(user.getEmail());

        RefreshToken refreshTokenEntity = RefreshToken.builder()
                .token(refreshToken)
                .user(user)
                .revoked(false)
                .expiresAt(Instant.now().plus(7, ChronoUnit.DAYS))
                .build();
        refreshTokenRepository.save(refreshTokenEntity);

        AuthResponse authResponse = AuthResponse.builder()
                .accessToken(accessToken)
                .refreshToken(refreshToken)
                .tokenType("Bearer")
                .roles(roles)
                .build();

        return ApiResponse.ok("Authentication successful", authResponse);
    }

    private void ensureUserIsActive(User user) {
        if (!user.isActive()) {
            throw new ApiException("Your account has been deactivated. Please contact your administrator.", HttpStatus.FORBIDDEN);
        }
    }

    private ApiResponse<LoginResponse> buildLoginResponse(User user) {
        ApiResponse<AuthResponse> authResponse = buildAuthResponse(user);
        AuthResponse tokens = authResponse.getData();

        AuthenticatedUserResponse authenticatedUser = AuthenticatedUserResponse.builder()
                .id(user.getId())
                .name(user.getName())
                .email(user.getEmail())
                .username(user.getAccountUsername())
                .roles(tokens.getRoles())
                .emailVerified(user.isEmailVerified())
                .build();

        LoginResponse loginResponse = LoginResponse.builder()
                .accessToken(tokens.getAccessToken())
                .refreshToken(tokens.getRefreshToken())
                .tokenType(tokens.getTokenType())
                .user(authenticatedUser)
                .build();

        return ApiResponse.ok(authResponse.getMessage(), loginResponse);
    }

    private Long requireTenantId() {
        Long tenantId = TenantContext.getTenantId();
        if (tenantId == null) {
            throw new ApiException("Tenant could not be resolved from the request host.", HttpStatus.BAD_REQUEST);
        }
        return tenantId;
    }

    private String generateOtp() {
        String otp;
        SecureRandom random = new SecureRandom();
        do {
            otp = String.format("%06d", random.nextInt(1000000));
        } while (emailVerificationTokenRepository.existsByToken(otp));
        return otp;
    }

    private String generateGoogleUsername(String email) {
        String emailPrefix = email.substring(0, email.indexOf('@'));
        String baseUsername = emailPrefix.isBlank() ? "googleuser" : emailPrefix;
        baseUsername = baseUsername.substring(0, Math.min(baseUsername.length(), 150));

        String username = baseUsername;
        int suffix = 1;
        while (userRepository.existsByUsername(username)) {
            String suffixValue = String.valueOf(suffix++);
            username = baseUsername.substring(0, Math.min(baseUsername.length(), 150 - suffixValue.length())) + suffixValue;
        }

        return username;
    }

}

