package kg.inai.hackathon.controller;

import kg.inai.hackathon.entity.*;
import kg.inai.hackathon.entity.enums.Decision;
import kg.inai.hackathon.entity.enums.Role;
import kg.inai.hackathon.entity.enums.TeamStatus;
import kg.inai.hackathon.repository.*;
import kg.inai.hackathon.security.CustomUserDetailsService;
import kg.inai.hackathon.service.MentorService;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.time.Instant;
import java.util.*;

@Controller
@RequestMapping("/mentor")
public class MentorController {

    private final MentorService mentorService;
    private final UserRepository userRepository;
    private final TeamMemberRepository teamMemberRepository;
    private final SubmissionRepository submissionRepository;
    private final MentorDecisionRepository mentorDecisionRepository;
    private final TeamCommentRepository teamCommentRepository;
    private final UserRoleRepository userRoleRepository;

    public MentorController(MentorService mentorService,
                            UserRepository userRepository,
                            TeamMemberRepository teamMemberRepository,
                            SubmissionRepository submissionRepository,
                            MentorDecisionRepository mentorDecisionRepository,
                            TeamCommentRepository teamCommentRepository,
                            UserRoleRepository userRoleRepository) {
        this.mentorService = mentorService;
        this.userRepository = userRepository;
        this.teamMemberRepository = teamMemberRepository;
        this.submissionRepository = submissionRepository;
        this.mentorDecisionRepository = mentorDecisionRepository;
        this.teamCommentRepository = teamCommentRepository;
        this.userRoleRepository = userRoleRepository;
    }

    private User getMentor(Authentication auth) {
        CustomUserDetailsService.CustomUserPrincipal p =
                (CustomUserDetailsService.CustomUserPrincipal) auth.getPrincipal();
        return userRepository.findById(p.getUser().getId()).orElse(p.getUser());
    }

    @GetMapping("/room")
    public String room(@RequestParam(defaultValue = "unreviewed") String filter,
                       @RequestParam(defaultValue = "time") String sort,
                       Authentication auth,
                       Model model) {
        User mentor = getMentor(auth);
        List<Team> allAssigned = mentorService.getMentorRoomTeams(mentor.getId());

        long total = allAssigned.size();
        long reviewed = allAssigned.stream()
                .filter(t -> t.getStatus() == TeamStatus.APPROVED || t.getStatus() == TeamStatus.REJECTED
                        || t.getStatus() == TeamStatus.SCORED || t.getStatus() == TeamStatus.WINNER)
                .count();
        long remaining = total - reviewed;

        List<Team> filtered = allAssigned.stream().filter(t -> switch (filter) {
            case "unreviewed" -> t.getStatus() == TeamStatus.IN_REVIEW
                    || t.getStatus() == TeamStatus.SUBMITTED
                    || t.getStatus() == TeamStatus.DRAFT;
            case "DRAFT" -> t.getStatus() == TeamStatus.DRAFT;
            case "APPROVED" -> t.getStatus().isAtLeastApproved();
            case "REJECTED" -> t.getStatus() == TeamStatus.REJECTED;
            case "REWORK" -> t.getStatus() == TeamStatus.REWORK;
            default -> true;
        }).toList();

        List<Team> sorted = new ArrayList<>(filtered);
        if ("name".equals(sort)) {
            sorted.sort(Comparator.comparing(Team::getName, String.CASE_INSENSITIVE_ORDER));
        } else {
            sorted.sort(Comparator.comparing(t -> {
                List<Submission> subs = t.getSubmissions();
                return subs.isEmpty() ? t.getCreatedAt() : subs.get(0).getSubmittedAt();
            }));
        }

        Hackathon hackathon = allAssigned.isEmpty() ? null : allAssigned.get(0).getHackathon();
        if (hackathon == null) {
            hackathon = userRoleRepository.findByUserId(mentor.getId()).stream()
                    .filter(r -> r.getRole() == Role.MENTOR && r.getHackathon() != null)
                    .map(UserRole::getHackathon)
                    .findFirst().orElse(null);
        }

        model.addAttribute("teams", sorted);
        model.addAttribute("filter", filter);
        model.addAttribute("sort", sort);
        model.addAttribute("totalCount", total);
        model.addAttribute("reviewedCount", reviewed);
        model.addAttribute("remainingCount", remaining);
        model.addAttribute("hackathon", hackathon);
        model.addAttribute("deadlinePassed", hackathon != null && Instant.now().isAfter(hackathon.getMentorDeadline()));
        return "mentor/room";
    }

