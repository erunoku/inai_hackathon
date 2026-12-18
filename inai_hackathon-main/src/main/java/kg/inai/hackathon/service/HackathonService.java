package kg.inai.hackathon.service;

import kg.inai.hackathon.entity.Criterion;
import kg.inai.hackathon.entity.Hackathon;
import kg.inai.hackathon.entity.MentorAssignment;
import kg.inai.hackathon.entity.Team;
import kg.inai.hackathon.entity.TeamMember;
import kg.inai.hackathon.entity.User;
import kg.inai.hackathon.entity.enums.HackathonStatus;
import kg.inai.hackathon.entity.enums.JuryMode;
import kg.inai.hackathon.entity.enums.TeamStatus;
import kg.inai.hackathon.repository.CriterionRepository;
import kg.inai.hackathon.repository.HackathonRepository;
import kg.inai.hackathon.repository.MentorAssignmentRepository;
import kg.inai.hackathon.repository.NotificationRepository;
import kg.inai.hackathon.repository.TeamMemberRepository;
import kg.inai.hackathon.repository.TeamRepository;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

@Service
public class HackathonService {

    private final HackathonRepository hackathonRepository;
    private final CriterionRepository criterionRepository;
    private final TeamRepository teamRepository;
    private final TeamMemberRepository teamMemberRepository;
    private final MentorAssignmentRepository mentorAssignmentRepository;
    private final NotificationRepository notificationRepository;
    private final NotificationService notificationService;
    private final AuditService auditService;

    public HackathonService(HackathonRepository hackathonRepository,
                            CriterionRepository criterionRepository,
                            TeamRepository teamRepository,
                            TeamMemberRepository teamMemberRepository,
                            MentorAssignmentRepository mentorAssignmentRepository,
                            NotificationRepository notificationRepository,
                            NotificationService notificationService,
                            AuditService auditService) {
        this.hackathonRepository = hackathonRepository;
        this.criterionRepository = criterionRepository;
        this.teamRepository = teamRepository;
        this.teamMemberRepository = teamMemberRepository;
        this.mentorAssignmentRepository = mentorAssignmentRepository;
        this.notificationRepository = notificationRepository;
        this.notificationService = notificationService;
        this.auditService = auditService;
    }

    public List<Hackathon> getPublicActiveHackathons() {
        return hackathonRepository.findByStatusInOrderByRegStartAsc(List.of(
                HackathonStatus.PUBLISHED,
                HackathonStatus.RUNNING,
                HackathonStatus.MENTORING,
                HackathonStatus.JUDGING
        ));
    }

    public List<Hackathon> getAllForAdmin() {
        return hackathonRepository.findAllByOrderByRegStartDesc();
    }

    public Hackathon getById(Long id) {
        return hackathonRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Хакатон не найден"));
    }

    public List<Criterion> defaultCriteria(Hackathon hackathon) {
        return List.of(
                buildCriterion(hackathon, "Актуальность и польза", "Насколько задача важна и применима на практике", (short) 20, (short) 10, (short) 1),
                buildCriterion(hackathon, "Техническая реализация", "Качество архитектуры, кода и работоспособность прототипа", (short) 30, (short) 10, (short) 2),
                buildCriterion(hackathon, "Новизна решения", "Оригинальность подхода и технологическая новизна", (short) 20, (short) 10, (short) 3),
                buildCriterion(hackathon, "Качество презентации", "Ясность подачи, структура и убедительность выступления", (short) 15, (short) 10, (short) 4),
                buildCriterion(hackathon, "Готовность к запуску", "Потенциал внедрения и масштабирования", (short) 15, (short) 10, (short) 5)
        );
    }

    private Criterion buildCriterion(Hackathon h, String name, String desc, short weight, short maxScore, short order) {
        Criterion c = new Criterion();
        c.setHackathon(h);
        c.setName(name);
        c.setDescription(desc);
        c.setWeight(weight);
        c.setMaxScore(maxScore);
        c.setSortOrder(order);
        return c;
    }

