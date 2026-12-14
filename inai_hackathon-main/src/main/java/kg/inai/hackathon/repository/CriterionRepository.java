package kg.inai.hackathon.repository;

import kg.inai.hackathon.entity.Criterion;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface CriterionRepository extends JpaRepository<Criterion, Long> {
    List<Criterion> findByHackathonIdOrderBySortOrderAsc(Long hackathonId);
    void deleteByHackathonId(Long hackathonId);
}
