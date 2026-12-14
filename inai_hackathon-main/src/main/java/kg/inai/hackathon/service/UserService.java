package kg.inai.hackathon.service;

import kg.inai.hackathon.dto.RegisterRequest;
import kg.inai.hackathon.entity.*;
import kg.inai.hackathon.entity.enums.EducationType;
import kg.inai.hackathon.entity.enums.Role;
import kg.inai.hackathon.repository.*;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

@Service
public class UserService {

    private final UserRepository userRepository;
    private final UserRoleRepository userRoleRepository;
    private final HackathonRepository hackathonRepository;
    private final TeamMemberRepository teamMemberRepository;
    private final MentorAssignmentRepository mentorAssignmentRepository;
    private final PasswordEncoder passwordEncoder;
    private final AuditService auditService;
    private final NotificationService notificationService;

    public UserService(UserRepository userRepository,
                       UserRoleRepository userRoleRepository,
                       HackathonRepository hackathonRepository,
                       TeamMemberRepository teamMemberRepository,
                       MentorAssignmentRepository mentorAssignmentRepository,
                       PasswordEncoder passwordEncoder,
                       AuditService auditService,
                       NotificationService notificationService) {
        this.userRepository = userRepository;
        this.userRoleRepository = userRoleRepository;
        this.hackathonRepository = hackathonRepository;
        this.teamMemberRepository = teamMemberRepository;
        this.mentorAssignmentRepository = mentorAssignmentRepository;
        this.passwordEncoder = passwordEncoder;
        this.auditService = auditService;
        this.notificationService = notificationService;
    }

    @Transactional
    public User register(RegisterRequest req) {
        if (userRepository.existsByEmailIgnoreCase(req.getEmail().trim())) {
            throw new IllegalArgumentException("Пользователь с такой почтой уже зарегистрирован");
        }
        if (!req.getPassword().equals(req.getConfirmPassword())) {
            throw new IllegalArgumentException("Пароли не совпадают");
        }

        User user = new User();
        user.setFullName(req.getFullName().trim());
        user.setEmail(req.getEmail().trim().toLowerCase());
        user.setPasswordHash(passwordEncoder.encode(req.getPassword()));
        user.setEducationType(req.getEducationType());

        if (req.getEducationType() == EducationType.SCHOOL) {
            if (req.getSchoolName() == null || req.getSchoolName().isBlank() || req.getGrade() == null) {
                throw new IllegalArgumentException("Укажите название школы и класс");
            }
            user.setInstitution(req.getSchoolName().trim());
            user.setGrade(req.getGrade());
            user.setCourse(null);
            user.setFaculty(null);
        } else {
            if (req.getCollegeOrUniName() == null || req.getCollegeOrUniName().isBlank()
                    || req.getCourse() == null || req.getFaculty() == null || req.getFaculty().isBlank()) {
                throw new IllegalArgumentException("Укажите название учебного заведения, курс и факультет");
            }
            user.setInstitution(req.getCollegeOrUniName().trim());
            user.setCourse(req.getCourse());
            user.setFaculty(req.getFaculty().trim());
            user.setGrade(null);
        }

        user.setTelegram(emptyToNull(req.getTelegram()));
        user.setPhone(req.getPhone().trim());
        user.setInstagram(emptyToNull(req.getInstagram()));
        user.setExtraInfo(emptyToNull(req.getExtraInfo()));
        user.setCreatedAt(Instant.now());

        user = userRepository.save(user);

        UserRole role = new UserRole();
        role.setUser(user);
        role.setRole(Role.USER);
        role.setGrantedAt(Instant.now());
        userRoleRepository.save(role);
        user.getRoles().add(role);

        auditService.log(user, "REGISTER", "user", user.getId(), null, user.getEmail());
        notificationService.notify(user, "REGISTER", "Добро пожаловать на платформу!",
                "Ваша учётная запись успешно создана. Вы можете выбрать хакатон и создать команду.");
        return user;
    }

