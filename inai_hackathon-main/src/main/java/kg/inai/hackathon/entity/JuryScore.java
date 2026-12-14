package kg.inai.hackathon.entity;

import jakarta.persistence.*;

import java.time.Instant;

@Entity
@Table(name = "jury_scores", uniqueConstraints = {
        @UniqueConstraint(name = "uk_jury_score", columnNames = {"team_id", "jury_id", "criterion_id"})
}, indexes = {
        @Index(name = "idx_jury_scores_team_jury", columnList = "team_id, jury_id")
})
public class JuryScore {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "team_id", nullable = false)
    private Team team;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "jury_id", nullable = false)
    private User jury;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "criterion_id", nullable = false)
    private Criterion criterion;

    @Column(nullable = false)
    private Short score;

    @Column(length = 500)
    private String comment;

    @Column(name = "is_draft", nullable = false)
    private boolean draft = false;

    @Column(name = "scored_at", nullable = false)
    private Instant scoredAt = Instant.now();

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public Team getTeam() { return team; }
    public void setTeam(Team team) { this.team = team; }

    public User getJury() { return jury; }
    public void setJury(User jury) { this.jury = jury; }

    public Criterion getCriterion() { return criterion; }
    public void setCriterion(Criterion criterion) { this.criterion = criterion; }

    public Short getScore() { return score; }
    public void setScore(Short score) { this.score = score; }

    public String getComment() { return comment; }
    public void setComment(String comment) { this.comment = comment; }

    public boolean isDraft() { return draft; }
    public void setDraft(boolean draft) { this.draft = draft; }

    public Instant getScoredAt() { return scoredAt; }
    public void setScoredAt(Instant scoredAt) { this.scoredAt = scoredAt; }
}
