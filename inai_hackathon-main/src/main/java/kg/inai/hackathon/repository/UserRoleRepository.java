package kg.inai.hackathon.repository;

import kg.inai.hackathon.entity.UserRole;
import kg.inai.hackathon.entity.enums.Role;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface UserRoleRepository extends JpaRepository<UserRole, Long> {
    List<UserRole> findByUserId(Long userId);
    List<UserRole> findByRole(Role role);
    List<UserRole> findByRoleAndHackathonId(Role role, Long hackathonId);
    Optional<UserRole> findByUserIdAndRoleAndHackathonId(Long userId, Role role, Long hackathonId);
    Optional<UserRole> findByUserIdAndRoleAndHackathonIsNull(Long userId, Role role);
    boolean existsByUserIdAndRole(Long userId, Role role);
    boolean existsByUserIdAndRoleAndHackathonId(Long userId, Role role, Long hackathonId);
}
