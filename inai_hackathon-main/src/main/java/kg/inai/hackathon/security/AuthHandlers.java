package kg.inai.hackathon.security;

import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import kg.inai.hackathon.entity.User;
import kg.inai.hackathon.entity.enums.Role;
import kg.inai.hackathon.repository.UserRepository;
import kg.inai.hackathon.service.AuditService;
import kg.inai.hackathon.service.NotificationService;
import org.springframework.security.authentication.LockedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.authentication.AuthenticationFailureHandler;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Set;
import java.util.stream.Collectors;

@Component
public class AuthHandlers implements AuthenticationSuccessHandler, AuthenticationFailureHandler {

    private final UserRepository userRepository;
    private final TwoFactorService twoFactorService;
    private final AuditService auditService;
    private final NotificationService notificationService;

    public AuthHandlers(UserRepository userRepository,
                        TwoFactorService twoFactorService,
                        AuditService auditService,
                        NotificationService notificationService) {
        this.userRepository = userRepository;
        this.twoFactorService = twoFactorService;
        this.auditService = auditService;
        this.notificationService = notificationService;
    }

    @Override
    public void onAuthenticationSuccess(HttpServletRequest request,
                                        HttpServletResponse response,
                                        Authentication authentication) throws IOException, ServletException {
        CustomUserDetailsService.CustomUserPrincipal principal =
                (CustomUserDetailsService.CustomUserPrincipal) authentication.getPrincipal();
        User user = userRepository.findById(principal.getUser().getId()).orElse(principal.getUser());
        user.setFailedAttempts(0);
        user.setLockedUntil(null);
        userRepository.save(user);

        auditService.log(user, "LOGIN_SUCCESS", "user", user.getId(), null, "Вход в систему");

        if (twoFactorService.requiresTwoFactor(user)) {
            twoFactorService.issueCode(user, request.getSession(true));
            response.sendRedirect("/2fa");
            return;
        }

        response.sendRedirect(resolveDefaultTargetUrl(user));
    }

    public static String resolveDefaultTargetUrl(User user) {
        Set<Role> distinctRoles = user.getRoles().stream()
                .map(r -> r.getRole())
                .collect(Collectors.toSet());
        if (distinctRoles.contains(Role.ADMIN)) {
            if (distinctRoles.contains(Role.MENTOR) || distinctRoles.contains(Role.JURY)) {
                return "/workspace";
            }
            return "/admin";
        }
        if (distinctRoles.size() > 1) {
            return "/workspace";
        }
        if (distinctRoles.contains(Role.MENTOR)) return "/mentor/room";
        if (distinctRoles.contains(Role.JURY)) return "/jury/teams";
        return "/dashboard";
    }

    @Override
    public void onAuthenticationFailure(HttpServletRequest request,
                                        HttpServletResponse response,
                                        AuthenticationException exception) throws IOException, ServletException {
        String email = request.getParameter("username");
        String errorMsg = "Неверный e-mail или пароль";

        LockedException lockedEx = findLockedException(exception);
        if (lockedEx != null) {
            errorMsg = lockedEx.getMessage();
        } else if (email != null && !email.isBlank()) {
            userRepository.findByEmailIgnoreCase(email.trim()).ifPresent(user -> {
                if (user.isBlocked()) {
                    return;
                }
                Instant now = Instant.now();
                if (user.getLockedUntil() != null && now.isBefore(user.getLockedUntil())) {
                    return;
                }
                int baseAttempts = (user.getLockedUntil() != null) ? 0 : user.getFailedAttempts();
                int attempts = baseAttempts + 1;
                user.setFailedAttempts(attempts);
                if (attempts >= 5) {
                    user.setLockedUntil(now.plus(15, ChronoUnit.MINUTES));
                    notificationService.notify(user, "ACCOUNT_LOCKED", "Вход временно заблокирован",
                            "Зафиксировано 5 неудачных попыток входа. Повторите попытку через 15 минут.");
                } else {
                    user.setLockedUntil(null);
                }
                userRepository.save(user);
                auditService.log(user, "LOGIN_FAILED", "user", user.getId(), null, "Попытка #" + attempts);
            });
        }

        response.sendRedirect("/login?error=" + URLEncoder.encode(errorMsg, StandardCharsets.UTF_8));
    }

    private LockedException findLockedException(Throwable ex) {
        Throwable cur = ex;
        while (cur != null) {
            if (cur instanceof LockedException le) {
                return le;
            }
            cur = cur.getCause();
        }
        return null;
    }
}
