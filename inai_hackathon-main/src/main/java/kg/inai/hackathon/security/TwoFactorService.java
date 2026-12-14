package kg.inai.hackathon.security;

import jakarta.servlet.http.HttpSession;
import kg.inai.hackathon.entity.User;
import kg.inai.hackathon.entity.enums.Role;
import kg.inai.hackathon.service.NotificationService;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

@Service
public class TwoFactorService {

    private static final int CODE_LENGTH = 6;
    private static final int CODE_TTL_MINUTES = 10;
    private static final int MAX_ATTEMPTS = 5;
    private static final String FAILED_ATTEMPTS = "TWO_FACTOR_FAILED_ATTEMPTS";
    private static final SecureRandom RANDOM = new SecureRandom();

    public static final String SESSION_2FA_VERIFIED = "TWO_FACTOR_VERIFIED";
    public static final String SESSION_2FA_CODE = "TWO_FACTOR_CODE";
    public static final String SESSION_2FA_EXPIRY = "TWO_FACTOR_EXPIRY";

    private final NotificationService notificationService;

    public TwoFactorService(NotificationService notificationService) {
        this.notificationService = notificationService;
    }

    public boolean requiresTwoFactor(User user) {
        return user.getRoles().stream().anyMatch(r ->
                r.getRole() == Role.ADMIN || r.getRole() == Role.MENTOR || r.getRole() == Role.JURY);
    }

    public String issueCode(User user, HttpSession session) {
        StringBuilder digits = new StringBuilder(CODE_LENGTH);
        for (int i = 0; i < CODE_LENGTH; i++) {
            digits.append(RANDOM.nextInt(10));
        }
        String code = digits.toString();
        synchronized (session) {
            session.setAttribute(SESSION_2FA_VERIFIED, false);
            session.setAttribute(SESSION_2FA_CODE, code);
            session.setAttribute(SESSION_2FA_EXPIRY, Instant.now().plus(CODE_TTL_MINUTES, ChronoUnit.MINUTES));
            session.setAttribute(FAILED_ATTEMPTS, 0);
        }
        notificationService.sendEmailAsync(user.getEmail(), "Код подтверждения входа (2FA)",
                "Ваш одноразовый код: " + code + " (действует " + CODE_TTL_MINUTES + " минут).");
        return code;
    }

    public boolean verifyCode(HttpSession session, String submittedCode) {
        synchronized (session) {
            String expected = (String) session.getAttribute(SESSION_2FA_CODE);
            Instant expiry = (Instant) session.getAttribute(SESSION_2FA_EXPIRY);
            if (expected == null || expiry == null || !Instant.now().isBefore(expiry)) {
                clearCode(session);
                return false;
            }
            String candidate = submittedCode == null ? "" : submittedCode.trim();
            if (candidate.length() == CODE_LENGTH && expected.equals(candidate)) {
                session.setAttribute(SESSION_2FA_VERIFIED, true);
                clearCode(session);
                return true;
            }
            Integer previous = (Integer) session.getAttribute(FAILED_ATTEMPTS);
            int failures = previous == null ? 1 : previous + 1;
            if (failures >= MAX_ATTEMPTS) {
                clearCode(session);
            } else {
                session.setAttribute(FAILED_ATTEMPTS, failures);
            }
            return false;
        }
    }

    private void clearCode(HttpSession session) {
        session.removeAttribute(SESSION_2FA_CODE);
        session.removeAttribute(SESSION_2FA_EXPIRY);
        session.removeAttribute(FAILED_ATTEMPTS);
    }

    public boolean isVerified(HttpSession session) {
        Object val = session.getAttribute(SESSION_2FA_VERIFIED);
        return Boolean.TRUE.equals(val);
    }
}
