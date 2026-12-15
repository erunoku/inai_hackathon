package kg.inai.hackathon.controller;

import kg.inai.hackathon.dto.TeamScoreResult;
import kg.inai.hackathon.entity.Hackathon;
import kg.inai.hackathon.entity.SupportTicket;
import kg.inai.hackathon.entity.User;
import kg.inai.hackathon.entity.enums.HackathonStatus;
import kg.inai.hackathon.repository.HackathonRepository;
import kg.inai.hackathon.repository.SupportTicketRepository;
import kg.inai.hackathon.security.CustomUserDetailsService;
import kg.inai.hackathon.service.HackathonService;
import kg.inai.hackathon.service.PlatformSettingService;
import kg.inai.hackathon.service.ScoringService;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.time.Instant;
import java.util.List;

@Controller
public class PublicController {

    private final HackathonService hackathonService;
    private final HackathonRepository hackathonRepository;
    private final ScoringService scoringService;
    private final PlatformSettingService settingService;
    private final SupportTicketRepository supportTicketRepository;

    public PublicController(HackathonService hackathonService,
                            HackathonRepository hackathonRepository,
                            ScoringService scoringService,
                            PlatformSettingService settingService,
                            SupportTicketRepository supportTicketRepository) {
        this.hackathonService = hackathonService;
        this.hackathonRepository = hackathonRepository;
        this.scoringService = scoringService;
        this.settingService = settingService;
        this.supportTicketRepository = supportTicketRepository;
    }

    @GetMapping("/")
    public String index(Model model) {
        List<Hackathon> active = hackathonService.getPublicActiveHackathons();
        model.addAttribute("activeHackathons", active);
        model.addAttribute("featuredHackathon", active.isEmpty() ? null : active.get(0));
        model.addAttribute("partnersText", settingService.get(PlatformSettingService.KEY_PARTNERS,
                "INAI.KG — Кыргызско-Германский институт прикладной информатики\nTechHub Bishkek\nHigh Technology Park KR"));
        return "public/index";
    }

    @GetMapping("/about")
    public String about(Model model) {
        model.addAttribute("aboutText", settingService.get(PlatformSettingService.KEY_ABOUT,
                "Платформа проведения хакатонов INAI.KG объединяет школьников, студентов, менторов и экспертов жюри для создания инновационных IT-проектов."));
        return "public/about";
    }

    @GetMapping("/partners")
    public String partners(Model model) {
        model.addAttribute("partnersText", settingService.get(PlatformSettingService.KEY_PARTNERS,
                "INAI.KG\nTechHub Bishkek\nПарк Высоких Технологий КР\nMegaCom Digital"));
        return "public/partners";
    }

    @GetMapping("/faq")
    public String faq(Model model) {
        model.addAttribute("faqText", settingService.get(PlatformSettingService.KEY_FAQ,
                "Кто может участвовать? — Учащиеся школ, колледжей и ВУЗов.\nКак создать команду? — Зарегистрируйтесь и нажмите «Создать команду» в личном кабинете.\nСколько человек в команде? — Обычно от 1 до 5 человек, в зависимости от условий хакатона.\nКто отправляет проект? — Отправить ссылки на видео, презентацию и проект может только тимлид команды."));
        return "public/faq";
    }

    @GetMapping("/leaderboard")
    public String leaderboard(@RequestParam(required = false) Long hackathonId,
                              @RequestParam(defaultValue = "0") int page,
                              Model model) {
        List<Hackathon> hackathons = hackathonRepository.findByStatusNotOrderByRegStartDesc(HackathonStatus.ARCHIVED)
                .stream()
                .filter(h -> h.getStatus() != HackathonStatus.DRAFT)
                .toList();
        model.addAttribute("hackathons", hackathons);

        Hackathon selected = null;
        if (hackathonId != null) {
            selected = hackathons.stream().filter(h -> h.getId().equals(hackathonId)).findFirst().orElse(null);
        } else if (!hackathons.isEmpty()) {
            selected = hackathons.stream().filter(Hackathon::isResultsPublished).findFirst().orElse(hackathons.get(0));
        }
        model.addAttribute("selectedHackathon", selected);

        if (selected != null && selected.isResultsPublished()) {
            List<TeamScoreResult> all = scoringService.calculateResults(selected.getId());
            int pageSize = 10;
            int totalPages = Math.max(1, (int) Math.ceil((double) all.size() / pageSize));
            int safePage = Math.max(0, Math.min(page, totalPages - 1));
            int from = safePage * pageSize;
            int to = Math.min(from + pageSize, all.size());
            model.addAttribute("results", all.subList(from, to));
            model.addAttribute("currentPage", safePage);
            model.addAttribute("totalPages", totalPages);
        } else {
            model.addAttribute("results", List.of());
            model.addAttribute("currentPage", 0);
            model.addAttribute("totalPages", 1);
        }
        return "public/leaderboard";
    }

    @GetMapping("/support")
    public String supportPage(Authentication authentication, Model model) {
        model.addAttribute("supportContacts", settingService.get(PlatformSettingService.KEY_SUPPORT_CONTACTS,
                "E-mail: support@hackaton.kg | Telegram: @inai_hackathon_support"));
        if (authentication != null && authentication.isAuthenticated()
                && authentication.getPrincipal() instanceof CustomUserDetailsService.CustomUserPrincipal p) {
            model.addAttribute("myTickets", supportTicketRepository.findByUserIdOrderByCreatedAtDesc(p.getUser().getId()));
        }
        return "public/support";
    }

    @PostMapping("/support")
    public String submitSupport(@RequestParam String subject,
                                @RequestParam String body,
                                @RequestParam(required = false) String contactEmail,
                                Authentication authentication,
                                RedirectAttributes ra) {
        if (subject == null || subject.isBlank() || body == null || body.isBlank()) {
            ra.addFlashAttribute("error", "Заполните тему и текст обращения");
            return "redirect:/support";
        }
        SupportTicket ticket = new SupportTicket();
        if (authentication != null && authentication.getPrincipal() instanceof CustomUserDetailsService.CustomUserPrincipal p) {
            User u = p.getUser();
            ticket.setUser(u);
            ticket.setContactEmail(u.getEmail());
        } else {
            ticket.setContactEmail(contactEmail != null ? contactEmail.trim() : "guest");
        }
        ticket.setSubject(subject.trim());
        ticket.setBody(body.trim());
        ticket.setCreatedAt(Instant.now());
        supportTicketRepository.save(ticket);
        ra.addFlashAttribute("success", "Обращение #" + ticket.getId() + " отправлено в техподдержку!");
        return "redirect:/support";
    }
}
