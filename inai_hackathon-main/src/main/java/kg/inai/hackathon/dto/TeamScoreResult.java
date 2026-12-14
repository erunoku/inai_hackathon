package kg.inai.hackathon.dto;

import kg.inai.hackathon.entity.Team;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;

public class TeamScoreResult {
    private Team team;
    private int rank;
    private BigDecimal totalScore; // 0..100 rounded to 2 decimal places
    private Map<Long, BigDecimal> criterionAvgMap; // criterionId -> avg score
    private Map<Long, BigDecimal> criterionContributionMap; // criterionId -> weighted contribution
    private int juryCount;
    private int expectedJuryCount;
    private boolean fullyScored;
    private double scoreStdDev;
    private BigDecimal topCriterionContribution;
    private Instant earliestSubmission;

    public Team getTeam() { return team; }
    public void setTeam(Team team) { this.team = team; }

    public int getRank() { return rank; }
    public void setRank(int rank) { this.rank = rank; }

    public BigDecimal getTotalScore() { return totalScore; }
    public void setTotalScore(BigDecimal totalScore) { this.totalScore = totalScore; }

    public Map<Long, BigDecimal> getCriterionAvgMap() { return criterionAvgMap; }
    public void setCriterionAvgMap(Map<Long, BigDecimal> criterionAvgMap) { this.criterionAvgMap = criterionAvgMap; }

    public Map<Long, BigDecimal> getCriterionContributionMap() { return criterionContributionMap; }
    public void setCriterionContributionMap(Map<Long, BigDecimal> criterionContributionMap) { this.criterionContributionMap = criterionContributionMap; }

    public int getJuryCount() { return juryCount; }
    public void setJuryCount(int juryCount) { this.juryCount = juryCount; }

    public int getExpectedJuryCount() { return expectedJuryCount; }
    public void setExpectedJuryCount(int expectedJuryCount) { this.expectedJuryCount = expectedJuryCount; }

    public boolean isFullyScored() { return fullyScored; }
    public void setFullyScored(boolean fullyScored) { this.fullyScored = fullyScored; }

    public double getScoreStdDev() { return scoreStdDev; }
    public void setScoreStdDev(double scoreStdDev) { this.scoreStdDev = scoreStdDev; }

    public BigDecimal getTopCriterionContribution() { return topCriterionContribution; }
    public void setTopCriterionContribution(BigDecimal topCriterionContribution) { this.topCriterionContribution = topCriterionContribution; }

    public Instant getEarliestSubmission() { return earliestSubmission; }
    public void setEarliestSubmission(Instant earliestSubmission) { this.earliestSubmission = earliestSubmission; }
}
