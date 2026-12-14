package kg.inai.hackathon.repository;

import kg.inai.hackathon.entity.MentorDecision;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface MentorDecisionRepository extends JpaRepository<MentorDecision, Long> {
    List<MentorDecision> findByTeamIdOrderByDecidedAtDesc(Long teamId);
    Optional<MentorDecision> findTopByTeamIdOrderByDecidedAtDesc(Long teamId);
    List<MentorDecision> findByMentorId(Long mentorId);
    boolean existsByTeamId(Long teamId);
}
