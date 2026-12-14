package kg.inai.hackathon.repository;

import kg.inai.hackathon.entity.Team;
import kg.inai.hackathon.entity.enums.TeamStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface TeamRepository extends JpaRepository<Team, Long> {
    List<Team> findByHackathonIdOrderByCreatedAtDesc(Long hackathonId);
    List<Team> findByHackathonIdAndStatusIn(Long hackathonId, Collection<TeamStatus> statuses);
    List<Team> findByHackathonIdAndStatus(Long hackathonId, TeamStatus status);
    Optional<Team> findByJoinCodeIgnoreCase(String joinCode);
    boolean existsByHackathonIdAndNameIgnoreCase(Long hackathonId, String name);
    boolean existsByJoinCode(String joinCode);
    long countByHackathonId(Long hackathonId);
}
