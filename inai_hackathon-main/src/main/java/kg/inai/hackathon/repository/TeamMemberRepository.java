package kg.inai.hackathon.repository;

import kg.inai.hackathon.entity.TeamMember;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface TeamMemberRepository extends JpaRepository<TeamMember, TeamMember.TeamMemberId> {
    List<TeamMember> findByUserId(Long userId);
    List<TeamMember> findByTeamId(Long teamId);
    Optional<TeamMember> findByTeamHackathonIdAndUserId(Long hackathonId, Long userId);
    boolean existsByTeamIdAndUserId(Long teamId, Long userId);
    boolean existsByTeamHackathonIdAndUserId(Long hackathonId, Long userId);
    long countByTeamHackathonId(Long hackathonId);
}
