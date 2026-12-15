package kg.inai.hackathon.service;

import kg.inai.hackathon.dto.ChatConversationDto;
import kg.inai.hackathon.dto.ChatMessageDto;
import kg.inai.hackathon.entity.*;
import kg.inai.hackathon.entity.enums.Role;
import kg.inai.hackathon.entity.enums.TeamStatus;
import kg.inai.hackathon.entity.enums.TicketStatus;
import kg.inai.hackathon.repository.*;
import kg.inai.hackathon.util.TimeUtils;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.stream.Collectors;

@Service
public class ChatService {

    public static final String CHANNEL_GENERAL = "GENERAL";

    private final ChatMessageRepository chatMessageRepository;
    private final TeamCommentRepository teamCommentRepository;
    private final SupportTicketRepository supportTicketRepository;
    private final SupportMessageRepository supportMessageRepository;
    private final TeamRepository teamRepository;
    private final TeamMemberRepository teamMemberRepository;
    private final MentorAssignmentRepository mentorAssignmentRepository;
    private final NotificationService notificationService;
    private final AuditService auditService;
    private final RateLimiterService rateLimiterService;

    public ChatService(ChatMessageRepository chatMessageRepository,
                       TeamCommentRepository teamCommentRepository,
                       SupportTicketRepository supportTicketRepository,
                       SupportMessageRepository supportMessageRepository,
                       TeamRepository teamRepository,
                       TeamMemberRepository teamMemberRepository,
                       MentorAssignmentRepository mentorAssignmentRepository,
                       NotificationService notificationService,
                       AuditService auditService,
                       RateLimiterService rateLimiterService) {
        this.chatMessageRepository = chatMessageRepository;
        this.teamCommentRepository = teamCommentRepository;
        this.supportTicketRepository = supportTicketRepository;
        this.supportMessageRepository = supportMessageRepository;
        this.teamRepository = teamRepository;
        this.teamMemberRepository = teamMemberRepository;
        this.mentorAssignmentRepository = mentorAssignmentRepository;
        this.notificationService = notificationService;
        this.auditService = auditService;
        this.rateLimiterService = rateLimiterService;
    }

    public boolean isAdmin(User user) {
        return user != null && user.getRoles().stream().anyMatch(r -> r.getRole() == Role.ADMIN);
    }

