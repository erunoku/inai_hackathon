package kg.inai.hackathon.dto;

import jakarta.validation.constraints.*;
import kg.inai.hackathon.entity.enums.EducationType;

public class RegisterRequest {

    @NotBlank(message = "Укажите ФИО")
    @Size(min = 3, max = 100, message = "ФИО должно быть от 3 до 100 символов")
    @Pattern(regexp = "^[\\p{L}\\s-]+$", message = "ФИО может содержать только буквы, пробелы и дефис")
    private String fullName;

    @NotNull(message = "Выберите, где вы учитесь")
    private EducationType educationType;

    @Size(max = 150)
    private String schoolName;

    private Short grade;

    @Size(max = 150)
    private String collegeOrUniName;

    private Short course;

    @Size(max = 150)
    private String faculty;

    @NotBlank(message = "Укажите e-mail")
    @Email(message = "Некорректный формат e-mail")
    @Size(max = 150)
    private String email;

    @NotBlank(message = "Введите пароль")
    @Size(min = 8, message = "Пароль должен быть не менее 8 символов")
    @Pattern(regexp = "^(?=.*[A-Za-zА-Яа-яЁё])(?=.*\\d).+$", message = "Пароль должен содержать минимум одну букву и одну цифру")
    private String password;

    @NotBlank(message = "Подтвердите пароль")
    private String confirmPassword;

    @Size(max = 100)
    private String telegram;

    @NotBlank(message = "Укажите WhatsApp / номер телефона")
    @Pattern(regexp = "^\\+996\\d{9}$", message = "Формат телефона: +996XXXXXXXXX")
    private String phone;

    @Size(max = 100)
    private String instagram;

    @Size(max = 500)
    private String extraInfo;

    @AssertTrue(message = "Необходимо согласие на обработку данных")
    private boolean consent;

    public String getFullName() { return fullName; }
    public void setFullName(String fullName) { this.fullName = fullName; }

    public EducationType getEducationType() { return educationType; }
    public void setEducationType(EducationType educationType) { this.educationType = educationType; }

    public String getSchoolName() { return schoolName; }
    public void setSchoolName(String schoolName) { this.schoolName = schoolName; }

    public Short getGrade() { return grade; }
    public void setGrade(Short grade) { this.grade = grade; }

    public String getCollegeOrUniName() { return collegeOrUniName; }
    public void setCollegeOrUniName(String collegeOrUniName) { this.collegeOrUniName = collegeOrUniName; }

    public Short getCourse() { return course; }
    public void setCourse(Short course) { this.course = course; }

    public String getFaculty() { return faculty; }
    public void setFaculty(String faculty) { this.faculty = faculty; }

    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }

    public String getPassword() { return password; }
    public void setPassword(String password) { this.password = password; }

    public String getConfirmPassword() { return confirmPassword; }
    public void setConfirmPassword(String confirmPassword) { this.confirmPassword = confirmPassword; }

    public String getTelegram() { return telegram; }
    public void setTelegram(String telegram) { this.telegram = telegram; }

    public String getPhone() { return phone; }
    public void setPhone(String phone) { this.phone = phone; }

    public String getInstagram() { return instagram; }
    public void setInstagram(String instagram) { this.instagram = instagram; }

    public String getExtraInfo() { return extraInfo; }
    public void setExtraInfo(String extraInfo) { this.extraInfo = extraInfo; }

    public boolean isConsent() { return consent; }
    public void setConsent(boolean consent) { this.consent = consent; }
}
