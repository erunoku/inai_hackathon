package kg.inai.hackathon.repository;

import kg.inai.hackathon.entity.TeamComment;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface TeamCommentRepository extends JpaRepository<TeamComment, Long> {
    List<TeamComment> findByTeamIdOrderByCreatedAtAsc(Long teamId);
}