    // -------------------------------------------------------------------------
    // 1. General in-app chat
    // -------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public List<ChatMessageDto> getGeneralMessages(User viewer) {
        List<ChatMessage> recent = new ArrayList<>(chatMessageRepository.findTop100ByChannelOrderByCreatedAtDesc(CHANNEL_GENERAL));
        Collections.reverse(recent);
        boolean admin = isAdmin(viewer);
        return recent.stream()
                .map(msg -> toGeneralDto(msg, viewer, admin))
                .toList();
    }

    public long getGeneralMessageCount() {
        return chatMessageRepository.countByChannel(CHANNEL_GENERAL);
    }

    public String getGeneralLastPreview() {
        return chatMessageRepository.findTopByChannelOrderByCreatedAtDesc(CHANNEL_GENERAL)
                .map(m -> m.getAuthor().getFullName() + ": " + truncate(m.getBody(), 48))
                .orElse("Нет сообщений — напишите первым!");
    }

    @Transactional
    public ChatMessageDto sendGeneralMessage(User actor, String body) {
        String trimmed = validateBody(body, 1000);
        enforceRateLimit(actor);

        ChatMessage msg = new ChatMessage();
        msg.setChannel(CHANNEL_GENERAL);
        msg.setAuthor(actor);
        msg.setBody(trimmed);
        msg.setCreatedAt(Instant.now());
        msg = chatMessageRepository.save(msg);

        return toGeneralDto(msg, actor, isAdmin(actor));
    }

    @Transactional
    public void deleteGeneralMessage(User actor, Long messageId) {
        ChatMessage msg = chatMessageRepository.findById(messageId)
                .orElseThrow(() -> new IllegalArgumentException("Сообщение не найдено"));
        boolean owner = msg.getAuthor().getId().equals(actor.getId());
        if (!owner && !isAdmin(actor)) {
            throw new AccessDeniedException("Вы не можете удалить чужое сообщение");
        }
        chatMessageRepository.delete(msg);
        auditService.log(actor, "CHAT_MESSAGE_DELETE", "chat_message", messageId, msg.getBody(), null);
    }

    private ChatMessageDto toGeneralDto(ChatMessage msg, User viewer, boolean viewerIsAdmin) {
        User author = msg.getAuthor();
        boolean mine = viewer != null && author.getId().equals(viewer.getId());
        RoleInfo roleInfo = resolveGlobalRole(author);
        return new ChatMessageDto(
                msg.getId(),
                author.getId(),
                author.getFullName(),
                initials(author.getFullName()),
                roleInfo.label(),
                roleInfo.css(),
                msg.getBody(),
                TimeUtils.formatBishkek(msg.getCreatedAt()),
                mine,
                mine || viewerIsAdmin
        );
    }

    // -------------------------------------------------------------------------
    // 2. Mentor <-> Team chat (separated from administration support)
    // -------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public List<ChatConversationDto> getMentorConversations(User actor) {
        Map<Long, Team> teamsMap = new LinkedHashMap<>();
        if (isAdmin(actor)) {
            for (Team t : teamRepository.findAll()) {
                teamsMap.put(t.getId(), t);
            }
        } else {
            for (TeamMember tm : teamMemberRepository.findByUserId(actor.getId())) {
                teamsMap.put(tm.getTeam().getId(), tm.getTeam());
            }
            for (MentorAssignment ma : mentorAssignmentRepository.findByMentorIdAndActiveTrue(actor.getId())) {
                teamsMap.put(ma.getTeam().getId(), ma.getTeam());
            }
        }

        record TeamWithSortTime(ChatConversationDto dto, Instant sortTime) {}
        List<TeamWithSortTime> items = new ArrayList<>();

        for (Team team : teamsMap.values()) {
            List<MentorAssignment> mentors = mentorAssignmentRepository.findByTeamIdAndActiveTrue(team.getId());
            String blockPrefix = (team.getMentorBlock() != null && !team.getMentorBlock().isBlank())
                    ? team.getMentorBlock() + " · "
                    : "";
            String mentorNames = blockPrefix + (mentors.isEmpty()
                    ? "Ментор ещё не назначен"
                    : "Ментор: " + mentors.stream().map(m -> m.getMentor().getFullName()).collect(Collectors.joining(", ")));

            Optional<TeamComment> latestOpt = teamCommentRepository.findTopByTeamIdOrderByCreatedAtDesc(team.getId());
            long count = teamCommentRepository.countByTeamId(team.getId());
            Instant sortTime = latestOpt.map(TeamComment::getCreatedAt).orElse(team.getCreatedAt());
            String preview = latestOpt
                    .map(c -> c.getAuthor().getFullName() + ": " + truncate(c.getBody(), 44))
                    .orElse("Сообщений пока нет");

            ChatConversationDto dto = new ChatConversationDto(
                    team.getId(),
                    team.getName(),
                    mentorNames,
                    team.getStatus().getLabel(),
                    teamStatusCss(team.getStatus()),
                    preview,
                    TimeUtils.formatBishkek(sortTime),
                    count
            );
            items.add(new TeamWithSortTime(dto, sortTime));
        }

        items.sort(Comparator.comparing(TeamWithSortTime::sortTime).reversed());
        return items.stream().map(TeamWithSortTime::dto).toList();
    }

    @Transactional(readOnly = true)
    public Team getAccessibleTeam(User actor, Long teamId) {
        Team team = teamRepository.findById(teamId)
                .orElseThrow(() -> new IllegalArgumentException("Команда не найдена"));
        if (isAdmin(actor)
                || teamMemberRepository.existsByTeamIdAndUserId(teamId, actor.getId())
                || mentorAssignmentRepository.existsByTeamIdAndMentorIdAndActiveTrue(teamId, actor.getId())) {
            return team;
        }
        throw new AccessDeniedException("У вас нет доступа к чату этой команды");
    }

    @Transactional(readOnly = true)
    public List<ChatMessageDto> getTeamMessages(User viewer, Long teamId) {
        Team team = getAccessibleTeam(viewer, teamId);
        Set<Long> assignedMentorIds = mentorAssignmentRepository.findByTeamIdAndActiveTrue(teamId).stream()
                .map(ma -> ma.getMentor().getId())
                .collect(Collectors.toSet());

        return teamCommentRepository.findByTeamIdOrderByCreatedAtAsc(teamId).stream()
                .map(c -> toTeamCommentDto(c, team, assignedMentorIds, viewer))
                .toList();
    }

    @Transactional
    public ChatMessageDto sendTeamMessage(User actor, Long teamId, String body) {
        Team team = getAccessibleTeam(actor, teamId);
        if (team.getHackathon().isResultsPublished()) {
            throw new IllegalStateException("Чат с ментором закрыт после публикации результатов");
        }
        String trimmed = validateBody(body, 1000);
        enforceRateLimit(actor);

        TeamComment tc = new TeamComment();
        tc.setTeam(team);
        tc.setAuthor(actor);
        tc.setBody(trimmed);
        tc.setCreatedAt(Instant.now());
        tc = teamCommentRepository.save(tc);

        auditService.log(actor, "TEAM_COMMENT", "team", teamId, null, trimmed);

        boolean isTeamMember = teamMemberRepository.existsByTeamIdAndUserId(teamId, actor.getId());
        List<MentorAssignment> assignments = mentorAssignmentRepository.findByTeamIdAndActiveTrue(teamId);
        String preview = truncate(trimmed, 120);
        if (isTeamMember) {
            for (MentorAssignment ma : assignments) {
                if (!ma.getMentor().getId().equals(actor.getId())) {
                    notificationService.notify(ma.getMentor(), "TEAM_CHAT",
                            "Новое сообщение от команды «" + team.getName() + "»",
                            actor.getFullName() + ": " + preview);
                }
            }
        } else {
            for (TeamMember tm : teamMemberRepository.findByTeamId(teamId)) {
                if (!tm.getUser().getId().equals(actor.getId())) {
                    notificationService.notify(tm.getUser(), "MENTOR_CHAT",
                            "Новое сообщение от ментора («" + team.getName() + "»)",
                            actor.getFullName() + ": " + preview);
                }
            }
        }

        Set<Long> assignedMentorIds = assignments.stream()
                .map(ma -> ma.getMentor().getId())
                .collect(Collectors.toSet());
        return toTeamCommentDto(tc, team, assignedMentorIds, actor);
    }

    private ChatMessageDto toTeamCommentDto(TeamComment comment, Team team, Set<Long> assignedMentorIds, User viewer) {
        User author = comment.getAuthor();
        boolean mine = viewer != null && author.getId().equals(viewer.getId());
        RoleInfo roleInfo = resolveTeamRole(author, team, assignedMentorIds);
        return new ChatMessageDto(
                comment.getId(),
                author.getId(),
                author.getFullName(),
                initials(author.getFullName()),
                roleInfo.label(),
                roleInfo.css(),
                comment.getBody(),
                TimeUtils.formatBishkek(comment.getCreatedAt()),
                mine,
                false
        );
    }

    // -------------------------------------------------------------------------
    // 3. Administration support chat
    // -------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public List<ChatConversationDto> getSupportConversations(User actor, String statusFilter) {
        List<SupportTicket> tickets = isAdmin(actor)
                ? supportTicketRepository.findAllByOrderByCreatedAtDesc()
                : supportTicketRepository.findByUserIdOrderByCreatedAtDesc(actor.getId());

        if (statusFilter != null && !statusFilter.isBlank()) {
            tickets = tickets.stream()
                    .filter(t -> t.getStatus() != null && t.getStatus().name().equalsIgnoreCase(statusFilter.trim()))
                    .toList();
        }

        List<ChatConversationDto> result = new ArrayList<>();
        for (SupportTicket ticket : tickets) {
            Optional<SupportMessage> latestMsg = supportMessageRepository.findTopByTicketIdOrderByCreatedAtDesc(ticket.getId());
            long extraCount = supportMessageRepository.countByTicketId(ticket.getId());
            boolean hasLegacyReply = extraCount == 0 && ticket.getReply() != null && !ticket.getReply().isBlank();
            long msgCount = 1 + extraCount + (hasLegacyReply ? 1 : 0);

            String preview = latestMsg
                    .map(m -> (m.isFromAdmin() ? "Администрация: " : "") + truncate(m.getBody(), 44))
                    .orElseGet(() -> hasLegacyReply
                            ? "Администрация: " + truncate(ticket.getReply(), 44)
                            : truncate(ticket.getBody(), 48));
            Instant lastTime = latestMsg.map(SupportMessage::getCreatedAt).orElse(ticket.getCreatedAt());

            String subtitle = isAdmin(actor)
                    ? (ticket.getUser() != null ? ticket.getUser().getFullName() + " · " : "") + safeEmail(ticket)
                    : (ticket.getAssignedTo() != null
                        ? "Ответственный: " + ticket.getAssignedTo().getFullName()
                        : "Обращение #" + ticket.getId());

            result.add(new ChatConversationDto(
                    ticket.getId(),
                    "#" + ticket.getId() + " " + ticket.getSubject(),
                    subtitle,
                    ticketStatusLabel(ticket.getStatus()),
                    ticketStatusCss(ticket.getStatus()),
                    preview,
                    TimeUtils.formatBishkek(lastTime),
                    msgCount
            ));
        }
        return result;
    }

    @Transactional(readOnly = true)
    public SupportTicket getAccessibleTicket(User actor, Long ticketId) {
        SupportTicket ticket = supportTicketRepository.findById(ticketId)
                .orElseThrow(() -> new IllegalArgumentException("Обращение не найдено"));
        if (isAdmin(actor)) {
            return ticket;
        }
        if (ticket.getUser() != null && ticket.getUser().getId().equals(actor.getId())) {
            return ticket;
        }
        throw new AccessDeniedException("У вас нет доступа к этому обращению");
    }

    @Transactional(readOnly = true)
    public List<ChatMessageDto> getSupportMessages(User viewer, Long ticketId) {
        SupportTicket ticket = getAccessibleTicket(viewer, ticketId);
        List<ChatMessageDto> messages = new ArrayList<>();

        User author = ticket.getUser();
        String initialName = author != null ? author.getFullName() : safeEmail(ticket);
        RoleInfo initialRole = author != null ? resolveGlobalRole(author) : new RoleInfo("Гость", "user");
        boolean initialMine = author != null && viewer != null && author.getId().equals(viewer.getId());

        messages.add(new ChatMessageDto(
                -ticket.getId(),
                author != null ? author.getId() : null,
                initialName,
                initials(initialName),
                initialRole.label(),
                initialRole.css(),
                ticket.getBody(),
                TimeUtils.formatBishkek(ticket.getCreatedAt()),
                initialMine,
                false
        ));

        List<SupportMessage> thread = supportMessageRepository.findByTicketIdOrderByCreatedAtAsc(ticketId);
        if (thread.isEmpty() && ticket.getReply() != null && !ticket.getReply().isBlank()) {
            User adminAuthor = ticket.getAssignedTo();
            String adminName = adminAuthor != null ? adminAuthor.getFullName() : "Администрация";
            boolean replyMine = adminAuthor != null && viewer != null && adminAuthor.getId().equals(viewer.getId());
            messages.add(new ChatMessageDto(
                    0L,
                    adminAuthor != null ? adminAuthor.getId() : null,
                    adminName,
                    initials(adminName),
                    "Администрация",
                    "admin",
                    ticket.getReply(),
                    TimeUtils.formatBishkek(ticket.getClosedAt() != null ? ticket.getClosedAt() : ticket.getCreatedAt()),
                    replyMine,
                    false
            ));
        } else {
            for (SupportMessage m : thread) {
                User msgAuthor = m.getAuthor();
                String authorName = msgAuthor != null
                        ? msgAuthor.getFullName()
                        : (m.isFromAdmin() ? "Администрация" : safeEmail(ticket));
                RoleInfo roleInfo = m.isFromAdmin()
                        ? new RoleInfo("Администрация", "admin")
                        : (msgAuthor != null ? resolveGlobalRole(msgAuthor) : new RoleInfo("Участник", "user"));
                boolean mine = msgAuthor != null && viewer != null && msgAuthor.getId().equals(viewer.getId());
                messages.add(new ChatMessageDto(
                        m.getId(),
                        msgAuthor != null ? msgAuthor.getId() : null,
                        authorName,
                        initials(authorName),
                        roleInfo.label(),
                        roleInfo.css(),
                        m.getBody(),
                        TimeUtils.formatBishkek(m.getCreatedAt()),
                        mine,
                        false
                ));
            }
        }
        return messages;
    }

    @Transactional
    public SupportTicket createSupportTicket(User actor, String subject, String body) {
        if (subject == null || subject.isBlank()) {
            throw new IllegalArgumentException("Укажите тему обращения");
        }
        String cleanSubject = subject.trim();
        if (cleanSubject.length() > 200) {
            throw new IllegalArgumentException("Тема не должна превышать 200 символов");
        }
        String cleanBody = validateBody(body, 2000);
        enforceRateLimit(actor);

        SupportTicket ticket = new SupportTicket();
        ticket.setUser(actor);
        ticket.setContactEmail(actor.getEmail());
        ticket.setSubject(cleanSubject);
        ticket.setBody(cleanBody);
        ticket.setStatus(TicketStatus.NEW);
        ticket.setCreatedAt(Instant.now());
        ticket = supportTicketRepository.save(ticket);

        auditService.log(actor, "SUPPORT_CREATE", "ticket", ticket.getId(), null, cleanSubject);
        return ticket;
    }

    @Transactional
    public ChatMessageDto sendSupportMessage(User actor, Long ticketId, String body, TicketStatus requestedStatus) {
        SupportTicket ticket = getAccessibleTicket(actor, ticketId);
        boolean admin = isAdmin(actor);

        if (ticket.getStatus() == TicketStatus.CLOSED && !admin) {
            throw new IllegalStateException("Обращение закрыто. Создайте новое обращение.");
        }

        String trimmed = validateBody(body, 2000);
        enforceRateLimit(actor);

        SupportMessage msg = new SupportMessage();
        msg.setTicket(ticket);
        msg.setAuthor(actor);
        msg.setFromAdmin(admin);
        msg.setBody(trimmed);
        msg.setCreatedAt(Instant.now());
        msg = supportMessageRepository.save(msg);

        if (admin) {
            TicketStatus nextStatus = requestedStatus != null
                    ? requestedStatus
                    : (ticket.getStatus() == TicketStatus.NEW ? TicketStatus.IN_PROGRESS : ticket.getStatus());
            ticket.setReply(trimmed);
            ticket.setAssignedTo(actor);
            ticket.setStatus(nextStatus);
            ticket.setClosedAt(nextStatus == TicketStatus.CLOSED ? Instant.now() : null);
            supportTicketRepository.save(ticket);

            if (ticket.getUser() != null) {
                notificationService.notify(ticket.getUser(), "SUPPORT_REPLY",
                        "Ответ администрации по обращению #" + ticket.getId() + ": " + ticket.getSubject(),
                        truncate(trimmed, 200));
            }
            auditService.log(actor, "SUPPORT_REPLY", "ticket", ticketId, null, nextStatus.name());
        } else {
            if (ticket.getAssignedTo() != null && !ticket.getAssignedTo().getId().equals(actor.getId())) {
                notificationService.notify(ticket.getAssignedTo(), "SUPPORT_MESSAGE",
                        "Новое сообщение по обращению #" + ticket.getId(),
                        actor.getFullName() + ": " + truncate(trimmed, 150));
            }
            auditService.log(actor, "SUPPORT_MESSAGE", "ticket", ticketId, null, truncate(trimmed, 120));
        }

        RoleInfo roleInfo = admin ? new RoleInfo("Администрация", "admin") : resolveGlobalRole(actor);
        return new ChatMessageDto(
                msg.getId(),
                actor.getId(),
                actor.getFullName(),
                initials(actor.getFullName()),
                roleInfo.label(),
                roleInfo.css(),
                msg.getBody(),
                TimeUtils.formatBishkek(msg.getCreatedAt()),
                true,
                false
        );
    }

    public String ticketStatusLabel(TicketStatus status) {
        if (status == null) return "Новое";
        return switch (status) {
            case NEW -> "Новое";
            case IN_PROGRESS -> "В работе";
            case CLOSED -> "Закрыто";
        };
    }

    public String ticketStatusCss(TicketStatus status) {
        if (status == null) return "danger";
        return switch (status) {
            case NEW -> "danger";
            case IN_PROGRESS -> "warning";
            case CLOSED -> "muted";
        };
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private String validateBody(String body, int maxLength) {
        if (body == null || body.isBlank()) {
            throw new IllegalArgumentException("Сообщение не может быть пустым");
        }
        String trimmed = body.trim();
        if (trimmed.length() > maxLength) {
            throw new IllegalArgumentException("Сообщение не должно превышать " + maxLength + " символов");
        }
        return trimmed;
    }

    private void enforceRateLimit(User actor) {
        if (!rateLimiterService.tryAcquire("chat:" + actor.getId(), 30, Duration.ofMinutes(1))) {
            throw new IllegalStateException("Слишком частая отправка сообщений. Подождите минуту.");
        }
    }

    private String teamStatusCss(TeamStatus status) {
        if (status == null) return "muted";
        return switch (status) {
            case APPROVED, SCORED, WINNER -> "success";
            case IN_REVIEW, SUBMITTED, REWORK -> "warning";
            case REJECTED -> "danger";
            case DRAFT -> "muted";
        };
    }

    private RoleInfo resolveGlobalRole(User user) {
        if (user == null) return new RoleInfo("Участник", "user");
        Set<Role> roles = user.getRoles().stream().map(UserRole::getRole).collect(Collectors.toSet());
        if (roles.contains(Role.ADMIN)) return new RoleInfo("Админ", "admin");
        if (roles.contains(Role.MENTOR)) return new RoleInfo("Ментор", "mentor");
        if (roles.contains(Role.JURY)) return new RoleInfo("Жюри", "jury");
        return new RoleInfo("Участник", "user");
    }

    private RoleInfo resolveTeamRole(User author, Team team, Set<Long> assignedMentorIds) {
        if (isAdmin(author)) return new RoleInfo("Админ", "admin");
        boolean isMentor = assignedMentorIds.contains(author.getId())
                || author.getRoles().stream().anyMatch(r -> r.getRole() == Role.MENTOR);
        if (isMentor) return new RoleInfo("Ментор", "mentor");
        if (team.getTeamlead() != null && team.getTeamlead().getId().equals(author.getId())) {
            return new RoleInfo("Тимлид", "lead");
        }
        return new RoleInfo("Участник", "user");
    }

    private String initials(String fullName) {
        if (fullName == null || fullName.isBlank()) return "?";
        String[] parts = fullName.trim().split("\\s+");
        if (parts.length == 1) {
            return parts[0].substring(0, Math.min(2, parts[0].length())).toUpperCase(Locale.ROOT);
        }
        return (parts[0].substring(0, 1) + parts[1].substring(0, 1)).toUpperCase(Locale.ROOT);
    }

    private String truncate(String text, int max) {
        if (text == null) return "";
        String clean = text.replaceAll("\\s+", " ").trim();
        return clean.length() <= max ? clean : clean.substring(0, max - 1) + "…";
    }

    private String safeEmail(SupportTicket ticket) {
        return ticket.getContactEmail() != null ? ticket.getContactEmail() : "guest";
    }

    private record RoleInfo(String label, String css) {}
}