    @GetMapping("/teams/{id}")
    public String teamCard(@PathVariable Long id, Authentication auth, Model model) {
        User mentor = getMentor(auth);
        Team team = mentorService.getAssignedTeamOrThrow(mentor.getId(), id);
        Hackathon hackathon = team.getHackathon();
        Instant now = Instant.now();

        List<Submission> submissions = submissionRepository.findByTeamIdOrderByVersionDesc(id);
        model.addAttribute("team", team);
        model.addAttribute("members", teamMemberRepository.findByTeamId(id));
        model.addAttribute("submissions", submissions);
        model.addAttribute("latestSubmission", submissions.isEmpty() ? null : submissions.get(0));
        model.addAttribute("decisions", mentorDecisionRepository.findByTeamIdOrderByDecidedAtDesc(id));
        model.addAttribute("comments", teamCommentRepository.findByTeamIdOrderByCreatedAtAsc(id));
        model.addAttribute("checklistLines", hackathon.getChecklistLines());
        model.addAttribute("mentorDeadlinePassed", now.isAfter(hackathon.getMentorDeadline()));
        model.addAttribute("submitDeadlinePassed", now.isAfter(hackathon.getSubmitDeadline()));
        return "mentor/team_card";
    }

    @PostMapping("/teams/{id}/decision")
    public String makeDecision(@PathVariable Long id,
                               @RequestParam Decision decision,
                               @RequestParam(required = false) String comment,
                               @RequestParam(value = "checks", required = false) List<String> checks,
                               Authentication auth,
                               RedirectAttributes ra) {
        User mentor = getMentor(auth);
        try {
            String checklistSummary = checks != null ? String.join("; ", checks) : "";
            mentorService.makeDecision(mentor, id, decision, comment, checklistSummary);
            ra.addFlashAttribute("success", "Решение «" + decision.getLabel() + "» сохранено");
        } catch (Exception ex) {
            ra.addFlashAttribute("error", ex.getMessage());
        }
        return "redirect:/mentor/teams/" + id;
    }

    @PostMapping("/teams/{id}/no-access")
    public String noAccess(@PathVariable Long id,
                           @RequestParam String whichLink,
                           Authentication auth,
                           RedirectAttributes ra) {
        User mentor = getMentor(auth);
        try {
            mentorService.reportNoLinkAccess(mentor, id, whichLink);
            ra.addFlashAttribute("success", "Уведомление о закрытой ссылке отправлено тимлиду, команда переведена на доработку");
        } catch (Exception ex) {
            ra.addFlashAttribute("error", ex.getMessage());
        }
        return "redirect:/mentor/teams/" + id;
    }

    @PostMapping("/teams/{id}/comment")
    public String addComment(@PathVariable Long id,
                             @RequestParam String body,
                             Authentication auth,
                             RedirectAttributes ra) {
        User mentor = getMentor(auth);
        try {
            mentorService.addComment(mentor, id, body, true);
            ra.addFlashAttribute("success", "Комментарий добавлен");
        } catch (Exception ex) {
            ra.addFlashAttribute("error", ex.getMessage());
        }
        return "redirect:/mentor/teams/" + id;
    }

    @GetMapping("/profile")
    public String profile(Authentication auth, Model model) {
        User mentor = getMentor(auth);
        List<UserRole> mentorRoles = userRoleRepository.findByUserId(mentor.getId()).stream()
                .filter(r -> r.getRole() == Role.MENTOR)
                .toList();
        List<MentorDecision> decisions = mentorDecisionRepository.findByMentorId(mentor.getId());
        long passed = decisions.stream().filter(d -> d.getDecision() == Decision.PASS).count();
        long rejected = decisions.stream().filter(d -> d.getDecision() == Decision.REJECT).count();
        long rework = decisions.stream().filter(d -> d.getDecision() == Decision.REWORK).count();

        model.addAttribute("mentor", mentor);
        model.addAttribute("mentorRoles", mentorRoles);
        model.addAttribute("passedCount", passed);
        model.addAttribute("rejectedCount", rejected);
        model.addAttribute("reworkCount", rework);
        return "mentor/profile";
    }
}
