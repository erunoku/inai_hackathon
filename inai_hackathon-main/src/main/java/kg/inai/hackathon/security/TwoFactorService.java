package kg.inai.hackathon.security;

import jakarta.servlet.http.HttpSession;
import kg.inai.hackathon.entity.User;
import kg.inai.hackathon.entity.enums.Role;
import kg.inai.hackathon.service.NotificationService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

@Service
public class TwoFactorService {

    private static final Logger log = LoggerFactory.getLogger(TwoFactorService.class);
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
        String code = String.format("%06d", RANDOM.nextInt(1_000_000));
        session.setAttribute(SESSION_2FA_VERIFIED, false);
        session.setAttribute(SESSION_2FA_CODE, code);
        session.setAttribute(SESSION_2FA_EXPIRY, Instant.now().plus(10, ChronoUnit.MINUTES));
        log.info("[2FA] Одноразовый код для {}: {}", user.getEmail(), code);
        notificationService.sendEmailAsync(user.getEmail(), "Код подтверждения входа (2FA)",
                "Ваш одноразовый код: " + code + " (действует 10 минут).");
        return code;
    }

    public boolean verifyCode(HttpSession session, String submittedCode) {
        String expected = (String) session.getAttribute(SESSION_2FA_CODE);
        Instant expiry = (Instant) session.getAttribute(SESSION_2FA_EXPIRY);
        if (expected == null || expiry == null || Instant.now().isAfter(expiry)) {
            return false;
        }
        if (expected.equals(submittedCode != null ? submittedCode.trim() : "")) {
            session.setAttribute(SESSION_2FA_VERIFIED, true);
            session.removeAttribute(SESSION_2FA_CODE);
            session.removeAttribute(SESSION_2FA_EXPIRY);
            return true;
        }
        return false;
    }

    public boolean isVerified(HttpSession session) {
        Object val = session.getAttribute(SESSION_2FA_VERIFIED);
        return Boolean.TRUE.equals(val);
    }
}