    @Transactional
    public Hackathon saveHackathon(User admin, Hackathon form, List<String> critNames, List<String> critDescs,
                                   List<Short> critWeights, List<Short> critMaxScores, boolean publishNow) {
        boolean isNew = (form.getId() == null);
        Hackathon target;
        if (isNew) {
            validateTimeline(form);
            target = new Hackathon();
            target.setStatus(HackathonStatus.DRAFT);
        } else {
            target = getById(form.getId());
            if (timelineChanged(target, form)) {
                validateTimeline(form);
            }
        }

        String oldStatus = target.getStatus().name();
        target.setTitle(form.getTitle().trim());
        target.setShortDescription(form.getShortDescription().trim());
        target.setTaskText(form.getTaskText());
        target.setBannerUrl(form.getBannerUrl());
        target.setBannerBadge(trimToNull(form.getBannerBadge()));
        target.setBannerLocation(trimToNull(form.getBannerLocation()));
        target.setBannerTheme(trimToNull(form.getBannerTheme()));
        target.setBannerAudience(trimToNull(form.getBannerAudience()));
        target.setBannerOrganizer(trimToNull(form.getBannerOrganizer()));
        target.setRegStart(form.getRegStart());
        target.setRegDeadline(form.getRegDeadline());
        target.setSubmitDeadline(form.getSubmitDeadline());
        target.setMentorDeadline(form.getMentorDeadline());
        target.setJuryStart(form.getJuryStart());
        target.setJuryDeadline(form.getJuryDeadline());
        target.setResultsDate(form.getResultsDate());
        target.setMinTeamSize(form.getMinTeamSize() != null ? form.getMinTeamSize() : 1);
        target.setMaxTeamSize(form.getMaxTeamSize() != null ? form.getMaxTeamSize() : 5);
        target.setMentorsPerTeam(form.getMentorsPerTeam() != null ? form.getMentorsPerTeam() : 1);
        target.setAutoStages(form.isAutoStages());
        target.setJuryMode(form.getJuryMode() != null ? form.getJuryMode() : JuryMode.ALL_EVALUATE_ALL);
        target.setShowMentorCommentToJury(form.isShowMentorCommentToJury());
        target.setRequireAllMentors(form.isRequireAllMentors());
        if (form.getChecklistItems() != null && !form.getChecklistItems().isBlank()) {
            target.setChecklistItems(form.getChecklistItems());
        }

        target = hackathonRepository.save(target);

        // Update criteria if judging hasn't started (TZ 7.3 rule 2)
        boolean judgingStarted = target.getStatus() == HackathonStatus.JUDGING
                || target.getStatus() == HackathonStatus.FINISHED
                || target.getStatus() == HackathonStatus.ARCHIVED;

        if (!judgingStarted && critNames != null && !critNames.isEmpty()) {
            target.getCriteria().clear();
            criterionRepository.deleteByHackathonId(target.getId());
            short order = 1;
            for (int i = 0; i < critNames.size(); i++) {
                String cName = critNames.get(i);
                if (cName == null || cName.isBlank()) continue;
                Short weight = (critWeights != null && i < critWeights.size() && critWeights.get(i) != null) ? critWeights.get(i) : 0;
                Short max = (critMaxScores != null && i < critMaxScores.size() && critMaxScores.get(i) != null) ? critMaxScores.get(i) : 10;
                String desc = (critDescs != null && i < critDescs.size()) ? critDescs.get(i) : "";
                Criterion c = buildCriterion(target, cName.trim(), desc, weight, max, order++);
                target.getCriteria().add(c);
            }
            target = hackathonRepository.save(target);
        }

        if (publishNow) {
            int weightSum = target.getCriteria().stream().mapToInt(Criterion::getWeight).sum();
            if (weightSum != 100) {
                throw new IllegalStateException("Сумма весов всех критериев должна равняться 100% (сейчас: " + weightSum + "%)");
            }
            if (target.getStatus() == HackathonStatus.DRAFT) {
                target.setStatus(HackathonStatus.PUBLISHED);
                target = hackathonRepository.save(target);
            }
        }

        auditService.log(admin, isNew ? "HACKATHON_CREATE" : "HACKATHON_UPDATE", "hackathon", target.getId(),
                isNew ? null : oldStatus, target.getTitle() + " [" + target.getStatus() + "]");
        return target;
    }

    @Transactional
    public void publish(User admin, Long id) {
        Hackathon h = getById(id);
        int weightSum = criterionRepository.findByHackathonIdOrderBySortOrderAsc(id).stream()
                .mapToInt(Criterion::getWeight).sum();
        if (weightSum != 100) {
            throw new IllegalStateException("Нельзя опубликовать хакатон: сумма весов критериев должна быть 100% (сейчас " + weightSum + "%)");
        }
        String old = h.getStatus().name();
        h.setStatus(HackathonStatus.PUBLISHED);
        hackathonRepository.save(h);
        auditService.log(admin, "HACKATHON_PUBLISH", "hackathon", id, old, HackathonStatus.PUBLISHED.name());
    }

