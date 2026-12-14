package kg.inai.hackathon.service;

import kg.inai.hackathon.entity.Notification;
import kg.inai.hackathon.entity.User;
import kg.inai.hackathon.repository.NotificationRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

@Service
public class NotificationService {

    private static final Logger log = LoggerFactory.getLogger(NotificationService.class);

    private final NotificationRepository notificationRepository;

    public NotificationService(NotificationRepository notificationRepository) {
        this.notificationRepository = notificationRepository;
    }

    @Transactional
    public void notify(User user, String type, String title, String body) {
        if (user == null) return;
        Notification n = new Notification();
        n.setUser(user);
        n.setType(type);
        n.setTitle(title);
        n.setBody(body);
        n.setRead(false);
        n.setSentEmail(true);
        n.setCreatedAt(Instant.now());
        notificationRepository.save(n);
        sendEmailAsync(user.getEmail(), title, body);
    }

    @Async
    public void sendEmailAsync(String toEmail, String subject, String body) {
        // Prototype mail sender: logs outgoing emails asynchronously per TZ 13
        log.info("[ASYNC MAIL] To: {} | Subject: {} | Body: {}", toEmail, subject, body);
    }

    public List<Notification> getRecentForUser(Long userId) {
        return notificationRepository.findTop20ByUserIdOrderByCreatedAtDesc(userId);
    }

    public long countUnread(Long userId) {
        return notificationRepository.countByUserIdAndReadFalse(userId);
    }

    @Transactional
    public void markAllRead(Long userId) {
        List<Notification> list = notificationRepository.findTop20ByUserIdOrderByCreatedAtDesc(userId);
        for (Notification n : list) {
            n.setRead(true);
        }
        notificationRepository.saveAll(list);
    }
}