    @Transactional
    public void updateProfile(User user, String fullName, String institution, Short grade, Short course,
                              String faculty, String telegram, String phone, String instagram, String extraInfo) {
        String oldSummary = user.getFullName() + " | " + user.getInstitution();
        user.setFullName(fullName.trim());
        user.setInstitution(institution.trim());
        if (user.getEducationType() == EducationType.SCHOOL) {
            user.setGrade(grade);
        } else {
            user.setCourse(course);
            user.setFaculty(emptyToNull(faculty));
        }
        user.setTelegram(emptyToNull(telegram));
        user.setPhone(phone.trim());
        user.setInstagram(emptyToNull(instagram));
        user.setExtraInfo(emptyToNull(extraInfo));
        userRepository.save(user);
        auditService.log(user, "PROFILE_UPDATE", "user", user.getId(), oldSummary,
                user.getFullName() + " | " + user.getInstitution());
    }

    @Transactional
    public void adminUpdateUser(User admin, Long userId, String fullName, String email,
                                EducationType educationType, String institution, Short grade, Short course,
                                String faculty, String phone, String telegram, String instagram, String extraInfo) {
        User target = userRepository.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("Пользователь не найден"));
        String oldVal = "ФИО=" + target.getFullName() + ", email=" + target.getEmail() + ", УЗ=" + target.getInstitution();
        if (!target.getEmail().equalsIgnoreCase(email.trim()) && userRepository.existsByEmailIgnoreCase(email.trim())) {
            throw new IllegalArgumentException("E-mail уже занят другим пользователем");
        }
        target.setFullName(fullName.trim());
        target.setEmail(email.trim().toLowerCase());
        target.setEducationType(educationType);
        target.setInstitution(institution.trim());
        target.setGrade(educationType == EducationType.SCHOOL ? grade : null);
        target.setCourse(educationType != EducationType.SCHOOL ? course : null);
        target.setFaculty(educationType != EducationType.SCHOOL ? emptyToNull(faculty) : null);
        target.setPhone(phone.trim());
        target.setTelegram(emptyToNull(telegram));
        target.setInstagram(emptyToNull(instagram));
        target.setExtraInfo(emptyToNull(extraInfo));
        userRepository.save(target);

