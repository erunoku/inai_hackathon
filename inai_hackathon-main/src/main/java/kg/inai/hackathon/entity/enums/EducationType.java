package kg.inai.hackathon.entity.enums;

public enum EducationType {
    SCHOOL("Школа"),
    COLLEGE("Колледж"),
    UNIVERSITY("ВУЗ");

    private final String label;

    EducationType(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
