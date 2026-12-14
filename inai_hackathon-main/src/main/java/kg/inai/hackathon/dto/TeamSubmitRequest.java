package kg.inai.hackathon.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public class TeamSubmitRequest {

    @NotBlank(message = "Укажите ссылку на видео")
    @Size(max = 500)
    @Pattern(regexp = "^https?://.+", message = "Ссылка должна начинаться с http:// или https://")
    private String videoUrl;

    @NotBlank(message = "Укажите ссылку на презентацию")
    @Size(max = 500)
    @Pattern(regexp = "^https?://.+", message = "Ссылка должна начинаться с http:// или https://")
    private String presentationUrl;

    @NotBlank(message = "Укажите ссылку на проект")
    @Size(max = 500)
    @Pattern(regexp = "^https?://.+", message = "Ссылка должна начинаться с http:// или https://")
    private String projectUrl;

    public String getVideoUrl() { return videoUrl; }
    public void setVideoUrl(String videoUrl) { this.videoUrl = videoUrl; }

    public String getPresentationUrl() { return presentationUrl; }
    public void setPresentationUrl(String presentationUrl) { this.presentationUrl = presentationUrl; }

    public String getProjectUrl() { return projectUrl; }
    public void setProjectUrl(String projectUrl) { this.projectUrl = projectUrl; }
}
