package kg.inai.hackathon.service;

import kg.inai.hackathon.entity.PlatformSetting;
import kg.inai.hackathon.repository.PlatformSettingRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class PlatformSettingService {

    public static final String KEY_ABOUT = "about_text";
    public static final String KEY_PARTNERS = "partners_text";
    public static final String KEY_FAQ = "faq_text";
    public static final String KEY_SUPPORT_CONTACTS = "support_contacts";
    public static final String KEY_INSTITUTIONS = "institutions_list";

    private final PlatformSettingRepository repository;

    public PlatformSettingService(PlatformSettingRepository repository) {
        this.repository = repository;
    }

    public String get(String key, String defaultValue) {
        return repository.findById(key)
                .map(PlatformSetting::getValue)
                .orElse(defaultValue);
    }

    @Transactional
    public void set(String key, String value) {
        repository.save(new PlatformSetting(key, value));
    }

    public List<String> getInstitutions() {
        String raw = get(KEY_INSTITUTIONS, "INAI.KG\nКГТУ им. И. Раззакова\nАУЦА\nКРСУ\nКНУ им. Ж. Баласагына\nШкола-гимназия №61\nЛицей им. Ч. Айтматова\nКолледж ИНAИ");
        return raw.lines().map(String::trim).filter(s -> !s.isEmpty()).toList();
    }
}