    @Transactional
    public void changeStage(User admin, Long id, HackathonStatus newStatus) {
        Hackathon h = getById(id);
        HackathonStatus current = h.getStatus();
        if (newStatus == null || newStatus == current) {
            return;
        }
        // «Завершён» и «Архив» выставляются только своими действиями с проверками
        if (newStatus == HackathonStatus.FINISHED) {
            throw new IllegalStateException("Статус «Завершён» устанавливается публикацией результатов на экране «Результаты»");
        }
        if (newStatus == HackathonStatus.ARCHIVED) {
            throw new IllegalStateException("Архивирование выполняется кнопкой «Архивировать» с подтверждением названия (БП-05)");
        }
        if (current == HackathonStatus.FINISHED || current == HackathonStatus.ARCHIVED) {
            throw new IllegalStateException("Этап завершённого или архивного хакатона не меняется. Для правки результатов снимите их с публикации");
        }
        if (newStatus == HackathonStatus.DRAFT && teamRepository.countByHackathonId(id) > 0) {
            throw new IllegalStateException("Нельзя вернуть в черновик хакатон, в котором уже есть команды");
        }
        // БП-01: выйти из черновика можно только с суммой весов ровно 100 %
        if (current == HackathonStatus.DRAFT || newStatus == HackathonStatus.PUBLISHED) {
            int weightSum = criterionRepository.findByHackathonIdOrderBySortOrderAsc(id).stream()
                    .mapToInt(Criterion::getWeight).sum();
            if (weightSum != 100) {
                throw new IllegalStateException("Сумма весов критериев должна быть 100% (сейчас " + weightSum + "%)");
            }
        }
        String old = current.name();
        h.setStatus(newStatus);
        hackathonRepository.save(h);
        auditService.log(admin, "HACKATHON_STAGE", "hackathon", id, old, newStatus.name());
    }

    @Transactional
    public void archive(User admin, Long id, String confirmTitle) {
        Hackathon h = getById(id);
        if (!h.getTitle().equals(confirmTitle)) {
            throw new IllegalArgumentException("Название хакатона для подтверждения введено неверно");
        }
        String old = h.getStatus().name();
        h.setStatus(HackathonStatus.ARCHIVED);
        hackathonRepository.save(h);
        auditService.log(admin, "HACKATHON_ARCHIVE", "hackathon", id, old, HackathonStatus.ARCHIVED.name());
    }

    @Transactional
    public void delete(User admin, Long id, String confirmTitle) {
        Hackathon h = getById(id);
        if (!h.getTitle().equals(confirmTitle)) {
            throw new IllegalArgumentException("Название хакатона для подтверждения введено неверно");
        }
        long teamsCount = teamRepository.countByHackathonId(id);
        if (teamsCount > 0) {
            throw new IllegalStateException("Удаление невозможно: в хакатоне уже есть команды (" + teamsCount + "). Используйте архивирование.");
        }
        String title = h.getTitle();
        hackathonRepository.delete(h);
        auditService.log(admin, "HACKATHON_DELETE", "hackathon", id, title, null);
    }

    private boolean timelineChanged(Hackathon a, Hackathon b) {
        return !sameMinute(a.getRegStart(), b.getRegStart())
                || !sameMinute(a.getRegDeadline(), b.getRegDeadline())
                || !sameMinute(a.getSubmitDeadline(), b.getSubmitDeadline())
                || !sameMinute(a.getMentorDeadline(), b.getMentorDeadline())
                || !sameMinute(a.getJuryStart(), b.getJuryStart())
                || !sameMinute(a.getJuryDeadline(), b.getJuryDeadline())
                || !sameMinute(a.getResultsDate(), b.getResultsDate());
    }

    private boolean sameMinute(Instant a, Instant b) {
        if (a == null || b == null) return Objects.equals(a, b);
        return a.truncatedTo(ChronoUnit.MINUTES).equals(b.truncatedTo(ChronoUnit.MINUTES));
    }

    private void validateTimeline(Hackathon h) {
        if (h.getRegStart() == null || h.getRegDeadline() == null || h.getSubmitDeadline() == null
                || h.getMentorDeadline() == null || h.getJuryStart() == null || h.getJuryDeadline() == null
                || h.getResultsDate() == null) {
            throw new IllegalArgumentException("Все даты этапов обязательны");
        }
        if (!(h.getRegStart().isBefore(h.getRegDeadline())
                && h.getRegDeadline().isBefore(h.getSubmitDeadline())
                && h.getSubmitDeadline().isBefore(h.getMentorDeadline())
                && h.getMentorDeadline().isBefore(h.getJuryStart())
                && h.getJuryStart().isBefore(h.getJuryDeadline())
                && !h.getJuryDeadline().isAfter(h.getResultsDate()))) {
            throw new IllegalArgumentException("Нарушен порядок дат: Начало рег. < Конец рег. < Подача работ < Отсев менторов < Начало жюри < Конец жюри <= Результаты");
        }
    }

