package kg.inai.hackathon.repository;

import kg.inai.hackathon.entity.Hackathon;
import kg.inai.hackathon.entity.enums.HackathonStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;

public interface HackathonRepository extends JpaRepository<Hackathon, Long> {
    List<Hackathon> findByStatusInOrderByRegStartAsc(Collection<HackathonStatus> statuses);
    List<Hackathon> findByStatusNotOrderByRegStartDesc(HackathonStatus status);
    List<Hackathon> findAllByOrderByRegStartDesc();
}
