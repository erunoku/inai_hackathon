package kg.inai.hackathon.repository;

import kg.inai.hackathon.entity.MentorAssignment;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface MentorAssignmentRepository extends JpaRepository<MentorAssignment, Long> {
    List<MentorAssignment> findByMentorIdAndActiveTrue(Long mentorId);
    List<MentorAssignment> findByMentorIdAndTeamHackathonIdAndActiveTrue(Long mentorId, Long hackathonId);
    List<MentorAssignment> findByTeamIdAndActiveTrue(Long teamId);
    List<MentorAssignment> findByTeamHackathonIdAndActiveTrue(Long hackathonId);
    Optional<MentorAssignment> findByTeamIdAndMentorIdAndActiveTrue(Long teamId, Long mentorId);
    boolean existsByTeamIdAndMentorIdAndActiveTrue(Long teamId, Long mentorId);
    boolean existsByTeamIdAndActiveTrue(Long teamId);
}
