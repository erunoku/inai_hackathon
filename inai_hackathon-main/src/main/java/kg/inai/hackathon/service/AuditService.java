package kg.inai.hackathon.service;

import jakarta.servlet.http.HttpServletRequest;
import kg.inai.hackathon.entity.AuditLog;
import kg.inai.hackathon.entity.User;
import kg.inai.hackathon.repository.AuditLogRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.time.Instant;
import java.util.stream.Collectors;

@Service
public class AuditService {

    private final AuditLogRepository auditLogRepository;

    public AuditService(AuditLogRepository auditLogRepository) {
        this.auditLogRepository = auditLogRepository;
    }

    @Transactional
    public void log(User actor, String action, String entity, Long entityId, String oldValue, String newValue) {
        AuditLog entry = new AuditLog();
        if (actor != null) {
            entry.setActorId(actor.getId());
            entry.setActorName(actor.getFullName() + " (" + actor.getEmail() + ")");
            String roles = actor.getRoles().stream()
                    .map(r -> r.getRole().name())
                    .distinct()
                    .collect(Collectors.joining(", "));
            entry.setActorRole(roles.isEmpty() ? "USER" : roles);
        } else {
            entry.setActorName("SYSTEM");
            entry.setActorRole("SYSTEM");
        }
        entry.setAction(action);
        entry.setEntity(entity);
        entry.setEntityId(entityId);
        entry.setOldValue(oldValue);
        entry.setNewValue(newValue);
        entry.setIpAddress(resolveClientIp());
        entry.setCreatedAt(Instant.now());
        auditLogRepository.save(entry);
    }

    private String resolveClientIp() {
        try {
            ServletRequestAttributes attrs = (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
            if (attrs != null) {
                HttpServletRequest req = attrs.getRequest();
                String xff = req.getHeader("X-Forwarded-For");
                if (xff != null && !xff.isBlank()) {
                    return xff.split(",")[0].trim();
                }
                return req.getRemoteAddr();
            }
        } catch (Exception ignored) {}
        return "127.0.0.1";
    }
}
