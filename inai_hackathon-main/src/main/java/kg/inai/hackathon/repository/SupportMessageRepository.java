package kg.inai.hackathon.repository;

import kg.inai.hackathon.entity.SupportMessage;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface SupportMessageRepository extends JpaRepository<SupportMessage, Long> {
    List<SupportMessage> findByTicketIdOrderByCreatedAtAsc(Long ticketId);
    Optional<SupportMessage> findTopByTicketIdOrderByCreatedAtDesc(Long ticketId);
    long countByTicketId(Long ticketId);
}
