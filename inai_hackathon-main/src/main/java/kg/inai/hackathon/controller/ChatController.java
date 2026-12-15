package kg.inai.hackathon.controller;

import kg.inai.hackathon.dto.ChatConversationDto;
import kg.inai.hackathon.dto.ChatMessageDto;
import kg.inai.hackathon.entity.MentorAssignment;
import kg.inai.hackathon.entity.SupportTicket;
import kg.inai.hackathon.entity.Team;
import kg.inai.hackathon.entity.User;
import kg.inai.hackathon.entity.enums.TicketStatus;
import kg.inai.hackathon.repository.MentorAssignmentRepository;
import kg.inai.hackathon.repository.TeamMemberRepository;
import kg.inai.hackathon.repository.UserRepository;
import kg.inai.hackathon.security.CustomUserDetailsService;
import kg.inai.hackathon.service.ChatService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Controller
public class ChatController {

    private final ChatService chatService;
    private final UserRepository userRepository;
    private final MentorAssignmentRepository mentorAssignmentRepository;
    private final TeamMemberRepository teamMemberRepository;

    public ChatController(ChatService chatService,
                          UserRepository userRepository,
                          MentorAssignmentRepository mentorAssignmentRepository,
                          TeamMemberRepository teamMemberRepository) {
        this.chatService = chatService;
        this.userRepository = userRepository;
        this.mentorAssignmentRepository = mentorAssignmentRepository;
        this.teamMemberRepository = teamMemberRepository;
    }

    private User getActor(Authentication auth) {
        CustomUserDetailsService.CustomUserPrincipal p =
                (CustomUserDetailsService.CustomUserPrincipal) auth.getPrincipal();
        return userRepository.findById(p.getUser().getId()).orElse(p.getUser());
    }

    private String normalizeTab(String tab) {
        if ("mentor".equalsIgnoreCase(tab)) return "mentor";
        if ("support".equalsIgnoreCase(tab)) return "support";
        return "general";
    }

    @GetMapping("/chat")
    public String chatPage(@RequestParam(defaultValue = "general") String tab,
                           @RequestParam(required = false) Long teamId,
                           @RequestParam(required = false) Long ticketId,
                           @RequestParam(required = false) String status,
                           Authentication auth,
                           Model model) {
        User actor = getActor(auth);
        String activeTab = normalizeTab(tab);
        boolean isAdmin = chatService.isAdmin(actor);

        List<ChatConversationDto> mentorConversations = chatService.getMentorConversations(actor);
        List<ChatConversationDto> supportConversations = chatService.getSupportConversations(actor, status);

        model.addAttribute("activeTab", activeTab);
        model.addAttribute("isAdmin", isAdmin);
        model.addAttribute("generalCount", chatService.getGeneralMessageCount());
        model.addAttribute("generalLastPreview", chatService.getGeneralLastPreview());
        model.addAttribute("mentorConversations", mentorConversations);
        model.addAttribute("supportConversations", supportConversations);
        model.addAttribute("supportStatusFilter", status);
        model.addAttribute("ticketStatuses", TicketStatus.values());

        if ("general".equals(activeTab)) {
            model.addAttribute("messages", chatService.getGeneralMessages(actor));
        } else if ("mentor".equals(activeTab)) {
            Long selectedTeamId = teamId;
            if (selectedTeamId == null && !mentorConversations.isEmpty()) {
                selectedTeamId = mentorConversations.get(0).id();
            }
            if (selectedTeamId != null) {
                Team activeTeam = chatService.getAccessibleTeam(actor, selectedTeamId);
                String mentorsText = mentorAssignmentRepository.findByTeamIdAndActiveTrue(selectedTeamId).stream()
                        .map(ma -> ma.getMentor().getFullName())
                        .collect(Collectors.joining(", "));
                boolean isActiveTeamMember = teamMemberRepository.existsByTeamIdAndUserId(selectedTeamId, actor.getId());
                boolean isActiveTeamMentor = mentorAssignmentRepository.existsByTeamIdAndMentorIdAndActiveTrue(selectedTeamId, actor.getId());
                model.addAttribute("activeTeam", activeTeam);
                model.addAttribute("isActiveTeamMember", isActiveTeamMember);
                model.addAttribute("isActiveTeamMentor", isActiveTeamMentor);
                model.addAttribute("activeTeamMentors", mentorsText.isEmpty() ? "Ментор пока не назначен" : mentorsText);
                model.addAttribute("messages", chatService.getTeamMessages(actor, selectedTeamId));
                model.addAttribute("teamChatClosed", activeTeam.getHackathon().isResultsPublished());
            } else {
                model.addAttribute("messages", List.of());
            }
        } else if ("support".equals(activeTab)) {
            Long selectedTicketId = ticketId;
            if (selectedTicketId == null && !supportConversations.isEmpty()) {
                selectedTicketId = supportConversations.get(0).id();
            }
            if (selectedTicketId != null) {
                SupportTicket activeTicket = chatService.getAccessibleTicket(actor, selectedTicketId);
                model.addAttribute("activeTicket", activeTicket);
                model.addAttribute("activeTicketStatusLabel", chatService.ticketStatusLabel(activeTicket.getStatus()));
                model.addAttribute("activeTicketStatusCss", chatService.ticketStatusCss(activeTicket.getStatus()));
                model.addAttribute("messages", chatService.getSupportMessages(actor, selectedTicketId));
                model.addAttribute("ticketClosed", activeTicket.getStatus() == TicketStatus.CLOSED && !isAdmin);
            } else {
                model.addAttribute("messages", List.of());
            }
        }

        return "chat/index";
    }

