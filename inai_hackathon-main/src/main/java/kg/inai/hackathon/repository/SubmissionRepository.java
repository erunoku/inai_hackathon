package kg.inai.hackathon.repository;

import kg.inai.hackathon.entity.Submission;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface SubmissionRepository extends JpaRepository<Submission, Long> {
    List<Submission> findByTeamIdOrderByVersionDesc(Long teamId);
    Optional<Submission> findTopByTeamIdOrderByVersionDesc(Long teamId);
}
