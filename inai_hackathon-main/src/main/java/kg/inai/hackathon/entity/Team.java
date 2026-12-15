package kg.inai.hackathon.entity;

import jakarta.persistence.*;
import kg.inai.hackathon.entity.enums.TeamStatus;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "teams", uniqueConstraints = {
        @UniqueConstraint(name = "uk_team_hackathon_name", columnNames = {"hackathon_id", "name"})
}, indexes = {
        @Index(name = "idx_teams_hackathon_status", columnList = "hackathon_id, status"),
        @Index(name = "idx_teams_join_code", columnList = "join_code", unique = true)
})
public class Team {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "hackathon_id", nullable = false)
    private Hackathon hackathon;

    @Column(nullable = false, length = 50)
    private String name;

    @Column(name = "join_code", nullable = false, unique = true, length = 6)
    private String joinCode;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "teamlead_id", nullable = false)
    private User teamlead;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private TeamStatus status = TeamStatus.DRAFT;

    @Column(name = "prize_place", length = 100)
    private String prizePlace;

    @Column(name = "mentor_block", length = 60)
    private String mentorBlock;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    @OneToMany(mappedBy = "team", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<TeamMember> members = new ArrayList<>();

    @OneToMany(mappedBy = "team", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("version DESC")
    private List<Submission> submissions = new ArrayList<>();

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public Hackathon getHackathon() { return hackathon; }
    public void setHackathon(Hackathon hackathon) { this.hackathon = hackathon; }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public String getJoinCode() { return joinCode; }
    public void setJoinCode(String joinCode) { this.joinCode = joinCode; }

    public User getTeamlead() { return teamlead; }
    public void setTeamlead(User teamlead) { this.teamlead = teamlead; }

    public TeamStatus getStatus() { return status; }
    public void setStatus(TeamStatus status) { this.status = status; }

    public String getPrizePlace() { return prizePlace; }
    public void setPrizePlace(String prizePlace) { this.prizePlace = prizePlace; }

    public String getMentorBlock() { return mentorBlock; }
    public void setMentorBlock(String mentorBlock) { this.mentorBlock = mentorBlock; }

    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }

    public List<TeamMember> getMembers() { return members; }
    public void setMembers(List<TeamMember> members) { this.members = members; }

    public List<Submission> getSubmissions() { return submissions; }
    public void setSubmissions(List<Submission> submissions) { this.submissions = submissions; }
}
