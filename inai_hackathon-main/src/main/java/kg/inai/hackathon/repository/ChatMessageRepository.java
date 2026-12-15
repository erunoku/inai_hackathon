package kg.inai.hackathon.repository;

import kg.inai.hackathon.entity.ChatMessage;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface ChatMessageRepository extends JpaRepository<ChatMessage, Long> {
    List<ChatMessage> findTop100ByChannelOrderByCreatedAtDesc(String channel);
    Optional<ChatMessage> findTopByChannelOrderByCreatedAtDesc(String channel);
    long countByChannel(String channel);
}
