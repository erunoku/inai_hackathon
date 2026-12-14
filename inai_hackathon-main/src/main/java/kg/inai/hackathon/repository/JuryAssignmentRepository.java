package kg.inai.hackathon.repository;

import kg.inai.hackathon.entity.JuryAssignment;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface JuryAssignmentRepository extends JpaRepository<JuryAssignment, JuryAssignment.JuryAssignmentId> {
    List<JuryAssignment> findByJuryId(Long juryId);
    List<JuryAssignment> findByTeamId(Long teamId);
    List<JuryAssignment> findByTeamHackathonId(Long hackathonId);
    boolean existsByTeamIdAndJuryId(Long teamId, Long juryId);
    void deleteByTeamIdAndJuryId(Long teamId, Long juryId);
}
