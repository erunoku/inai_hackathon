package kg.inai.hackathon.repository;

import kg.inai.hackathon.entity.AuditLog;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;

import java.util.List;

public interface AuditLogRepository extends JpaRepository<AuditLog, Long> {
    Page<AuditLog> findAllByOrderByCreatedAtDesc(Pageable pageable);
    List<AuditLog> findTop10ByOrderByCreatedAtDesc();
    List<AuditLog> findByActorIdOrderByCreatedAtDesc(Long actorId);

    /**
     * А-11: фильтры журнала выполняются в БД по всем записям, а не по текущей странице.
     * Строковые параметры передаются уже в нижнем регистре и с % для like; null — фильтр не задан.
     */
    @Query("select l from AuditLog l where "
            + "(:actor is null or lower(l.actorName) like :actor) and "
            + "(:action is null or lower(l.action) like :action) and "
            + "(:entity is null or lower(l.entity) = :entity) and "
            + "(:fromTs is null or l.createdAt >= :fromTs) and "
            + "(:toTs is null or l.createdAt < :toTs) "
            + "order by l.createdAt desc")
    Page<AuditLog> search(@Param("actor") String actor, @Param("action") String action, @Param("entity") String entity,
                          @Param("fromTs") Instant fromTs, @Param("toTs") Instant toTs, Pageable pageable);
}
