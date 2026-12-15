package kg.inai.hackathon.repository;

import kg.inai.hackathon.entity.TeamComment;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface TeamCommentRepository extends JpaRepository<TeamComment, Long> {
    List<TeamComment> findByTeamIdOrderByCreatedAtAsc(Long teamId);
    Optional<TeamComment> findTopByTeamIdOrderByCreatedAtDesc(Long teamId);
    long countByTeamId(Long teamId);
}
