package kg.inai.hackathon.entity;

import jakarta.persistence.*;

@Entity
@Table(name = "criteria")
public class Criterion {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "hackathon_id", nullable = false)
    private Hackathon hackathon;

    @Column(nullable = false, length = 150)
    private String name;

    @Column(length = 500)
    private String description;

    @Column(nullable = false)
    private Short weight;

    @Column(name = "max_score", nullable = false)
    private Short maxScore = 10;

    @Column(name = "sort_order", nullable = false)
    private Short sortOrder = 1;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public Hackathon getHackathon() { return hackathon; }
    public void setHackathon(Hackathon hackathon) { this.hackathon = hackathon; }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }

    public Short getWeight() { return weight; }
    public void setWeight(Short weight) { this.weight = weight; }

    public Short getMaxScore() { return maxScore; }
    public void setMaxScore(Short maxScore) { this.maxScore = maxScore; }

    public Short getSortOrder() { return sortOrder; }
    public void setSortOrder(Short sortOrder) { this.sortOrder = sortOrder; }
}
