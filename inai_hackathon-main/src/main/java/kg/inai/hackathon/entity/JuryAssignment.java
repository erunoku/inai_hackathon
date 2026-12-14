package kg.inai.hackathon.entity;

import jakarta.persistence.*;

import java.io.Serializable;
import java.time.Instant;
import java.util.Objects;

@Entity
@Table(name = "jury_assignments")
public class JuryAssignment {

    @EmbeddedId
    private JuryAssignmentId id = new JuryAssignmentId();

    @ManyToOne(fetch = FetchType.LAZY)
    @MapsId("teamId")
    @JoinColumn(name = "team_id")
    private Team team;

    @ManyToOne(fetch = FetchType.LAZY)
    @MapsId("juryId")
    @JoinColumn(name = "jury_id")
    private User jury;

    @Column(name = "assigned_at", nullable = false)
    private Instant assignedAt = Instant.now();

    public JuryAssignment() {}

    public JuryAssignment(Team team, User jury) {
        this.team = team;
        this.jury = jury;
        this.id = new JuryAssignmentId(team.getId(), jury.getId());
    }

    public JuryAssignmentId getId() { return id; }
    public void setId(JuryAssignmentId id) { this.id = id; }

    public Team getTeam() { return team; }
    public void setTeam(Team team) { this.team = team; }

    public User getJury() { return jury; }
    public void setJury(User jury) { this.jury = jury; }

    public Instant getAssignedAt() { return assignedAt; }
    public void setAssignedAt(Instant assignedAt) { this.assignedAt = assignedAt; }

    @Embeddable
    public static class JuryAssignmentId implements Serializable {
        private Long teamId;
        private Long juryId;

        public JuryAssignmentId() {}

        public JuryAssignmentId(Long teamId, Long juryId) {
            this.teamId = teamId;
            this.juryId = juryId;
        }

        public Long getTeamId() { return teamId; }
        public void setTeamId(Long teamId) { this.teamId = teamId; }

        public Long getJuryId() { return juryId; }
        public void setJuryId(Long juryId) { this.juryId = juryId; }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof JuryAssignmentId that)) return false;
            return Objects.equals(teamId, that.teamId) && Objects.equals(juryId, that.juryId);
        }

        @Override
        public int hashCode() {
            return Objects.hash(teamId, juryId);
        }
    }
}