    @PostMapping("/chat/support/new")
    public String createSupportTicketFromChat(@RequestParam String subject,
                                              @RequestParam String body,
                                              Authentication auth,
                                              RedirectAttributes ra) {
        User actor = getActor(auth);
        try {
            SupportTicket ticket = chatService.createSupportTicket(actor, subject, body);
            ra.addFlashAttribute("success", "Обращение #" + ticket.getId() + " создано");
            return "redirect:/chat?tab=support&ticketId=" + ticket.getId();
        } catch (Exception ex) {
            ra.addFlashAttribute("error", ex.getMessage());
            return "redirect:/chat?tab=support";
        }
    }

    @GetMapping(value = "/api/chat/messages", produces = "application/json;charset=UTF-8")
    @ResponseBody
    public ResponseEntity<?> getMessagesApi(@RequestParam(defaultValue = "general") String tab,
                                            @RequestParam(required = false) Long teamId,
                                            @RequestParam(required = false) Long ticketId,
                                            Authentication auth) {
        User actor = getActor(auth);
        String activeTab = normalizeTab(tab);
        try {
            Map<String, Object> resp = new LinkedHashMap<>();
            if ("general".equals(activeTab)) {
                resp.put("messages", chatService.getGeneralMessages(actor));
                resp.put("closed", false);
            } else if ("mentor".equals(activeTab)) {
                if (teamId == null) {
                    return ResponseEntity.badRequest().body(Map.of("error", "Команда не выбрана"));
                }
                Team team = chatService.getAccessibleTeam(actor, teamId);
                resp.put("messages", chatService.getTeamMessages(actor, teamId));
                resp.put("closed", team.getHackathon().isResultsPublished());
            } else {
                if (ticketId == null) {
                    return ResponseEntity.badRequest().body(Map.of("error", "Обращение не выбрано"));
                }
                SupportTicket ticket = chatService.getAccessibleTicket(actor, ticketId);
                resp.put("messages", chatService.getSupportMessages(actor, ticketId));
                resp.put("statusName", ticket.getStatus().name());
                resp.put("statusLabel", chatService.ticketStatusLabel(ticket.getStatus()));
                resp.put("closed", ticket.getStatus() == TicketStatus.CLOSED && !chatService.isAdmin(actor));
            }
            return ResponseEntity.ok(resp);
        } catch (AccessDeniedException ex) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("error", ex.getMessage()));
        } catch (IllegalArgumentException | IllegalStateException ex) {
            return ResponseEntity.badRequest().body(Map.of("error", ex.getMessage()));
        }
    }

    @PostMapping(value = "/api/chat/general", produces = "application/json;charset=UTF-8")
    @ResponseBody
    public ResponseEntity<?> sendGeneralApi(@RequestBody Map<String, String> payload, Authentication auth) {
        User actor = getActor(auth);
        try {
            ChatMessageDto dto = chatService.sendGeneralMessage(actor, payload != null ? payload.get("body") : null);
            return ResponseEntity.ok(dto);
        } catch (AccessDeniedException ex) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("error", ex.getMessage()));
        } catch (IllegalArgumentException | IllegalStateException ex) {
            return ResponseEntity.badRequest().body(Map.of("error", ex.getMessage()));
        }
    }

    @DeleteMapping(value = "/api/chat/general/{messageId}", produces = "application/json;charset=UTF-8")
    @ResponseBody
    public ResponseEntity<?> deleteGeneralApi(@PathVariable Long messageId, Authentication auth) {
        User actor = getActor(auth);
        try {
            chatService.deleteGeneralMessage(actor, messageId);
            return ResponseEntity.ok(Map.of("deleted", true));
        } catch (AccessDeniedException ex) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("error", ex.getMessage()));
        } catch (IllegalArgumentException | IllegalStateException ex) {
            return ResponseEntity.badRequest().body(Map.of("error", ex.getMessage()));
        }
    }

    @PostMapping(value = "/api/chat/mentor/{teamId}", produces = "application/json;charset=UTF-8")
    @ResponseBody
    public ResponseEntity<?> sendMentorApi(@PathVariable Long teamId,
                                           @RequestBody Map<String, String> payload,
                                           Authentication auth) {
        User actor = getActor(auth);
        try {
            ChatMessageDto dto = chatService.sendTeamMessage(actor, teamId, payload != null ? payload.get("body") : null);
            return ResponseEntity.ok(dto);
        } catch (AccessDeniedException ex) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("error", ex.getMessage()));
        } catch (IllegalArgumentException | IllegalStateException ex) {
            return ResponseEntity.badRequest().body(Map.of("error", ex.getMessage()));
        }
    }

    @PostMapping(value = "/api/chat/support/{ticketId}", produces = "application/json;charset=UTF-8")
    @ResponseBody
    public ResponseEntity<?> sendSupportApi(@PathVariable Long ticketId,
                                            @RequestBody Map<String, String> payload,
                                            Authentication auth) {
        User actor = getActor(auth);
        try {
            TicketStatus requestedStatus = null;
            if (payload != null && payload.get("status") != null && !payload.get("status").isBlank()) {
                requestedStatus = TicketStatus.valueOf(payload.get("status").trim());
            }
            ChatMessageDto dto = chatService.sendSupportMessage(
                    actor,
                    ticketId,
                    payload != null ? payload.get("body") : null,
                    requestedStatus
            );
            SupportTicket updated = chatService.getAccessibleTicket(actor, ticketId);
            Map<String, Object> resp = new LinkedHashMap<>();
            resp.put("message", dto);
            resp.put("statusName", updated.getStatus().name());
            resp.put("statusLabel", chatService.ticketStatusLabel(updated.getStatus()));
            resp.put("closed", updated.getStatus() == TicketStatus.CLOSED && !chatService.isAdmin(actor));
            return ResponseEntity.ok(resp);
        } catch (AccessDeniedException ex) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("error", ex.getMessage()));
        } catch (IllegalArgumentException | IllegalStateException ex) {
            return ResponseEntity.badRequest().body(Map.of("error", ex.getMessage()));
        }
    }
}