    @Scheduled(fixedRate = 60000)
    @Transactional
    public void autoSwitchStages() {
        Instant now = Instant.now();
        List<Hackathon> active = hackathonRepository.findByStatusInOrderByRegStartAsc(List.of(
                HackathonStatus.PUBLISHED, HackathonStatus.RUNNING, HackathonStatus.MENTORING, HackathonStatus.JUDGING
        ));
        for (Hackathon h : active) {
            if (!h.isAutoStages()) continue;
            HackathonStatus next = h.getStatus();
            if (h.getStatus() == HackathonStatus.PUBLISHED && !now.isBefore(h.getRegStart())) {
                next = HackathonStatus.RUNNING;
            }
            if ((next == HackathonStatus.RUNNING || next == HackathonStatus.PUBLISHED) && now.isAfter(h.getSubmitDeadline())) {
                next = HackathonStatus.MENTORING;
            }
            if (next == HackathonStatus.MENTORING && !now.isBefore(h.getJuryStart())) {
                next = HackathonStatus.JUDGING;
            }
            if (next != h.getStatus()) {
                String old = h.getStatus().name();
                h.setStatus(next);
                hackathonRepository.save(h);
                auditService.log(null, "AUTO_STAGE_SWITCH", "hackathon", h.getId(), old, next.name());
            }
        }
    }

    @Scheduled(fixedRate = 300000)
    @Transactional
    public void sendDeadlineReminders() {
        checkAndSendDeadlineReminders(Instant.now());
    }

    @Transactional
    public void checkAndSendDeadlineReminders(Instant now) {
        Instant in24Hours = now.plus(24, ChronoUnit.HOURS);
        List<Hackathon> active = hackathonRepository.findByStatusInOrderByRegStartAsc(List.of(
                HackathonStatus.PUBLISHED, HackathonStatus.RUNNING, HackathonStatus.MENTORING
        ));
        for (Hackathon h : active) {
            if (h.getSubmitDeadline() != null && h.getSubmitDeadline().isAfter(now)
                    && !h.getSubmitDeadline().isAfter(in24Hours)
                    && (h.getStatus() == HackathonStatus.PUBLISHED || h.getStatus() == HackathonStatus.RUNNING)) {
                sendSubmitReminders(h);
            }
            if (h.getMentorDeadline() != null && h.getMentorDeadline().isAfter(now)
                    && !h.getMentorDeadline().isAfter(in24Hours)
                    && (h.getStatus() == HackathonStatus.RUNNING || h.getStatus() == HackathonStatus.MENTORING)) {
                sendMentorReminders(h);
            }
        }
    }

    private void sendSubmitReminders(Hackathon h) {
        List<Team> draftTeams = teamRepository.findByHackathonIdAndStatus(h.getId(), TeamStatus.DRAFT);
        String title = "До дедлайна подачи работ менее 24 ч: " + h.getTitle();
        for (Team team : draftTeams) {
            for (TeamMember tm : teamMemberRepository.findByTeamId(team.getId())) {
                User member = tm.getUser();
                if (!notificationRepository.existsByUserIdAndTypeAndTitleContaining(
                        member.getId(), "SUBMIT_REMINDER_24H", h.getTitle())) {
                    notificationService.notify(member, "SUBMIT_REMINDER_24H", title,
                            "Команда «" + team.getName() + "» ещё не отправила работу. Успейте подать ссылки до закрытия приёма.");
                }
            }
        }
    }

    private void sendMentorReminders(Hackathon h) {
        List<Team> inReviewTeams = teamRepository.findByHackathonIdAndStatus(h.getId(), TeamStatus.IN_REVIEW);
        Map<Long, Integer> remainingByMentor = new LinkedHashMap<>();
        Map<Long, User> mentors = new LinkedHashMap<>();
        for (Team team : inReviewTeams) {
            for (MentorAssignment ma : mentorAssignmentRepository.findByTeamIdAndActiveTrue(team.getId())) {
                User mentor = ma.getMentor();
                mentors.putIfAbsent(mentor.getId(), mentor);
                remainingByMentor.merge(mentor.getId(), 1, Integer::sum);
            }
        }
        String title = "До дедлайна отсева менее 24 ч: " + h.getTitle();
        for (Map.Entry<Long, Integer> entry : remainingByMentor.entrySet()) {
            User mentor = mentors.get(entry.getKey());
            if (!notificationRepository.existsByUserIdAndTypeAndTitleContaining(
                    mentor.getId(), "MENTOR_REMINDER_24H", h.getTitle())) {
                notificationService.notify(mentor, "MENTOR_REMINDER_24H", title,
                        "У вас осталось непроверенных команд: " + entry.getValue() + ". Завершите проверку до закрытия этапа отсева.");
            }
        }
    }

    private String trimToNull(String val) {
        return (val == null || val.isBlank()) ? null : val.trim();
    }
}