        String newVal = "ФИО=" + target.getFullName() + ", email=" + target.getEmail() + ", УЗ=" + target.getInstitution();
        auditService.log(admin, "ADMIN_USER_UPDATE", "user", target.getId(), oldVal, newVal);
    }

    @Transactional
    public void grantRole(User admin, Long userId, Role role, Long hackathonId) {
        User target = userRepository.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("Пользователь не найден"));
        Hackathon hackathon = null;
        if (role == Role.MENTOR || role == Role.JURY) {
            if (hackathonId == null) {
                throw new IllegalArgumentException("Для ролей MENTOR и JURY необходимо указать хакатон");
            }
            hackathon = hackathonRepository.findById(hackathonId)
                    .orElseThrow(() -> new IllegalArgumentException("Хакатон не найден"));
            // Conflict of interest check per TZ 2.3 & 7.7
            if (teamMemberRepository.existsByTeamHackathonIdAndUserId(hackathonId, userId)) {
                throw new IllegalStateException("Конфликт интересов: пользователь состоит в команде этого хакатона и не может быть назначен на роль " + role.getLabel());
            }
            if (userRoleRepository.findByUserIdAndRoleAndHackathonId(userId, role, hackathonId).isPresent()) {
                return;
            }
        } else {
            if (userRoleRepository.findByUserIdAndRoleAndHackathonIsNull(userId, role).isPresent()) {
                return;
            }
        }

        UserRole ur = new UserRole();
        ur.setUser(target);
        ur.setRole(role);
        ur.setHackathon(hackathon);
        ur.setGrantedBy(admin.getId());
        ur.setGrantedAt(Instant.now());
        userRoleRepository.save(ur);

        String desc = role.name() + (hackathon != null ? " (хакатон #" + hackathon.getId() + " " + hackathon.getTitle() + ")" : "");
        auditService.log(admin, "ROLE_GRANT", "user", target.getId(), null, desc);
        notificationService.notify(target, "ROLE_GRANTED", "Вам назначена новая роль: " + role.getLabel(),
                "Администратор назначил вам роль " + desc + ". Войдите в систему, чтобы перейти в рабочий кабинет.");
    }

    @Transactional
    public void revokeRole(User admin, Long userRoleId) {
        UserRole ur = userRoleRepository.findById(userRoleId)
                .orElseThrow(() -> new IllegalArgumentException("Запись роли не найдена"));
        if (ur.getRole() == Role.USER) {
            throw new IllegalStateException("Базовую роль USER нельзя отозвать");
        }
        User target = ur.getUser();
        Role role = ur.getRole();
        Hackathon hackathon = ur.getHackathon();

        // If revoking MENTOR, unassign unreviewed teams in their room per TZ 2.4 & 7.7
        if (role == Role.MENTOR && hackathon != null) {
            List<MentorAssignment> assignments = mentorAssignmentRepository
                    .findByMentorIdAndTeamHackathonIdAndActiveTrue(target.getId(), hackathon.getId());
            for (MentorAssignment ma : assignments) {
                ma.setActive(false);
                mentorAssignmentRepository.save(ma);
                Team team = ma.getTeam();
                if (team.getStatus() == kg.inai.hackathon.entity.enums.TeamStatus.IN_REVIEW) {
                    team.setStatus(kg.inai.hackathon.entity.enums.TeamStatus.SUBMITTED);
                }
            }
        }

        String oldDesc = role.name() + (hackathon != null ? " (хакатон #" + hackathon.getId() + ")" : "");
        userRoleRepository.delete(ur);
        auditService.log(admin, "ROLE_REVOKE", "user", target.getId(), oldDesc, null);
    }

    @Transactional
    public void setBlocked(User admin, Long userId, boolean blocked, String reason) {
        User target = userRepository.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("Пользователь не найден"));
        boolean old = target.isBlocked();
        target.setBlocked(blocked);
        userRepository.save(target);
        auditService.log(admin, blocked ? "USER_BLOCK" : "USER_UNBLOCK", "user", target.getId(),
                String.valueOf(old), String.valueOf(blocked) + (reason != null ? " (" + reason + ")" : ""));
        if (blocked) {
            notificationService.notify(target, "ACCOUNT_BLOCKED", "Учётная запись заблокирована",
                    "Причина: " + (reason != null && !reason.isBlank() ? reason : "решение администратора") + ". Для связи используйте форму техподдержки.");
        }
    }

    @Transactional
    public void deleteUser(User admin, Long userId) {
        User target = userRepository.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("Пользователь не найден"));
        // TZ 7.5: deletion forbidden if user is in a team with submitted work
        boolean hasSubmittedTeam = teamMemberRepository.findByUserId(userId).stream()
                .anyMatch(tm -> tm.getTeam().getStatus().isAtLeastSubmitted());
        if (hasSubmittedTeam) {
            throw new IllegalStateException("Нельзя удалить пользователя, состоящего в команде с отправленной работой. Используйте блокировку.");
        }
        String email = target.getEmail();
        userRepository.delete(target);
        auditService.log(admin, "USER_DELETE", "user", userId, email, null);
    }

    @Transactional
    public String createResetToken(String email) {
        return userRepository.findByEmailIgnoreCase(email.trim())
                .map(user -> {
                    String token = UUID.randomUUID().toString();
                    user.setResetToken(token);
                    user.setResetTokenExpiry(Instant.now().plus(30, ChronoUnit.MINUTES));
                    userRepository.save(user);
                    notificationService.notify(user, "PASSWORD_RESET", "Восстановление пароля",
                            "Одноразовая ссылка для сброса пароля (действует 30 минут): /reset-password?token=" + token);
                    return token;
                })
                .orElse(null);
    }

    @Transactional
    public void resetPassword(String token, String newPassword) {
        User user = userRepository.findByResetToken(token)
                .orElseThrow(() -> new IllegalArgumentException("Недействительная ссылка восстановления"));
        if (user.getResetTokenExpiry() == null || Instant.now().isAfter(user.getResetTokenExpiry())) {
            throw new IllegalStateException("Срок действия ссылки истёк");
        }
        user.setPasswordHash(passwordEncoder.encode(newPassword));
        user.setResetToken(null);
        user.setResetTokenExpiry(null);
        user.setFailedAttempts(0);
        user.setLockedUntil(null);
        userRepository.save(user);
        auditService.log(user, "PASSWORD_RESET", "user", user.getId(), null, "Пароль обновлён");
    }

    private String emptyToNull(String val) {
        return (val == null || val.isBlank()) ? null : val.trim();
    }
}
