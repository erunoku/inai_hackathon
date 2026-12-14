package kg.inai.hackathon.entity;

import jakarta.persistence.*;
import kg.inai.hackathon.entity.enums.HackathonStatus;
import kg.inai.hackathon.entity.enums.JuryMode;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "hackathons")
public class Hackathon {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 200)
    private String title;

    @Column(name = "short_description", nullable = false, length = 300)
    private String shortDescription;

    @Lob
    @Column(name = "task_text", nullable = false, columnDefinition = "TEXT")
    private String taskText;

    @Column(name = "banner_url", length = 500)
    private String bannerUrl;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private HackathonStatus status = HackathonStatus.DRAFT;

    @Column(name = "reg_start", nullable = false)
    private Instant regStart;

    @Column(name = "reg_deadline", nullable = false)
    private Instant regDeadline;

    @Column(name = "submit_deadline", nullable = false)
    private Instant submitDeadline;

    @Column(name = "mentor_deadline", nullable = false)
    private Instant mentorDeadline;

    @Column(name = "jury_start", nullable = false)
    private Instant juryStart;

    @Column(name = "jury_deadline", nullable = false)
    private Instant juryDeadline;

    @Column(name = "results_date", nullable = false)
    private Instant resultsDate;

    @Column(name = "min_team_size", nullable = false)
    private Short minTeamSize = 1;

    @Column(name = "max_team_size", nullable = false)
    private Short maxTeamSize = 5;

    @Column(name = "mentors_per_team", nullable = false)
    private Short mentorsPerTeam = 1;

    @Column(name = "auto_stages", nullable = false)
    private boolean autoStages = true;

    @Column(name = "results_published", nullable = false)
    private boolean resultsPublished = false;

    @Enumerated(EnumType.STRING)
    @Column(name = "jury_mode", nullable = false, length = 30)
    private JuryMode juryMode = JuryMode.ALL_EVALUATE_ALL;

    @Column(name = "show_mentor_comment_to_jury", nullable = false)
    private boolean showMentorCommentToJury = true;

    @Column(name = "require_all_mentors", nullable = false)
    private boolean requireAllMentors = false;

    @Column(name = "checklist_items", columnDefinition = "TEXT")
    private String checklistItems = "Работа отправлена до дедлайна\nВсе три ссылки открываются\nПроект соответствует теме задания\nПрезентация содержит описание решения\nКоманда соответствует правилам по составу";

    @OneToMany(mappedBy = "hackathon", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("sortOrder ASC")
    private List<Criterion> criteria = new ArrayList<>();

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }

    public String getShortDescription() { return shortDescription; }
    public void setShortDescription(String shortDescription) { this.shortDescription = shortDescription; }

    public String getTaskText() { return taskText; }
    public void setTaskText(String taskText) { this.taskText = taskText; }

    public String getBannerUrl() { return bannerUrl; }
    public void setBannerUrl(String bannerUrl) { this.bannerUrl = bannerUrl; }

    public HackathonStatus getStatus() { return status; }
    public void setStatus(HackathonStatus status) { this.status = status; }

    public Instant getRegStart() { return regStart; }
    public void setRegStart(Instant regStart) { this.regStart = regStart; }

    public Instant getRegDeadline() { return regDeadline; }
    public void setRegDeadline(Instant regDeadline) { this.regDeadline = regDeadline; }

    public Instant getSubmitDeadline() { return submitDeadline; }
    public void setSubmitDeadline(Instant submitDeadline) { this.submitDeadline = submitDeadline; }

    public Instant getMentorDeadline() { return mentorDeadline; }
    public void setMentorDeadline(Instant mentorDeadline) { this.mentorDeadline = mentorDeadline; }

    public Instant getJuryStart() { return juryStart; }
    public void setJuryStart(Instant juryStart) { this.juryStart = juryStart; }

    public Instant getJuryDeadline() { return juryDeadline; }
    public void setJuryDeadline(Instant juryDeadline) { this.juryDeadline = juryDeadline; }

    public Instant getResultsDate() { return resultsDate; }
    public void setResultsDate(Instant resultsDate) { this.resultsDate = resultsDate; }

    public Short getMinTeamSize() { return minTeamSize; }
    public void setMinTeamSize(Short minTeamSize) { this.minTeamSize = minTeamSize; }

    public Short getMaxTeamSize() { return maxTeamSize; }
    public void setMaxTeamSize(Short maxTeamSize) { this.maxTeamSize = maxTeamSize; }

    public Short getMentorsPerTeam() { return mentorsPerTeam; }
    public void setMentorsPerTeam(Short mentorsPerTeam) { this.mentorsPerTeam = mentorsPerTeam; }

    public boolean isAutoStages() { return autoStages; }
    public void setAutoStages(boolean autoStages) { this.autoStages = autoStages; }

    public boolean isResultsPublished() { return resultsPublished; }
    public void setResultsPublished(boolean resultsPublished) { this.resultsPublished = resultsPublished; }

    public JuryMode getJuryMode() { return juryMode; }
    public void setJuryMode(JuryMode juryMode) { this.juryMode = juryMode; }

    public boolean isShowMentorCommentToJury() { return showMentorCommentToJury; }
    public void setShowMentorCommentToJury(boolean showMentorCommentToJury) { this.showMentorCommentToJury = showMentorCommentToJury; }

    public boolean isRequireAllMentors() { return requireAllMentors; }
    public void setRequireAllMentors(boolean requireAllMentors) { this.requireAllMentors = requireAllMentors; }

    public String getChecklistItems() { return checklistItems; }
    public void setChecklistItems(String checklistItems) { this.checklistItems = checklistItems; }

    public List<Criterion> getCriteria() { return criteria; }
    public void setCriteria(List<Criterion> criteria) { this.criteria = criteria; }

    public boolean isJudgingWindowOpen(Instant now) {
        return (status == HackathonStatus.JUDGING || (!now.isBefore(juryStart) && !now.isAfter(juryDeadline)))
                && !resultsPublished && status != HackathonStatus.FINISHED && status != HackathonStatus.ARCHIVED;
    }

    public boolean isJudgingWindowClosed(Instant now) {
        return now.isAfter(juryDeadline) || resultsPublished || status == HackathonStatus.FINISHED || status == HackathonStatus.ARCHIVED;
    }

    public List<String> getChecklistLines() {
        if (checklistItems == null || checklistItems.isBlank()) return List.of();
        return checklistItems.lines().map(String::trim).filter(s -> !s.isEmpty()).toList();
    }
}
