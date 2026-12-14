package kg.inai.hackathon.repository;

import kg.inai.hackathon.entity.JuryScore;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface JuryScoreRepository extends JpaRepository<JuryScore, Long> {
    List<JuryScore> findByTeamId(Long teamId);
    List<JuryScore> findByTeamIdAndDraftFalse(Long teamId);
    List<JuryScore> findByTeamIdAndJuryId(Long teamId, Long juryId);
    List<JuryScore> findByJuryIdAndDraftFalse(Long juryId);
    List<JuryScore> findByTeamHackathonIdAndDraftFalse(Long hackathonId);
    Optional<JuryScore> findByTeamIdAndJuryIdAndCriterionId(Long teamId, Long juryId, Long criterionId);
    void deleteByTeamIdAndJuryId(Long teamId, Long juryId);
}
